package com.camera20.pro.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Size
import com.camera20.pro.domain.model.HardwareLevel
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.LensType
import com.camera20.pro.domain.model.Size2D
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Discovers and classifies all openable Camera2 lenses on the device, extracting sensor,
 * exposure, focus, RAW, and stream capabilities with safe fallbacks for LEGACY hardware.
 */
class CameraDeviceEnumerator(private val context: Context) {

    fun discoverLenses(): List<LensInfo> {
        val cameraManager = context.applicationContext
            .getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return emptyList()

        val cameraIds = try {
            cameraManager.cameraIdList
        } catch (_: CameraAccessException) {
            return emptyList()
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: RuntimeException) {
            return emptyList()
        }

        val probeIds = if (XiaomiCameraProfile.isXiaomiDevice()) {
            (cameraIds.toList() + listOf("2", "3")).distinct().toTypedArray()
        } else {
            cameraIds
        }

        val candidates = mutableListOf<LensCandidate>()
        for (cameraId in probeIds) {
            val candidate = inspectCamera(cameraManager, cameraId, probeIds) ?: continue
            candidates.add(candidate)
        }

        if (candidates.isEmpty()) return emptyList()

        val backCandidates = dedupeByFocalLength(
            candidates.filter { !it.lensInfo.isFrontFacing && it.lensInfo.lensType != LensType.EXTERNAL }
        )
        val frontCandidates = dedupeByFocalLength(
            candidates.filter { it.lensInfo.isFrontFacing }
        )
        val externalCandidates = candidates.filter { it.lensInfo.lensType == LensType.EXTERNAL }

        val wideRefEq35mm = backCandidates
            .filter { it.lensInfo.lensType == LensType.WIDE }
            .minByOrNull { abs(it.lensInfo.equivalent35mm - 26) }
            ?.lensInfo?.equivalent35mm
            ?: backCandidates.minByOrNull { abs(it.lensInfo.equivalent35mm - 26) }?.lensInfo?.equivalent35mm
            ?: 24

        val labeledBack = backCandidates
            .sortedBy { it.lensInfo.equivalent35mm }
            .map { candidate ->
                val info = candidate.lensInfo
                val label = computeBackDisplayLabel(info, wideRefEq35mm)
                info.copy(displayLabel = label)
            }

        val labeledFront = frontCandidates
            .sortedBy { it.lensInfo.equivalent35mm }
            .mapIndexed { index, candidate ->
                val info = candidate.lensInfo
                val label = if (index == 0) "Front" else "Front ${index + 1}"
                info.copy(displayLabel = label)
            }

        val labeledExternal = externalCandidates.map { candidate ->
            candidate.lensInfo.copy(displayLabel = "Ext")
        }

        val result = labeledBack + labeledFront + labeledExternal
        android.util.Log.i(
            "CameraDeviceEnumerator",
            "cameraIdList=${cameraIds.joinToString()} discovered=${result.joinToString { "${it.cameraId}:${it.displayLabel}(${it.lensType},${it.equivalent35mm}mm)" }}"
        )
        return result
    }

    private fun inspectCamera(
        cameraManager: CameraManager,
        cameraId: String,
        allCameraIds: Array<String>
    ): LensCandidate? {
        val characteristics = try {
            cameraManager.getCameraCharacteristics(cameraId)
        } catch (_: CameraAccessException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }

        if (XiaomiCameraProfile.shouldSkipXiaomiAuxiliaryCamera(cameraId, characteristics, allCameraIds)) {
            return null
        }

        val capabilities = characteristics
            .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.toSet()
            ?: emptySet()

        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewSizes = extractSizes(streamConfigMap?.getOutputSizes(SurfaceTexture::class.java))
            .ifEmpty { DEFAULT_PREVIEW_SIZES }
        val captureSizes = extractSizes(streamConfigMap?.getOutputSizes(ImageFormat.JPEG))
            .ifEmpty { previewSizes }

        // Skip depth-only or non-color sensors that cannot output standard preview/JPEG streams.
        val hasColorOutput = capabilities.isEmpty() ||
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE in capabilities ||
            streamConfigMap?.getOutputSizes(ImageFormat.JPEG)?.isNotEmpty() == true
        if (!hasColorOutput) return null

        val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
            ?: CameraCharacteristics.LENS_FACING_BACK
        val isFrontFacing = facing == CameraCharacteristics.LENS_FACING_FRONT
        val isExternal = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            facing == CameraCharacteristics.LENS_FACING_EXTERNAL

        val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                characteristics.physicalCameraIds
            } catch (_: RuntimeException) {
                emptySet()
            }
        } else {
            emptySet()
        }

        val focalLengthMm = resolvePrimaryFocalLength(characteristics, cameraManager, physicalIds)
        val equivalent35mm = computeEquivalent35mm(
            characteristics = characteristics,
            cameraManager = cameraManager,
            physicalIds = physicalIds,
            focalLengthMm = focalLengthMm
        )

        val minFocusDistanceDiopters = characteristics
            .get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
            ?.takeIf { it.isFinite() && it >= 0f }
            ?: 0f

        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

        if (XiaomiCameraProfile.shouldSkipXiaomiAuxiliaryCamera(
                cameraId = cameraId,
                characteristics = characteristics,
                allCameraIds = allCameraIds,
                captureSizes = captureSizes,
                minFocusDiopters = minFocusDistanceDiopters,
                isFrontFacing = isFrontFacing,
                hasFlash = hasFlash
            )
        ) {
            return null
        }

        val lensType = when {
            isExternal -> LensType.EXTERNAL
            isFrontFacing -> LensType.FRONT
            XiaomiCameraProfile.isMacroSensor(
                cameraId = cameraId,
                focalLengthMm = focalLengthMm,
                minFocusDiopters = minFocusDistanceDiopters,
                captureSizes = captureSizes,
                isFrontFacing = isFrontFacing,
                hasFlash = hasFlash
            ) -> LensType.MACRO
            equivalent35mm < ULTRA_WIDE_MAX_EQ_MM -> LensType.ULTRA_WIDE
            equivalent35mm > TELEPHOTO_MIN_EQ_MM -> LensType.TELEPHOTO
            else -> LensType.WIDE
        }

        val aperture = characteristics
            .get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            ?.firstOrNull { it.isFinite() && it > 0f }
            ?: 1.8f

        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

        val isoApiRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val isoRange = if (isoApiRange != null && isoApiRange.lower <= isoApiRange.upper) {
            isoApiRange.lower..isoApiRange.upper
        } else {
            100..3200
        }

        val expApiRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val exposureTimeRangeNs = if (expApiRange != null && expApiRange.lower <= expApiRange.upper) {
            expApiRange.lower..expApiRange.upper
        } else {
            1_000_000L..250_000_000L
        }

        val aeCompApiRange = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val exposureCompensationRange = if (aeCompApiRange != null && aeCompApiRange.lower <= aeCompApiRange.upper) {
            aeCompApiRange.lower..aeCompApiRange.upper
        } else {
            0..0
        }

        val aeCompStepRaw = characteristics
            .get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
            ?.toFloat()
        val exposureCompensationStep = if (aeCompStepRaw != null && aeCompStepRaw.isFinite() && aeCompStepRaw > 0f) {
            aeCompStepRaw
        } else {
            1f / 3f
        }

        val hasRawOutputSizes = streamConfigMap
            ?.getOutputSizes(ImageFormat.RAW_SENSOR)
            ?.isNotEmpty() == true
        val supportsRaw =
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in capabilities &&
                hasRawOutputSizes

        val supportsManualSensor =
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities
        val supportsManualPostProcessing =
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in capabilities

        val hardwareLevel = mapHardwareLevel(
            characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        )

        val maxDigitalZoom = characteristics
            .get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
            ?.takeIf { it.isFinite() && it >= 1f }
            ?: 1f

        val zoomRangeUpper = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper
                ?.takeIf { it.isFinite() && it >= 1f }
                ?: 1f
        } else {
            1f
        }
        val maxZoom = max(maxDigitalZoom, zoomRangeUpper).coerceAtLeast(1.0f)

        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val activeArrayWidth = activeArray?.width()?.takeIf { it > 0 }
            ?: captureSizes.firstOrNull()?.width
            ?: 4000
        val activeArrayHeight = activeArray?.height()?.takeIf { it > 0 }
            ?: captureSizes.firstOrNull()?.height
            ?: 3000

        val availableOis = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val supportsOis = availableOis?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true

        val lensInfo = LensInfo(
            cameraId = cameraId,
            lensType = lensType,
            displayLabel = "",
            focalLengthMm = focalLengthMm,
            equivalent35mm = equivalent35mm,
            aperture = aperture,
            sensorOrientation = sensorOrientation,
            isFrontFacing = isFrontFacing,
            isoRange = isoRange,
            exposureTimeRangeNs = exposureTimeRangeNs,
            exposureCompensationRange = exposureCompensationRange,
            exposureCompensationStep = exposureCompensationStep,
            minFocusDistanceDiopters = minFocusDistanceDiopters,
            hasFlash = hasFlash,
            supportsRaw = supportsRaw,
            supportsManualSensor = supportsManualSensor,
            supportsManualPostProcessing = supportsManualPostProcessing,
            hardwareLevel = hardwareLevel,
            maxZoom = maxZoom,
            previewSizes = previewSizes,
            captureSizes = captureSizes,
            activeArrayWidth = activeArrayWidth,
            activeArrayHeight = activeArrayHeight,
            supportsOis = supportsOis,
            deviceTuningTag = XiaomiCameraProfile.tuningBadge()
        )

        val isLogicalMultiCam =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in capabilities

        return LensCandidate(
            lensInfo = lensInfo,
            isLogicalMultiCam = isLogicalMultiCam,
            physicalIds = physicalIds
        )
    }

    private fun resolvePrimaryFocalLength(
        characteristics: CameraCharacteristics,
        cameraManager: CameraManager,
        physicalIds: Set<String>
    ): Float {
        val focalLengths = characteristics
            .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.filter { it.isFinite() && it > 0f }
        if (!focalLengths.isNullOrEmpty()) {
            return focalLengths.first()
        }

        if (physicalIds.isNotEmpty()) {
            for (physId in physicalIds) {
                val physChars = try {
                    cameraManager.getCameraCharacteristics(physId)
                } catch (_: Exception) {
                    null
                } ?: continue
                val physFl = physChars
                    .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.firstOrNull { it.isFinite() && it > 0f }
                if (physFl != null) return physFl
            }
        }
        return 4.0f
    }

    private fun computeEquivalent35mm(
        characteristics: CameraCharacteristics,
        cameraManager: CameraManager,
        physicalIds: Set<String>,
        focalLengthMm: Float
    ): Int {
        var sensorSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if ((sensorSize == null || sensorSize.width <= 0f || sensorSize.height <= 0f) && physicalIds.isNotEmpty()) {
            for (physId in physicalIds) {
                val physChars = try {
                    cameraManager.getCameraCharacteristics(physId)
                } catch (_: Exception) {
                    null
                } ?: continue
                val candidateSize = physChars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                if (candidateSize != null && candidateSize.width > 0f && candidateSize.height > 0f) {
                    sensorSize = candidateSize
                    break
                }
            }
        }

        if (sensorSize != null && sensorSize.width > 0f && sensorSize.height > 0f) {
            val diagonalMm = hypot(sensorSize.width.toDouble(), sensorSize.height.toDouble()).toFloat()
            if (diagonalMm > 0f) {
                return (focalLengthMm * (FULL_FRAME_DIAGONAL_MM / diagonalMm))
                    .roundToInt()
                    .coerceIn(8, 500)
            }
        }

        return (focalLengthMm * 6.0f).roundToInt().coerceIn(12, 300)
    }

    private fun dedupeByFocalLength(candidates: List<LensCandidate>): List<LensCandidate> {
        if (candidates.size <= 1) return candidates

        val kept = mutableListOf<LensCandidate>()
        val sortedByPriority = candidates.sortedByDescending { priorityScore(it) }

        for (candidate in sortedByPriority) {
            val isDuplicate = kept.any { existing ->
                val eqA = existing.lensInfo.equivalent35mm
                val eqB = candidate.lensInfo.equivalent35mm
                val eqDiff = abs(eqA - eqB)
                val relDiff = eqDiff.toFloat() / min(eqA, eqB).coerceAtLeast(1).toFloat()
                val flDiff = abs(existing.lensInfo.focalLengthMm - candidate.lensInfo.focalLengthMm)

                existing.lensInfo.lensType == candidate.lensInfo.lensType &&
                    (eqDiff <= 2 || relDiff <= 0.10f || flDiff <= 0.25f)
            }
            if (!isDuplicate) {
                kept.add(candidate)
            }
        }
        return kept
    }

    private fun priorityScore(candidate: LensCandidate): Long {
        val info = candidate.lensInfo
        val levelScore = when (info.hardwareLevel) {
            HardwareLevel.LEVEL_3 -> 5L
            HardwareLevel.FULL -> 4L
            HardwareLevel.LIMITED -> 3L
            HardwareLevel.LEGACY -> 2L
            HardwareLevel.EXTERNAL -> 1L
        }
        val primaryMainBonus = if (!info.isFrontFacing && info.cameraId == "0") 500_000L else 0L
        val logicalBonus = if (candidate.isLogicalMultiCam && !XiaomiCameraProfile.isXiaomiDevice()) 200_000L else 0L
        val rawBonus = if (info.supportsRaw) 100_000L else 0L
        val flashBonus = if (info.hasFlash) 50_000L else 0L
        val manualBonus = if (info.supportsManualSensor) 25_000L else 0L
        val maxMp = ((info.captureSizes.firstOrNull()?.megapixels ?: 0f) * 100f).roundToInt().toLong()
        val idPenalty = info.cameraId.toIntOrNull()?.toLong() ?: 999L

        return levelScore * 1_000_000L +
            primaryMainBonus +
            logicalBonus +
            rawBonus +
            flashBonus +
            manualBonus +
            maxMp -
            idPenalty
    }

    private fun computeBackDisplayLabel(info: LensInfo, wideRefEq35mm: Int): String {
        if (info.lensType == LensType.WIDE) return "1x"

        val ratio = info.equivalent35mm.toFloat() / wideRefEq35mm.coerceAtLeast(1).toFloat()
        return when (info.lensType) {
            LensType.ULTRA_WIDE -> {
                val clamped = ratio.coerceIn(0.3f, 0.9f)
                val tenths = (clamped * 10f).roundToInt() / 10f
                "${tenths}x"
            }
            LensType.TELEPHOTO -> {
                val safeRatio = ratio.coerceAtLeast(1.2f)
                val roundedInt = safeRatio.roundToInt()
                if (abs(safeRatio - roundedInt) <= 0.18f && roundedInt >= 2) {
                    "${roundedInt}x"
                } else {
                    val tenths = (safeRatio * 10f).roundToInt() / 10f
                    if (tenths % 1f == 0f) "${tenths.toInt()}x" else "${tenths}x"
                }
            }
            LensType.MACRO -> "Macro"
            LensType.FRONT -> "Front"
            LensType.EXTERNAL -> "Ext"
            LensType.WIDE -> "1x"
        }
    }

    private fun extractSizes(sizes: Array<Size>?): List<Size2D> {
        if (sizes.isNullOrEmpty()) return emptyList()
        return sizes
            .filter { it.width > 0 && it.height > 0 }
            .map { Size2D(it.width, it.height) }
            .distinct()
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
    }

    private fun mapHardwareLevel(level: Int?): HardwareLevel = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> HardwareLevel.LEVEL_3
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> HardwareLevel.FULL
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> HardwareLevel.LIMITED
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> HardwareLevel.EXTERNAL
        else -> HardwareLevel.LEGACY
    }

    private data class LensCandidate(
        val lensInfo: LensInfo,
        val isLogicalMultiCam: Boolean,
        val physicalIds: Set<String>
    )

    private companion object {
        const val FULL_FRAME_DIAGONAL_MM = 43.266615f
        const val ULTRA_WIDE_MAX_EQ_MM = 20
        const val TELEPHOTO_MIN_EQ_MM = 38

        val DEFAULT_PREVIEW_SIZES = listOf(
            Size2D(1920, 1440),
            Size2D(1280, 960),
            Size2D(1280, 720)
        )
    }
}
