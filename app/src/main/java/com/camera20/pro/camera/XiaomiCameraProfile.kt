package com.camera20.pro.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.Size2D
import kotlin.math.abs

/**
 * Hardware-specific safeguards, lens classification, and ISP tuning profiles for Xiaomi, Redmi,
 * and POCO Camera2 HALs, including dedicated support for Redmi Note 11 Pro (`2201116TG` / `viva`
 * / `vida` — MediaTek Helio G96 + Samsung ISOCELL HM2 108MP).
 */
internal object XiaomiCameraProfile {

    private val REDMI_NOTE_11_PRO_MODELS = setOf(
        "2201116tg",
        "2201116ti",
        "2201117tg",
        "2201117ty",
        "2201116sg",
        "2201116sr",
        "redmi note 11 pro",
        "redmi note 11 pro 5g"
    )

    private val REDMI_NOTE_11_PRO_DEVICES = setOf(
        "viva",
        "vida",
        "veux",
        "peux",
        "pissarro",
        "pissarropro"
    )

    fun isXiaomiDevice(): Boolean {
        val mfg = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        return mfg.contains("xiaomi") ||
            mfg.contains("redmi") ||
            mfg.contains("poco") ||
            mfg.contains("blackshark") ||
            brand.contains("xiaomi") ||
            brand.contains("redmi") ||
            brand.contains("poco")
    }

    fun isRedmiNote11Pro(): Boolean {
        val model = Build.MODEL.orEmpty().trim().lowercase()
        val device = Build.DEVICE.orEmpty().trim().lowercase()
        val product = Build.PRODUCT.orEmpty().trim().lowercase()
        return model in REDMI_NOTE_11_PRO_MODELS ||
            model.contains("2201116t") ||
            model.contains("note 11 pro") ||
            device in REDMI_NOTE_11_PRO_DEVICES ||
            product in REDMI_NOTE_11_PRO_DEVICES
    }

    fun isMediaTekPlatform(): Boolean {
        val hw = Build.HARDWARE.orEmpty().lowercase()
        val board = Build.BOARD.orEmpty().lowercase()
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().lowercase()
        } else {
            ""
        }
        return hw.startsWith("mt") ||
            hw.contains("mediatek") ||
            board.startsWith("mt") ||
            soc.startsWith("mt") ||
            soc.contains("helio") ||
            soc.contains("dimensity")
    }

    fun tuningBadge(): String? {
        if (isRedmiNote11Pro()) {
            return if (isMediaTekPlatform()) {
                "Redmi Note 11 Pro · Helio G96 HM2 Tuned"
            } else {
                "Redmi Note 11 Pro · 108MP Tuned"
            }
        }
        if (!isXiaomiDevice()) return null
        return if (isMediaTekPlatform()) "Xiaomi MediaTek Tuned" else "Xiaomi Camera2 Tuned"
    }

    fun isHighResCaptureActive(lens: LensInfo, settings: ProSettings): Boolean {
        return settings.highRes108MpEnabled &&
            lens.supportsHighResMode &&
            (settings.captureMode == CaptureMode.AUTO_PLUS ||
                settings.captureMode == CaptureMode.PRO ||
                settings.captureMode == CaptureMode.RAW)
    }

    /**
     * Xiaomi MIUI/HyperOS HALs expose vendor auxiliary/logical/remosaic camera IDs (>= 20, e.g.
     * 20/21/22/60/61/100) and depth-only helper sensors that require proprietary session tags and
     * output pink/green or stalled frames in standard Camera2 apps.
     */
    fun shouldSkipXiaomiAuxiliaryCamera(
        cameraId: String,
        characteristics: CameraCharacteristics,
        allCameraIds: Array<String>,
        captureSizes: List<Size2D> = emptyList(),
        minFocusDiopters: Float = 0f,
        isFrontFacing: Boolean = false,
        hasFlash: Boolean = false
    ): Boolean {
        if (!isXiaomiDevice() && !isRedmiNote11Pro()) return false

        val hasStandardIds = "0" in allCameraIds || "1" in allCameraIds
        val numericId = cameraId.toIntOrNull()
        if (hasStandardIds && numericId != null && numericId >= 20) {
            return true
        }

        // Skip monochrome/NIR auxiliary depth/IR sensors that produce tinted/non-RGB output
        val cfa = characteristics.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
        if (cfa != null) {
            val monoConstant = CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO
            val nirConstant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR
            } else {
                -1
            }
            if (cfa == monoConstant || (nirConstant >= 0 && cfa == nirConstant)) {
                return true
            }
        }

        // On Redmi Note 11 Pro (4 rear cameras: 0=108MP Main, 2=8MP UW, 3=2MP Macro, 4=2MP Depth),
        // preserve 2MP Macro ("3") even when HAL reports fixed-focus 0f diopters, while skipping
        // 2MP Depth ("4") and other fixed-focus <=2.6MP depth helpers.
        if (!isFrontFacing && !hasFlash && numericId != null && numericId >= 3) {
            if (isRedmiNote11Pro() && cameraId == "4") {
                return true
            }
            if (isRedmiNote11Pro() && cameraId == "3") {
                return false
            }
            val maxMp = captureSizes.maxOfOrNull { it.megapixels } ?: 0f
            val isFixedFocusDepth = maxMp in 0.1f..2.6f && minFocusDiopters < 4.0f
            if (isFixedFocusDepth) {
                return true
            }
        }
        return false
    }

    /**
     * Detects Xiaomi/Redmi's dedicated close-focus Macro sensor (e.g. 2MP `ofilm_gc02m1_i` on
     * Redmi Note 11 Pro ID "3" or high-diopter <= 5.5MP macro lens).
     */
    fun isMacroSensor(
        cameraId: String = "",
        focalLengthMm: Float,
        minFocusDiopters: Float,
        captureSizes: List<Size2D>,
        isFrontFacing: Boolean,
        hasFlash: Boolean
    ): Boolean {
        if (isFrontFacing) return false
        if (isRedmiNote11Pro() && cameraId == "3") return true
        if (hasFlash) return false
        val maxMp = captureSizes.maxOfOrNull { it.megapixels } ?: 0f
        return maxMp in 0.5f..5.5f && (minFocusDiopters >= 10f || focalLengthMm <= 2.3f)
    }

    /**
     * Selects capture size on Xiaomi sensors:
     * - When [preferFullHighRes] is true (e.g. 108MP Ultra-HD single capture), picks the highest
     *   available resolution up to 108MP.
     * - Otherwise caps huge unbinned 48MP/64MP/108MP JPEG streams to fast pixel-binned 12MP-16MP
     *   sizes (e.g. 4000x3000 on Samsung HM2) so multi-frame HDR/Night stays sharp and never OOMs.
     */
    fun selectSafeCaptureSize(
        captureSizes: List<Size2D>,
        targetRatio: Float,
        preferFullHighRes: Boolean = false
    ): Size2D? {
        val ratioMatched = captureSizes.filter { abs(it.aspectRatio - targetRatio) <= 0.06f }
        val pool = ratioMatched.ifEmpty { captureSizes }
        if (pool.isEmpty()) return null

        if (preferFullHighRes) {
            return pool.maxByOrNull { it.width.toLong() * it.height.toLong() }
        }

        val binnedCandidates = pool.filter { it.megapixels <= 17.5f }
        return if (binnedCandidates.isNotEmpty()) {
            binnedCandidates.maxByOrNull { it.width.toLong() * it.height.toLong() }
        } else {
            pool.minByOrNull { it.width.toLong() * it.height.toLong() }
        }
    }

    /**
     * Applies Redmi Note 11 Pro / MediaTek Helio G96 / Samsung HM2 hardware ISP safeguards:
     * - Explicitly disables hidden scene modes (`CONTROL_SCENE_MODE_DISABLED`).
     * - Enables Lens Shading correction (`SHADING_MODE`) for uniform 108MP HM2 corners.
     * - Enables Hot-Pixel correction (`HOT_PIXEL_MODE`) for clean Night / Long Exposure frames.
     * - Enables simple Face Detection statistics on Front / Portrait for skin-aware AE/AF.
     */
    fun applyPlatformIspSafeguards(
        builder: CaptureRequest.Builder,
        characteristics: CameraCharacteristics,
        lens: LensInfo,
        settings: ProSettings,
        isStillCapture: Boolean
    ) {
        if (!isXiaomiDevice() && !isRedmiNote11Pro() && !isMediaTekPlatform()) return

        val sceneModes = characteristics
            .get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)
            ?.toSet()
            ?: emptySet()
        if (CameraMetadata.CONTROL_SCENE_MODE_DISABLED in sceneModes) {
            builder.set(CaptureRequest.CONTROL_SCENE_MODE, CameraMetadata.CONTROL_SCENE_MODE_DISABLED)
        }

        val shadingModes = characteristics
            .get(CameraCharacteristics.SHADING_AVAILABLE_MODES)
            ?.toSet()
            ?: emptySet()
        val desiredShading = if (isStillCapture) {
            CameraMetadata.SHADING_MODE_HIGH_QUALITY
        } else {
            CameraMetadata.SHADING_MODE_FAST
        }
        if (desiredShading in shadingModes) {
            builder.set(CaptureRequest.SHADING_MODE, desiredShading)
        } else if (CameraMetadata.SHADING_MODE_FAST in shadingModes) {
            builder.set(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_FAST)
        }

        val hotPixelModes = characteristics
            .get(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES)
            ?.toSet()
            ?: emptySet()
        val desiredHotPixel = if (isStillCapture) {
            CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY
        } else {
            CameraMetadata.HOT_PIXEL_MODE_FAST
        }
        if (desiredHotPixel in hotPixelModes) {
            builder.set(CaptureRequest.HOT_PIXEL_MODE, desiredHotPixel)
        } else if (CameraMetadata.HOT_PIXEL_MODE_FAST in hotPixelModes) {
            builder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_FAST)
        }

        if (lens.isFrontFacing || settings.captureMode == CaptureMode.PORTRAIT) {
            val faceModes = characteristics
                .get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
                ?.toSet()
                ?: emptySet()
            if (CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE in faceModes) {
                builder.set(
                    CaptureRequest.STATISTICS_FACE_DETECT_MODE,
                    CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE
                )
            }
        }
    }
}
