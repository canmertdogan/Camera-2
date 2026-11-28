package com.camera20.pro.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.view.Surface
import androidx.exifinterface.media.ExifInterface
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CaptureRequestSpec
import com.camera20.pro.domain.model.CaptureTelemetry
import com.camera20.pro.domain.model.CapturedFrameBundle
import com.camera20.pro.domain.model.FlashMode
import com.camera20.pro.domain.model.HardwareLevel
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.Size2D
import com.camera20.pro.domain.model.WhiteBalancePreset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Production Camera2 session controller managing lens opening, live manual/auto repeating
 * requests, tap-to-focus/metering, telemetry extraction, multi-frame burst capture, and RAW DNG.
 */
class Camera2Controller(private val context: Context) {

    private val cameraManager: CameraManager? =
        context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val _telemetry = MutableStateFlow(CaptureTelemetry())
    val telemetry: StateFlow<CaptureTelemetry> = _telemetry.asStateFlow()

    private val _activeLens = MutableStateFlow<LensInfo?>(null)
    val activeLens: StateFlow<LensInfo?> = _activeLens.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError.asStateFlow()

    private val stateLock = Any()
    private val captureMutex = Mutex()

    private var openGeneration: Long = 0L
    private var handlerThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var jpegImageReader: ImageReader? = null
    private var rawImageReader: ImageReader? = null

    private var currentLens: LensInfo? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentSettings: ProSettings = ProSettings()
    private var currentPreviewSize: Size2D = Size2D(1440, 1080)
    private var currentCaptureSize: Size2D = Size2D(4000, 3000)
    private var currentRawSize: Size2D? = null
    private var onPreviewSizeSelectedCallback: ((Size2D) -> Unit)? = null

    @Volatile
    private var currentAfRegions: Array<MeteringRectangle>? = null
    @Volatile
    private var currentAeRegions: Array<MeteringRectangle>? = null
    @Volatile
    private var splitAeLocked: Boolean? = null
    @Volatile
    private var lastAwbGains: RggbChannelVector? = null
    @Volatile
    private var lastAwbTransform: ColorSpaceTransform? = null

    @Volatile
    private var activeCollector: CaptureCollector? = null

    @Volatile
    private var preCaptureAfDeferred: CompletableDeferred<Unit>? = null

    private val repeatingCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            updateTelemetryFromResult(result)
            val afState = result.get(CaptureResult.CONTROL_AF_STATE)
            val pendingAf = preCaptureAfDeferred
            if (pendingAf != null && !pendingAf.isCompleted && isAfSettled(afState)) {
                pendingAf.complete(Unit)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        lens: LensInfo,
        previewSurfaceTexture: SurfaceTexture,
        initialSettings: ProSettings,
        onPreviewSizeSelected: (Size2D) -> Unit
    ) {
        val manager = cameraManager ?: run {
            _cameraError.value = "Camera service unavailable"
            return
        }

        val generation: Long
        val handler: Handler
        val characteristics: CameraCharacteristics

        synchronized(stateLock) {
            generation = ++openGeneration
            closeCameraResourcesLocked(quitThread = false)

            characteristics = try {
                manager.getCameraCharacteristics(lens.cameraId)
            } catch (e: CameraAccessException) {
                _cameraError.value = "Failed to inspect camera ${lens.cameraId}: ${e.message}"
                return
            } catch (e: IllegalArgumentException) {
                _cameraError.value = "Unknown camera ${lens.cameraId}: ${e.message}"
                return
            } catch (e: RuntimeException) {
                _cameraError.value = "Camera error: ${e.message}"
                return
            }

            handler = ensureBackgroundHandlerLocked()

            val clampedSettings = ProSettingsFormatter.clampProSettings(initialSettings, lens)
            val previewSize = selectPreviewSize(lens, clampedSettings)
            val captureSize = selectCaptureSize(lens, clampedSettings)
            val rawSize = selectRawSize(characteristics, lens)

            currentLens = lens
            currentCharacteristics = characteristics
            currentSettings = clampedSettings
            currentPreviewSize = previewSize
            currentCaptureSize = captureSize
            currentRawSize = rawSize
            onPreviewSizeSelectedCallback = onPreviewSizeSelected
            currentAfRegions = null
            currentAeRegions = null
            splitAeLocked = null
            lastAwbGains = null
            lastAwbTransform = null
            this.previewSurfaceTexture = previewSurfaceTexture

            previewSurfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(previewSurfaceTexture)
            jpegImageReader = createJpegImageReader(captureSize, handler)
            rawImageReader = if (shouldAttachRawReader(lens, clampedSettings) && rawSize != null) {
                createRawImageReader(rawSize, handler)
            } else {
                null
            }
        }

        _cameraError.value = null
        _activeLens.value = lens
        _telemetry.value = CaptureTelemetry(
            iso = lens.isoRange.first.coerceAtLeast(100),
            exposureTimeNs = 16_666_666L.coerceIn(lens.exposureTimeRangeNs),
            aperture = lens.aperture,
            focalLengthMm = lens.focalLengthMm,
            focusState = if (initialSettings.focusAuto) "AF-C" else "MF",
            isStabilized = isStabilizationActive(characteristics, lens, initialSettings)
        )

        onPreviewSizeSelected(currentPreviewSize)

        val stateCallback = object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                var stale = false
                synchronized(stateLock) {
                    if (generation != openGeneration) {
                        stale = true
                    } else {
                        cameraDevice = camera
                    }
                }
                if (stale) {
                    safeCloseDevice(camera)
                    return
                }
                createSessionInternal(generation, onConfigured = null)
            }

            override fun onDisconnected(camera: CameraDevice) {
                safeCloseDevice(camera)
                synchronized(stateLock) {
                    if (generation == openGeneration) {
                        captureSession = null
                        cameraDevice = null
                    }
                }
            }

            override fun onError(camera: CameraDevice, error: Int) {
                safeCloseDevice(camera)
                synchronized(stateLock) {
                    if (generation == openGeneration) {
                        captureSession = null
                        cameraDevice = null
                        _cameraError.value = mapCameraDeviceError(error)
                    }
                }
            }
        }

        try {
            manager.openCamera(lens.cameraId, stateCallback, handler)
        } catch (e: SecurityException) {
            _cameraError.value = "Camera permission denied"
        } catch (e: CameraAccessException) {
            _cameraError.value = "Unable to open camera: ${e.message}"
        } catch (e: IllegalArgumentException) {
            _cameraError.value = "Invalid camera configuration: ${e.message}"
        } catch (e: RuntimeException) {
            _cameraError.value = "Camera open failed: ${e.message}"
        }
    }

    fun closeCamera() {
        val collector = activeCollector
        activeCollector = null
        collector?.cancel()
        preCaptureAfDeferred?.cancel()
        preCaptureAfDeferred = null

        synchronized(stateLock) {
            openGeneration++
            closeCameraResourcesLocked(quitThread = true)
            currentLens = null
            currentCharacteristics = null
            onPreviewSizeSelectedCallback = null
            currentAfRegions = null
            currentAeRegions = null
            splitAeLocked = null
        }
        _activeLens.value = null
    }

    fun updateSettings(settings: ProSettings) {
        val generation: Long
        val needRawReconfigure: Boolean
        val needPreviewReconfigure: Boolean
        val needCaptureReconfigure: Boolean
        val updatedPreviewSize: Size2D
        val previewCallback: ((Size2D) -> Unit)?
        val isStabilized: Boolean
        synchronized(stateLock) {
            val lens = currentLens ?: return
            currentSettings = ProSettingsFormatter.clampProSettings(settings, lens)
            if (!currentSettings.splitAeAfEnabled) {
                splitAeLocked = null
            }
            generation = openGeneration
            val wantRaw = shouldAttachRawReader(lens, currentSettings) && currentRawSize != null
            needRawReconfigure = wantRaw && rawImageReader == null && cameraDevice != null

            val desiredPreviewSize = selectPreviewSize(lens, currentSettings)
            needPreviewReconfigure = desiredPreviewSize != currentPreviewSize &&
                previewSurfaceTexture != null &&
                cameraDevice != null
            if (needPreviewReconfigure) {
                currentPreviewSize = desiredPreviewSize
                previewSurfaceTexture?.setDefaultBufferSize(desiredPreviewSize.width, desiredPreviewSize.height)
            }

            val desiredCaptureSize = selectCaptureSize(lens, currentSettings)
            needCaptureReconfigure = desiredCaptureSize != currentCaptureSize &&
                backgroundHandler != null &&
                cameraDevice != null
            if (needCaptureReconfigure) {
                currentCaptureSize = desiredCaptureSize
                try {
                    jpegImageReader?.close()
                } catch (_: Exception) {
                }
                jpegImageReader = createJpegImageReader(desiredCaptureSize, backgroundHandler!!)
            }

            updatedPreviewSize = currentPreviewSize
            previewCallback = onPreviewSizeSelectedCallback
            isStabilized = isStabilizationActive(currentCharacteristics, lens, currentSettings)
        }

        _telemetry.value = _telemetry.value.copy(isStabilized = isStabilized)

        if (needPreviewReconfigure) {
            previewCallback?.invoke(updatedPreviewSize)
        }

        if (needRawReconfigure || needPreviewReconfigure || needCaptureReconfigure) {
            createSessionInternal(generation, onConfigured = null)
        } else {
            applyPreviewRepeating()
        }
    }

    /**
     * Updates manual focus distance (normalized `0f..1f`) on the active repeating request
     * for smooth A -> B focus pull transitions without rebuilding the capture session.
     */
    fun setManualFocusNormalized(norm: Float) {
        val clampedNorm = if (norm.isFinite()) norm.coerceIn(0f, 1f) else 0f
        synchronized(stateLock) {
            if (currentLens == null || cameraDevice == null || captureSession == null) return
            currentSettings = currentSettings.copy(
                focusAuto = false,
                focusDistanceNormalized = clampedNorm
            )
        }
        applyPreviewRepeating()
    }

    fun triggerFocusAndMetering(normX: Float, normY: Float, lockAfterFocus: Boolean) {
        val device: CameraDevice
        val session: CameraCaptureSession
        val lens: LensInfo
        val characteristics: CameraCharacteristics
        val surface: Surface
        val handler: Handler
        val settings: ProSettings

        synchronized(stateLock) {
            device = cameraDevice ?: return
            session = captureSession ?: return
            lens = currentLens ?: return
            characteristics = currentCharacteristics ?: return
            surface = previewSurface ?: return
            handler = backgroundHandler ?: return
            settings = currentSettings.copy(aeAfLocked = lockAfterFocus)
            currentSettings = settings

            val activeArray = getActiveArrayRect(characteristics, lens)
            val meteringRect = CoordinateMapper.mapTapToMeteringRect(
                normX = normX,
                normY = normY,
                activeArray = activeArray,
                sensorOrientation = lens.sensorOrientation,
                isFrontFacing = lens.isFrontFacing,
                zoomRatio = settings.zoomRatio
            )

            val maxAf = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
            val maxAe = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
            currentAfRegions = if (maxAf > 0) arrayOf(meteringRect) else null
            if (!settings.splitAeAfEnabled) {
                currentAeRegions = if (maxAe > 0) arrayOf(meteringRect) else null
                splitAeLocked = null
            }
        }

        try {
            val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applySettingsToRequestBuilder(
                    builder = this,
                    lens = lens,
                    characteristics = characteristics,
                    settings = settings,
                    isStillCapture = false
                )
                val afModes = characteristics
                    .get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    ?.toSet()
                    ?: emptySet()
                if (settings.focusAuto && get(CaptureRequest.CONTROL_AF_MODE) != CaptureRequest.CONTROL_AF_MODE_OFF) {
                    if (lockAfterFocus) {
                        if (CaptureRequest.CONTROL_AF_MODE_AUTO in afModes) {
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                        }
                        set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                    } else {
                        set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
                    }
                }
                if (!settings.splitAeAfEnabled &&
                    settings.isoAuto &&
                    settings.shutterAuto &&
                    lens.hardwareLevel != HardwareLevel.LEGACY
                ) {
                    set(
                        CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                        CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START
                    )
                }
            }
            session.capture(triggerBuilder.build(), repeatingCallback, handler)
        } catch (_: CameraAccessException) {
            // Safe ignore if session closed concurrently
        } catch (_: IllegalStateException) {
        } catch (_: IllegalArgumentException) {
        }

        applyPreviewRepeating()
    }

    /**
     * Triggers independent AE metering at ([aeNormX], [aeNormY]) without altering [currentAfRegions].
     */
    fun triggerSplitMetering(aeNormX: Float, aeNormY: Float, lockAe: Boolean) {
        val device: CameraDevice
        val session: CameraCaptureSession
        val lens: LensInfo
        val characteristics: CameraCharacteristics
        val surface: Surface
        val handler: Handler
        val settings: ProSettings

        synchronized(stateLock) {
            device = cameraDevice ?: return
            session = captureSession ?: return
            lens = currentLens ?: return
            characteristics = currentCharacteristics ?: return
            surface = previewSurface ?: return
            handler = backgroundHandler ?: return
            settings = currentSettings

            val activeArray = getActiveArrayRect(characteristics, lens)
            val aeRect = CoordinateMapper.mapTapToMeteringRect(
                normX = aeNormX,
                normY = aeNormY,
                activeArray = activeArray,
                sensorOrientation = lens.sensorOrientation,
                isFrontFacing = lens.isFrontFacing,
                zoomRatio = settings.zoomRatio
            )

            val maxAe = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
            currentAeRegions = if (maxAe > 0) arrayOf(aeRect) else null
            splitAeLocked = lockAe
        }

        try {
            val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applySettingsToRequestBuilder(
                    builder = this,
                    lens = lens,
                    characteristics = characteristics,
                    settings = settings,
                    isStillCapture = false
                )
                if (lens.hardwareLevel != HardwareLevel.LEGACY) {
                    if (lockAe) {
                        set(CaptureRequest.CONTROL_AE_LOCK, true)
                    } else {
                        set(CaptureRequest.CONTROL_AE_LOCK, false)
                        if (settings.isoAuto && settings.shutterAuto) {
                            set(
                                CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                                CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START
                            )
                        }
                    }
                }
            }
            session.capture(triggerBuilder.build(), repeatingCallback, handler)
        } catch (_: CameraAccessException) {
            // Safe ignore if session closed concurrently
        } catch (_: IllegalStateException) {
        } catch (_: IllegalArgumentException) {
        }

        applyPreviewRepeating()
    }

    /**
     * Clears any custom tap-to-focus / split-AE metering regions and returns to default metering.
     */
    fun clearCustomMeteringRegions() {
        synchronized(stateLock) {
            currentAfRegions = null
            currentAeRegions = null
            splitAeLocked = null
        }
        applyPreviewRepeating()
    }

    suspend fun capturePhoto(spec: CaptureRequestSpec): Result<CapturedFrameBundle> = captureMutex.withLock {
        val snapshot = synchronized(stateLock) {
            val device = cameraDevice
            val session = captureSession
            val lens = currentLens
            val characteristics = currentCharacteristics
            val jpegReader = jpegImageReader
            val previewSurf = previewSurface
            val handler = backgroundHandler
            if (device == null || session == null || lens == null || characteristics == null ||
                jpegReader == null || previewSurf == null || handler == null
            ) {
                null
            } else {
                CaptureSnapshot(
                    generation = openGeneration,
                    device = device,
                    session = session,
                    lens = lens,
                    characteristics = characteristics,
                    jpegReader = jpegReader,
                    rawReader = rawImageReader,
                    previewSurface = previewSurf,
                    handler = handler,
                    settings = ProSettingsFormatter.clampProSettings(spec.settings, lens)
                )
            }
        } ?: return@withLock Result.failure(IllegalStateException("Camera is not open"))

        val expectRaw = snapshot.lens.supportsRaw &&
            (spec.mode == CaptureMode.RAW || snapshot.settings.rawSaveEnabled) &&
            currentRawSize != null

        val activeSnapshot = if (expectRaw && snapshot.rawReader == null) {
            val reconfigured = reconfigureSessionSuspend(snapshot.generation, attachRaw = true)
            if (!reconfigured) {
                return@withLock Result.failure(IllegalStateException("Failed to configure RAW capture session"))
            }
            synchronized(stateLock) {
                val device = cameraDevice ?: return@withLock Result.failure(IllegalStateException("Camera closed"))
                val session = captureSession ?: return@withLock Result.failure(IllegalStateException("Session closed"))
                val jpegReader = jpegImageReader ?: return@withLock Result.failure(IllegalStateException("JPEG reader closed"))
                val previewSurf = previewSurface ?: return@withLock Result.failure(IllegalStateException("Surface closed"))
                val handler = backgroundHandler ?: return@withLock Result.failure(IllegalStateException("Handler closed"))
                snapshot.copy(
                    device = device,
                    session = session,
                    jpegReader = jpegReader,
                    rawReader = rawImageReader,
                    previewSurface = previewSurf,
                    handler = handler
                )
            }
        } else {
            snapshot
        }

        val highResActive = XiaomiCameraProfile.isHighResCaptureActive(activeSnapshot.lens, activeSnapshot.settings)
        val burstCount = if (highResActive) {
            1
        } else {
            FlagshipCapturePlanner.computeBurstCount(
                mode = spec.mode,
                requestedBurstCount = spec.burstCount,
                maxFallbackBurst = MAX_BURST_FRAMES
            )
        }
        val collector = CaptureCollector(
            expectedJpegCount = burstCount,
            expectRaw = expectRaw && activeSnapshot.rawReader != null
        )

        try {
            // Quick pre-capture AF convergence if auto-focus is active, supported by lens, and not locked.
            if (activeSnapshot.settings.focusAuto &&
                activeSnapshot.lens.supportsManualFocus &&
                !activeSnapshot.settings.aeAfLocked &&
                activeSnapshot.lens.hardwareLevel != HardwareLevel.LEGACY
            ) {
                val afDeferred = CompletableDeferred<Unit>()
                preCaptureAfDeferred = afDeferred
                withTimeoutOrNull(PRECAPTURE_AF_TIMEOUT_MS) {
                    afDeferred.await()
                }
                preCaptureAfDeferred = null
            }

            activeCollector = collector

            val jpegOrientation = CoordinateMapper.computeJpegOrientation(
                sensorOrientation = activeSnapshot.lens.sensorOrientation,
                deviceRotationDegrees = spec.rotationDegrees,
                isFrontFacing = activeSnapshot.lens.isFrontFacing
            )

            val availableAeModes = activeSnapshot.characteristics
                .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
                ?.toSet()
                ?: emptySet()
            val manualAeActive = (!activeSnapshot.settings.isoAuto || !activeSnapshot.settings.shutterAuto) &&
                activeSnapshot.lens.supportsManualSensor &&
                (CaptureRequest.CONTROL_AE_MODE_OFF in availableAeModes)

            val frameOverrides = FlagshipCapturePlanner.buildFrameOverrides(
                mode = spec.mode,
                burstCount = burstCount,
                settings = activeSnapshot.settings,
                lens = activeSnapshot.lens,
                aebEvStep = spec.aebEvStep,
                manualShutterActive = manualAeActive,
                fallbackExposureTimeNs = _telemetry.value.exposureTimeNs
            )

            // Attach RAW capture to the 0 EV center frame in AEB, or frame 0 otherwise.
            val primaryIndex = if (spec.mode == CaptureMode.AEB && frameOverrides.size >= 2) 1 else 0

            val requests = frameOverrides.mapIndexed { index, frameOverride ->
                activeSnapshot.device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(activeSnapshot.jpegReader.surface)
                    if (collector.expectRaw && index == primaryIndex) {
                        activeSnapshot.rawReader?.surface?.let { addTarget(it) }
                    }
                    // Include preview surface only when supported cleanly; some LEGACY devices
                    // stall if preview surface is not attached on still capture, while FULL+ works great without.
                    if (activeSnapshot.lens.hardwareLevel == HardwareLevel.LEGACY) {
                        addTarget(activeSnapshot.previewSurface)
                    }
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    set(CaptureRequest.JPEG_QUALITY, JPEG_QUALITY)
                    applySettingsToRequestBuilder(
                        builder = this,
                        lens = activeSnapshot.lens,
                        characteristics = activeSnapshot.characteristics,
                        settings = activeSnapshot.settings,
                        isStillCapture = true,
                        evOffsetOverride = frameOverride.evOffsetSteps,
                        exposureTimeNsOverride = frameOverride.exposureTimeNsOverride
                    )
                }.build()
            }
            val primaryRequest = requests.getOrNull(primaryIndex)

            val captureCallback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult
                ) {
                    collector.results.add(result)
                    if (request == primaryRequest && collector.primaryResult == null) {
                        collector.primaryResult = result
                    }
                    updateTelemetryFromResult(result)
                    if ((collector.results.size + collector.failedCount) >= burstCount &&
                        !collector.allCaptureCallbacksDone.isCompleted
                    ) {
                        collector.allCaptureCallbacksDone.complete(Unit)
                    }
                }

                override fun onCaptureFailed(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    failure: CaptureFailure
                ) {
                    collector.failedCount++
                    if ((collector.results.size + collector.failedCount) >= burstCount &&
                        !collector.allCaptureCallbacksDone.isCompleted
                    ) {
                        collector.allCaptureCallbacksDone.complete(Unit)
                    }
                }

                override fun onCaptureSequenceCompleted(
                    session: CameraCaptureSession,
                    sequenceId: Int,
                    frameNumber: Long
                ) {
                    if (!collector.allCaptureCallbacksDone.isCompleted) {
                        collector.allCaptureCallbacksDone.complete(Unit)
                    }
                }

                override fun onCaptureSequenceAborted(
                    session: CameraCaptureSession,
                    sequenceId: Int
                ) {
                    if (!collector.allCaptureCallbacksDone.isCompleted) {
                        collector.allCaptureCallbacksDone.complete(Unit)
                    }
                }
            }

            if (requests.size == 1) {
                activeSnapshot.session.capture(requests.first(), captureCallback, activeSnapshot.handler)
            } else {
                activeSnapshot.session.captureBurst(requests, captureCallback, activeSnapshot.handler)
            }

            val totalExposureMs = frameOverrides.sumOf { override ->
                val expNs = override.exposureTimeNsOverride
                    ?: if (manualAeActive && !activeSnapshot.settings.shutterAuto) {
                        activeSnapshot.settings.exposureTimeNs
                    } else {
                        1_000_000_000L
                    }
                (expNs / 1_000_000L).coerceAtLeast(350L)
            }
            val totalTimeoutMs = BASE_CAPTURE_TIMEOUT_MS + totalExposureMs

            val jpegList = mutableListOf<ByteArray>()
            withTimeoutOrNull(totalTimeoutMs) {
                while (jpegList.size < burstCount) {
                    val remainingExpected = (burstCount - collector.failedCount).coerceAtLeast(0)
                    if (jpegList.size >= remainingExpected && collector.allCaptureCallbacksDone.isCompleted) {
                        break
                    }
                    val channelResult = if (collector.allCaptureCallbacksDone.isCompleted && collector.failedCount > 0) {
                        withTimeoutOrNull(350L) { collector.jpegChannel.receiveCatching() }
                    } else {
                        collector.jpegChannel.receiveCatching()
                    }
                    val bytes = channelResult?.getOrNull()
                    if (bytes == null) {
                        if (channelResult?.isClosed == true ||
                            (collector.allCaptureCallbacksDone.isCompleted && collector.failedCount > 0)
                        ) {
                            break
                        }
                    } else {
                        jpegList.add(bytes)
                    }
                }
            }

            withTimeoutOrNull(2_500L) {
                collector.allCaptureCallbacksDone.await()
            }

            val bitmaps = withContext(Dispatchers.Default) {
                jpegList.mapNotNull { bytes -> decodeUprightBitmap(bytes) }
            }

            if (bitmaps.isEmpty()) {
                return@withLock Result.failure(IllegalStateException("Capture timed out or produced no frames"))
            }

            val primaryResult = collector.primaryResult ?: collector.results.firstOrNull()
            val dngBytes: ByteArray? = if (collector.expectRaw) {
                val rawImage = withTimeoutOrNull(3_000L) { collector.rawImageDeferred.await() }
                if (rawImage != null && primaryResult != null) {
                    withContext(Dispatchers.IO) {
                        serializeDng(
                            characteristics = activeSnapshot.characteristics,
                            captureResult = primaryResult,
                            rawImage = rawImage,
                            jpegOrientationDegrees = jpegOrientation
                        )
                    }
                } else {
                    rawImage?.close()
                    null
                }
            } else {
                null
            }

            val finalTelemetry = _telemetry.value
            Result.success(
                CapturedFrameBundle(
                    frames = bitmaps,
                    dngBytes = dngBytes,
                    iso = primaryResult?.get(CaptureResult.SENSOR_SENSITIVITY) ?: finalTelemetry.iso,
                    exposureTimeNs = primaryResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                        ?: finalTelemetry.exposureTimeNs,
                    focalLengthMm = primaryResult?.get(CaptureResult.LENS_FOCAL_LENGTH)
                        ?: activeSnapshot.lens.focalLengthMm,
                    aperture = primaryResult?.get(CaptureResult.LENS_APERTURE)
                        ?: activeSnapshot.lens.aperture,
                    rotationDegrees = spec.rotationDegrees,
                    isFrontFacing = activeSnapshot.lens.isFrontFacing
                )
            )
        } catch (e: CameraAccessException) {
            Result.failure(e)
        } catch (e: IllegalStateException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        } catch (e: RuntimeException) {
            Result.failure(e)
        } finally {
            activeCollector = null
            preCaptureAfDeferred = null
            collector.closeRemainingRawIfAny()
            applyPreviewRepeating()
        }
    }

    private suspend fun reconfigureSessionSuspend(generation: Long, attachRaw: Boolean): Boolean =
        suspendCancellableCoroutine { cont ->
            synchronized(stateLock) {
                if (generation != openGeneration) {
                    cont.resume(false)
                    return@suspendCancellableCoroutine
                }
                val lens = currentLens
                val handler = backgroundHandler
                val rawSize = currentRawSize
                if (attachRaw && rawImageReader == null && lens != null && handler != null && rawSize != null) {
                    rawImageReader = createRawImageReader(rawSize, handler)
                }
            }
            createSessionInternal(generation) { configured ->
                if (cont.isActive) {
                    cont.resume(configured)
                }
            }
        }

    private fun createSessionInternal(
        generation: Long,
        onConfigured: ((Boolean) -> Unit)?
    ) {
        val device: CameraDevice
        val surfaces: List<Surface>
        val handler: Handler
        val lens: LensInfo
        val settings: ProSettings

        synchronized(stateLock) {
            if (generation != openGeneration) {
                onConfigured?.invoke(false)
                return
            }
            device = cameraDevice ?: run {
                onConfigured?.invoke(false)
                return
            }
            val prevSurface = previewSurface ?: run {
                onConfigured?.invoke(false)
                return
            }
            val jpegSurface = jpegImageReader?.surface ?: run {
                onConfigured?.invoke(false)
                return
            }
            handler = backgroundHandler ?: run {
                onConfigured?.invoke(false)
                return
            }
            lens = currentLens ?: run {
                onConfigured?.invoke(false)
                return
            }
            settings = currentSettings
            if (shouldAttachRawReader(lens, settings) && rawImageReader == null) {
                currentRawSize?.let { rawImageReader = createRawImageReader(it, handler) }
            }

            surfaces = buildList {
                add(prevSurface)
                add(jpegSurface)
                rawImageReader?.surface?.let { add(it) }
            }
        }

        val sessionCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                var stale = false
                synchronized(stateLock) {
                    if (generation != openGeneration) {
                        stale = true
                    } else {
                        captureSession = session
                    }
                }
                if (stale) {
                    safeCloseSession(session)
                    onConfigured?.invoke(false)
                    return
                }
                applyPreviewRepeating()
                onConfigured?.invoke(true)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                safeCloseSession(session)
                synchronized(stateLock) {
                    if (generation == openGeneration) {
                        _cameraError.value = "Failed to configure camera session"
                    }
                }
                onConfigured?.invoke(false)
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputConfigs = surfaces.map { OutputConfiguration(it) }
                val executor = Executor { command -> handler.post(command) }
                val sessionConfig = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    outputConfigs,
                    executor,
                    sessionCallback
                )
                device.createCaptureSession(sessionConfig)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(surfaces, sessionCallback, handler)
            }
        } catch (e: CameraAccessException) {
            _cameraError.value = "Session creation error: ${e.message}"
            onConfigured?.invoke(false)
        } catch (e: IllegalStateException) {
            onConfigured?.invoke(false)
        } catch (e: IllegalArgumentException) {
            _cameraError.value = "Invalid stream configuration: ${e.message}"
            onConfigured?.invoke(false)
        }
    }

    private fun applyPreviewRepeating() {
        val device: CameraDevice
        val session: CameraCaptureSession
        val surface: Surface
        val lens: LensInfo
        val characteristics: CameraCharacteristics
        val settings: ProSettings
        val handler: Handler

        synchronized(stateLock) {
            device = cameraDevice ?: return
            session = captureSession ?: return
            surface = previewSurface ?: return
            lens = currentLens ?: return
            characteristics = currentCharacteristics ?: return
            settings = currentSettings
            handler = backgroundHandler ?: return
        }

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applySettingsToRequestBuilder(
                    builder = this,
                    lens = lens,
                    characteristics = characteristics,
                    settings = settings,
                    isStillCapture = false
                )
            }
            session.setRepeatingRequest(builder.build(), repeatingCallback, handler)
        } catch (_: CameraAccessException) {
        } catch (_: IllegalStateException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun applySettingsToRequestBuilder(
        builder: CaptureRequest.Builder,
        lens: LensInfo,
        characteristics: CameraCharacteristics,
        settings: ProSettings,
        isStillCapture: Boolean,
        evOffsetOverride: Int = 0,
        exposureTimeNsOverride: Long? = null
    ) {
        val availableAeModes = characteristics
            .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
            ?.toSet()
            ?: emptySet()
        val availableAfModes = characteristics
            .get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            ?.toSet()
            ?: emptySet()
        val availableAwbModes = characteristics
            .get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
            ?.toSet()
            ?: emptySet()
        val availableEdgeModes = characteristics
            .get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            ?.toSet()
            ?: emptySet()
        val availableNrModes = characteristics
            .get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
            ?.toSet()
            ?: emptySet()
        val availableOisModes = characteristics
            .get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?.toSet()
            ?: emptySet()
        val availableVideoStabModes = characteristics
            .get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?.toSet()
            ?: emptySet()
        val availableFpsRanges = characteristics
            .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)

        val isVideoMode = settings.captureMode == CaptureMode.VIDEO
        val shutter180Active = isVideoMode && settings.shutter180RuleEnabled && lens.supportsManualSensor

        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)

        // 1. Exposure / ISO / Shutter / Flash
        val manualExposureRequested = !settings.isoAuto || !settings.shutterAuto || shutter180Active
        val canManualAe = manualExposureRequested &&
            lens.supportsManualSensor &&
            (CaptureRequest.CONTROL_AE_MODE_OFF in availableAeModes)

        if (canManualAe) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val targetIso = (if (!settings.isoAuto) settings.iso else _telemetry.value.iso)
                .coerceIn(lens.isoRange)
            val targetExp = (exposureTimeNsOverride
                ?: if (shutter180Active) {
                    ProSettingsFormatter.shutter180RuleNs(settings.videoFps.fps)
                } else if (!settings.shutterAuto) {
                    settings.exposureTimeNs
                } else {
                    _telemetry.value.exposureTimeNs
                })
                .coerceIn(lens.exposureTimeRangeNs)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, targetIso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, targetExp)
            if (isVideoMode && !isStillCapture) {
                val targetFrameDurationNs = (1_000_000_000L / settings.videoFps.fps.coerceAtLeast(1))
                    .coerceAtLeast(targetExp)
                val maxFrameDurationNs = characteristics
                    .get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION)
                val finalFrameDuration = if (maxFrameDurationNs != null && maxFrameDurationNs >= targetExp) {
                    targetFrameDurationNs.coerceAtMost(maxFrameDurationNs)
                } else {
                    targetFrameDurationNs
                }
                builder.set(CaptureRequest.SENSOR_FRAME_DURATION, finalFrameDuration)
            }
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (lens.hasFlash && settings.flashMode == FlashMode.TORCH) {
                    CaptureRequest.FLASH_MODE_TORCH
                } else if (lens.hasFlash && isStillCapture && settings.flashMode == FlashMode.ON) {
                    CaptureRequest.FLASH_MODE_SINGLE
                } else {
                    CaptureRequest.FLASH_MODE_OFF
                }
            )
        } else {
            applyAutoExposureAndFlash(builder, lens, availableAeModes, settings, isStillCapture)
            val targetEv = (settings.evCompensation + evOffsetOverride)
                .coerceIn(lens.exposureCompensationRange)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, targetEv)
            if (lens.hardwareLevel != HardwareLevel.LEGACY) {
                val effectiveAeLock = splitAeLocked ?: settings.aeAfLocked
                builder.set(CaptureRequest.CONTROL_AE_LOCK, effectiveAeLock)
            }
        }

        if (isVideoMode && !isStillCapture) {
            selectBestFpsRange(availableFpsRanges, settings.videoFps.fps)?.let { fpsRange ->
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
            }
        }

        // 2. Focus (Manual vs AF)
        if (!settings.focusAuto &&
            lens.supportsManualFocus &&
            (CaptureRequest.CONTROL_AF_MODE_OFF in availableAfModes)
        ) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val diopters = settings.focusDistanceNormalized.coerceIn(0f, 1f) * lens.minFocusDistanceDiopters
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
        } else {
            val afMode = when {
                settings.aeAfLocked && CaptureRequest.CONTROL_AF_MODE_AUTO in availableAfModes ->
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                isVideoMode && CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO in availableAfModes ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in availableAfModes ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                CaptureRequest.CONTROL_AF_MODE_AUTO in availableAfModes ->
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> CaptureRequest.CONTROL_AF_MODE_OFF
            }
            builder.set(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        // 3. Metering regions
        val maxAfRegions = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        val afRegions = currentAfRegions
        val aeRegions = currentAeRegions
        if (maxAfRegions > 0 && afRegions != null) {
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, afRegions)
        }
        if (maxAeRegions > 0 && aeRegions != null) {
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, aeRegions)
        }

        // 4. White Balance & Custom Kelvin/Tint
        applyWhiteBalance(builder, lens, availableAwbModes, settings, isStillCapture)

        // 5. Zoom (CONTROL_ZOOM_RATIO on API 30+ else SCALER_CROP_REGION)
        val clampedZoom = settings.zoomRatio.coerceIn(1.0f, lens.maxZoom.coerceAtLeast(1.0f))
        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else {
            null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && zoomRange != null) {
            builder.set(
                CaptureRequest.CONTROL_ZOOM_RATIO,
                clampedZoom.coerceIn(zoomRange.lower, zoomRange.upper)
            )
        } else {
            val activeArray = getActiveArrayRect(characteristics, lens)
            builder.set(
                CaptureRequest.SCALER_CROP_REGION,
                CoordinateMapper.computeZoomCropRegion(activeArray, clampedZoom)
            )
        }

        // 6. Edge & Noise Reduction quality
        val desiredEdge = if (isStillCapture) {
            CaptureRequest.EDGE_MODE_HIGH_QUALITY
        } else {
            CaptureRequest.EDGE_MODE_FAST
        }
        if (desiredEdge in availableEdgeModes) {
            builder.set(CaptureRequest.EDGE_MODE, desiredEdge)
        } else if (CaptureRequest.EDGE_MODE_HIGH_QUALITY in availableEdgeModes) {
            builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        }

        val desiredNr = if (isStillCapture) {
            CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
        } else {
            CaptureRequest.NOISE_REDUCTION_MODE_FAST
        }
        if (desiredNr in availableNrModes) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, desiredNr)
        } else if (CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY in availableNrModes) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        }

        // 7. Optical Image Stabilization (OIS) & Video Stabilization (EIS)
        val desiredOisMode = if (settings.stabilizationEnabled && lens.supportsOis) {
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
        } else {
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
        }
        if (desiredOisMode in availableOisModes) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, desiredOisMode)
        }

        if (isVideoMode && !isStillCapture) {
            val desiredVideoStab = if (settings.stabilizationEnabled &&
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON in availableVideoStabModes
            ) {
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            } else if (CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF in availableVideoStabModes) {
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            } else {
                null
            }
            if (desiredVideoStab != null) {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, desiredVideoStab)
            }
        } else if (CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF in availableVideoStabModes) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        // 8. Xiaomi / Redmi Note 11 Pro / MediaTek ISP Shading, Hot-Pixel, Antibanding, ToneMap & Scene safeguards
        val availableAntibanding = characteristics
            .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES)
            ?.toSet()
            ?: emptySet()
        if (CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO in availableAntibanding) {
            builder.set(
                CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
                CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO
            )
        }

        val availableToneMapModes = characteristics
            .get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
            ?.toSet()
            ?: emptySet()
        if (!settings.logProfileEnabled &&
            CaptureRequest.TONEMAP_MODE_HIGH_QUALITY in availableToneMapModes
        ) {
            builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY)
        } else if (CaptureRequest.TONEMAP_MODE_FAST in availableToneMapModes) {
            builder.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_FAST)
        }

        XiaomiCameraProfile.applyPlatformIspSafeguards(
            builder = builder,
            characteristics = characteristics,
            lens = lens,
            settings = settings,
            isStillCapture = isStillCapture
        )
    }

    private fun applyAutoExposureAndFlash(
        builder: CaptureRequest.Builder,
        lens: LensInfo,
        availableAeModes: Set<Int>,
        settings: ProSettings,
        isStillCapture: Boolean
    ) {
        if (!lens.hasFlash) {
            if (CaptureRequest.CONTROL_AE_MODE_ON in availableAeModes) {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            return
        }

        when (settings.flashMode) {
            FlashMode.OFF -> {
                if (CaptureRequest.CONTROL_AE_MODE_ON in availableAeModes) {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
            FlashMode.TORCH -> {
                if (CaptureRequest.CONTROL_AE_MODE_ON in availableAeModes) {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            FlashMode.AUTO -> {
                if (CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH in availableAeModes) {
                    builder.set(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                    )
                } else if (CaptureRequest.CONTROL_AE_MODE_ON in availableAeModes) {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
            FlashMode.ON -> {
                if (CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH in availableAeModes) {
                    builder.set(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    )
                    builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                } else {
                    if (CaptureRequest.CONTROL_AE_MODE_ON in availableAeModes) {
                        builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }
                    builder.set(
                        CaptureRequest.FLASH_MODE,
                        if (isStillCapture) CaptureRequest.FLASH_MODE_SINGLE else CaptureRequest.FLASH_MODE_OFF
                    )
                }
            }
        }
    }

    private fun applyWhiteBalance(
        builder: CaptureRequest.Builder,
        lens: LensInfo,
        availableAwbModes: Set<Int>,
        settings: ProSettings,
        isStillCapture: Boolean
    ) {
        val useCustomKelvin = settings.whiteBalancePreset == WhiteBalancePreset.CUSTOM ||
            (settings.whiteBalancePreset != WhiteBalancePreset.AUTO && abs(settings.wbTint) > 0.5f)

        val supportsCustomMatrix = lens.hardwareLevel != HardwareLevel.LEGACY &&
            (CaptureRequest.CONTROL_AWB_MODE_OFF in availableAwbModes) &&
            (lens.supportsManualPostProcessing || lens.hardwareLevel == HardwareLevel.FULL || lens.hardwareLevel == HardwareLevel.LEVEL_3)

        if (useCustomKelvin && supportsCustomMatrix) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(
                CaptureRequest.COLOR_CORRECTION_MODE,
                CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
            )
            val mults = ProSettingsFormatter.kelvinToRgbGains(settings.kelvin, settings.wbTint)
            val baseGains = lastAwbGains
            val finalVector = if (baseGains != null && baseGains.greenEven > 0.05f && baseGains.greenOdd > 0.05f) {
                RggbChannelVector(
                    (baseGains.red * mults[0]).coerceIn(0.4f, 4.5f),
                    (baseGains.greenEven * mults[1]).coerceIn(0.4f, 4.5f),
                    (baseGains.greenOdd * mults[2]).coerceIn(0.4f, 4.5f),
                    (baseGains.blue * mults[3]).coerceIn(0.4f, 4.5f)
                )
            } else {
                RggbChannelVector(
                    (1.55f * mults[0]).coerceIn(0.5f, 4.0f),
                    (1.0f * mults[1]).coerceIn(0.5f, 3.0f),
                    (1.0f * mults[2]).coerceIn(0.5f, 3.0f),
                    (1.45f * mults[3]).coerceIn(0.5f, 4.0f)
                )
            }
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, finalVector)
            builder.set(
                CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                lastAwbTransform ?: IDENTITY_COLOR_TRANSFORM
            )
            return
        }

        val desiredAwbMode = when (settings.whiteBalancePreset) {
            WhiteBalancePreset.AUTO -> CaptureRequest.CONTROL_AWB_MODE_AUTO
            WhiteBalancePreset.DAYLIGHT -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
            WhiteBalancePreset.CLOUDY -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
            WhiteBalancePreset.SHADE -> CaptureRequest.CONTROL_AWB_MODE_SHADE
            WhiteBalancePreset.TUNGSTEN -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
            WhiteBalancePreset.FLUORESCENT -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
            WhiteBalancePreset.CUSTOM -> when {
                settings.kelvin < 3800 -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
                settings.kelvin < 4800 -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
                settings.kelvin < 6000 -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
                settings.kelvin < 7000 -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
                else -> CaptureRequest.CONTROL_AWB_MODE_SHADE
            }
        }

        val finalAwbMode = when {
            desiredAwbMode in availableAwbModes -> desiredAwbMode
            CaptureRequest.CONTROL_AWB_MODE_AUTO in availableAwbModes -> CaptureRequest.CONTROL_AWB_MODE_AUTO
            else -> null
        }
        if (finalAwbMode != null) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, finalAwbMode)
        }
        // IMPORTANT (Xiaomi/MediaTek HAL fix): When CONTROL_AWB_MODE is active (!= OFF), do NOT
        // override COLOR_CORRECTION_MODE, because MediaTek HALs reset CCM/gains to uncalibrated
        // defaults (causing severe pink/magenta tint) if COLOR_CORRECTION_MODE_FAST is forced.
    }

    private fun updateTelemetryFromResult(result: TotalCaptureResult) {
        val lens = currentLens ?: return
        val settings = currentSettings

        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: _telemetry.value.iso
        val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: _telemetry.value.exposureTimeNs
        val aperture = result.get(CaptureResult.LENS_APERTURE) ?: lens.aperture
        val focalLength = result.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lens.focalLengthMm

        val awbModeResult = result.get(CaptureResult.CONTROL_AWB_MODE)
        if (awbModeResult != null && awbModeResult != CaptureResult.CONTROL_AWB_MODE_OFF) {
            result.get(CaptureResult.COLOR_CORRECTION_GAINS)?.let { gains ->
                if (gains.red.isFinite() && gains.greenEven.isFinite() && gains.blue.isFinite() && gains.greenEven > 0.05f) {
                    lastAwbGains = gains
                }
            }
            result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)?.let { transform ->
                lastAwbTransform = transform
            }
        }

        val afStateLabel = if (!settings.focusAuto) {
            "MF"
        } else {
            when (result.get(CaptureResult.CONTROL_AF_STATE)) {
                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED -> "AF-LOCK"
                CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> "AF-OK"
                CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN,
                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN -> "AF-SCAN"
                CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
                CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> "AF-MISS"
                else -> "AF-C"
            }
        }

        _telemetry.value = CaptureTelemetry(
            iso = iso,
            exposureTimeNs = expNs,
            aperture = aperture,
            focalLengthMm = focalLength,
            focusState = afStateLabel,
            isStabilized = isStabilizationActive(currentCharacteristics, lens, settings)
        )
    }

    private fun isAfSettled(afState: Int?): Boolean = when (afState) {
        CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
        CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
        CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
        CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> true
        else -> false
    }

    private fun createJpegImageReader(size: Size2D, handler: Handler): ImageReader {
        return ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, MAX_JPEG_IMAGES).apply {
            setOnImageAvailableListener({ reader ->
                val image = try {
                    reader.acquireNextImage()
                } catch (_: IllegalStateException) {
                    null
                } ?: return@setOnImageAvailableListener

                val bytes = try {
                    val buffer = image.planes[0].buffer
                    ByteArray(buffer.remaining()).also { buffer.get(it) }
                } catch (_: RuntimeException) {
                    null
                } finally {
                    image.close()
                }

                if (bytes != null) {
                    activeCollector?.jpegChannel?.trySend(bytes)
                }
            }, handler)
        }
    }

    private fun createRawImageReader(size: Size2D, handler: Handler): ImageReader {
        return ImageReader.newInstance(size.width, size.height, ImageFormat.RAW_SENSOR, MAX_RAW_IMAGES).apply {
            setOnImageAvailableListener({ reader ->
                val image = try {
                    reader.acquireNextImage()
                } catch (_: IllegalStateException) {
                    null
                } ?: return@setOnImageAvailableListener

                val collector = activeCollector
                if (collector != null && collector.expectRaw && collector.tryAttachRawImage(image)) {
                    // Ownership transferred to collector
                } else {
                    image.close()
                }
            }, handler)
        }
    }

    private fun serializeDng(
        characteristics: CameraCharacteristics,
        captureResult: TotalCaptureResult,
        rawImage: Image,
        jpegOrientationDegrees: Int
    ): ByteArray? {
        return try {
            ByteArrayOutputStream().use { baos ->
                DngCreator(characteristics, captureResult).use { dngCreator ->
                    dngCreator.setOrientation(degreesToExifOrientation(jpegOrientationDegrees))
                    dngCreator.writeImage(baos, rawImage)
                }
                baos.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                rawImage.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeUprightBitmap(jpegBytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, options)
            ?: return null

        val exifOrientation = try {
            ByteArrayInputStream(jpegBytes).use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return decoded
        }

        if (matrix.isIdentity) return decoded
        return try {
            val rotated = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                matrix,
                true
            )
            if (rotated !== decoded) decoded.recycle()
            rotated
        } catch (_: OutOfMemoryError) {
            decoded
        }
    }

    private fun degreesToExifOrientation(degrees: Int): Int = when (((degrees % 360) + 360) % 360) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }

    private fun selectPreviewSize(lens: LensInfo, settings: ProSettings): Size2D {
        return VideoStreamPlanner.selectPreviewSize(
            previewSizes = lens.previewSizes,
            captureMode = settings.captureMode,
            aspectRatio = settings.aspectRatio
        )
    }

    private fun selectBestFpsRange(availableRanges: Array<Range<Int>>?, targetFps: Int): Range<Int>? {
        if (availableRanges.isNullOrEmpty()) return null
        val bounds = availableRanges.map { it.lower to it.upper }
        val chosen = VideoStreamPlanner.selectBestFpsRangeBounds(bounds, targetFps) ?: return null
        return availableRanges.firstOrNull { it.lower == chosen.first && it.upper == chosen.second }
    }

    private fun isStabilizationActive(
        characteristics: CameraCharacteristics?,
        lens: LensInfo,
        settings: ProSettings
    ): Boolean {
        if (!settings.stabilizationEnabled) return false
        if (lens.supportsOis) return true
        if (settings.captureMode == CaptureMode.VIDEO && characteristics != null) {
            val videoStabModes = characteristics
                .get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            return videoStabModes?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
        }
        return false
    }

    private fun selectCaptureSize(lens: LensInfo, settings: ProSettings): Size2D {
        val targetRatio = when (settings.aspectRatio) {
            AspectRatioOption.RATIO_16_9 -> 16f / 9f
            AspectRatioOption.RATIO_4_3,
            AspectRatioOption.RATIO_1_1,
            AspectRatioOption.FULL -> 4f / 3f
        }
        val preferHighRes = XiaomiCameraProfile.isHighResCaptureActive(lens, settings)
        if (XiaomiCameraProfile.isXiaomiDevice() || XiaomiCameraProfile.isRedmiNote11Pro() || lens.supportsHighResMode) {
            XiaomiCameraProfile.selectSafeCaptureSize(
                captureSizes = lens.captureSizes,
                targetRatio = targetRatio,
                preferFullHighRes = preferHighRes
            )?.let { return it }
        }
        val ratioMatched = lens.captureSizes.filter { abs(it.aspectRatio - targetRatio) <= 0.06f }
        if (ratioMatched.isNotEmpty()) {
            return ratioMatched.maxByOrNull { it.width.toLong() * it.height.toLong() }!!
        }
        return lens.captureSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size2D(1920, 1440)
    }

    private fun selectRawSize(characteristics: CameraCharacteristics, lens: LensInfo): Size2D? {
        if (!lens.supportsRaw) return null
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val sizes = map.getOutputSizes(ImageFormat.RAW_SENSOR) ?: return null
        return sizes
            .filter { it.width > 0 && it.height > 0 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.let { Size2D(it.width, it.height) }
    }

    private fun shouldAttachRawReader(lens: LensInfo, settings: ProSettings): Boolean {
        return lens.supportsRaw && (settings.captureMode == CaptureMode.RAW || settings.rawSaveEnabled)
    }

    private fun getActiveArrayRect(characteristics: CameraCharacteristics, lens: LensInfo): Rect {
        val rect = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        return if (rect != null && rect.width() > 0 && rect.height() > 0) {
            rect
        } else {
            Rect(0, 0, lens.activeArrayWidth.coerceAtLeast(1), lens.activeArrayHeight.coerceAtLeast(1))
        }
    }

    private fun ensureBackgroundHandlerLocked(): Handler {
        val existing = backgroundHandler
        val existingThread = handlerThread
        if (existing != null && existingThread != null && existingThread.isAlive) {
            return existing
        }
        val thread = HandlerThread("Camera2ControllerThread").apply { start() }
        val handler = Handler(thread.looper)
        handlerThread = thread
        backgroundHandler = handler
        return handler
    }

    private fun closeCameraResourcesLocked(quitThread: Boolean) {
        captureSession?.let { safeCloseSession(it) }
        captureSession = null

        cameraDevice?.let { safeCloseDevice(it) }
        cameraDevice = null

        try {
            jpegImageReader?.close()
        } catch (_: Exception) {
        }
        jpegImageReader = null

        try {
            rawImageReader?.close()
        } catch (_: Exception) {
        }
        rawImageReader = null

        try {
            previewSurface?.release()
        } catch (_: Exception) {
        }
        previewSurface = null
        previewSurfaceTexture = null

        if (quitThread) {
            val thread = handlerThread
            if (thread != null && Thread.currentThread() !== thread) {
                thread.quitSafely()
            }
            handlerThread = null
            backgroundHandler = null
        }
    }

    private fun safeCloseSession(session: CameraCaptureSession) {
        try {
            session.close()
        } catch (_: Exception) {
        }
    }

    private fun safeCloseDevice(device: CameraDevice) {
        try {
            device.close()
        } catch (_: Exception) {
        }
    }

    private fun mapCameraDeviceError(error: Int): String = when (error) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "Camera is currently in use by another app"
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras open"
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "Camera disabled by device policy"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "Camera hardware encountered an error"
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "Camera service encountered a fatal error"
        else -> "Unknown camera error ($error)"
    }

    private data class CaptureSnapshot(
        val generation: Long,
        val device: CameraDevice,
        val session: CameraCaptureSession,
        val lens: LensInfo,
        val characteristics: CameraCharacteristics,
        val jpegReader: ImageReader,
        val rawReader: ImageReader?,
        val previewSurface: Surface,
        val handler: Handler,
        val settings: ProSettings
    )

    private class CaptureCollector(
        val expectedJpegCount: Int,
        val expectRaw: Boolean
    ) {
        val jpegChannel = Channel<ByteArray>(Channel.UNLIMITED)
        val rawImageDeferred = CompletableDeferred<Image?>()
        val results: MutableList<TotalCaptureResult> = Collections.synchronizedList(mutableListOf())
        val allCaptureCallbacksDone = CompletableDeferred<Unit>()

        @Volatile
        private var attachedRawImage: Image? = null

        @Volatile
        var primaryResult: TotalCaptureResult? = null

        @Volatile
        var failedCount: Int = 0

        fun tryAttachRawImage(image: Image): Boolean {
            if (rawImageDeferred.isCompleted) return false
            attachedRawImage = image
            return if (rawImageDeferred.complete(image)) {
                true
            } else {
                attachedRawImage = null
                false
            }
        }

        fun cancel() {
            jpegChannel.close()
            if (!rawImageDeferred.isCompleted) {
                rawImageDeferred.complete(null)
            }
            if (!allCaptureCallbacksDone.isCompleted) {
                allCaptureCallbacksDone.complete(Unit)
            }
            closeRemainingRawIfAny()
        }

        fun closeRemainingRawIfAny() {
            if (!rawImageDeferred.isCompleted) {
                rawImageDeferred.complete(null)
            }
            val img = attachedRawImage
            attachedRawImage = null
            try {
                img?.close()
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        const val MAX_JPEG_IMAGES = 12
        const val MAX_RAW_IMAGES = 2
        const val MAX_BURST_FRAMES = 10
        const val JPEG_QUALITY: Byte = 95
        const val PRECAPTURE_AF_TIMEOUT_MS = 550L
        const val BASE_CAPTURE_TIMEOUT_MS = 8_000L

        val IDENTITY_COLOR_TRANSFORM = ColorSpaceTransform(
            intArrayOf(
                1, 1, 0, 1, 0, 1,
                0, 1, 1, 1, 0, 1,
                0, 1, 0, 1, 1, 1
            )
        )
    }
}

/**
 * Pure preview stream & target FPS planner for photo and cinema video modes.
 */
internal object VideoStreamPlanner {
    private const val MAX_PHOTO_PREVIEW_WIDTH = 1920
    private const val MAX_PHOTO_PREVIEW_HEIGHT = 1440
    private const val MAX_VIDEO_PREVIEW_WIDTH = 1920
    private const val MAX_VIDEO_PREVIEW_HEIGHT = 1080

    fun selectPreviewSize(
        previewSizes: List<Size2D>,
        captureMode: CaptureMode,
        aspectRatio: AspectRatioOption
    ): Size2D {
        val isVideo = captureMode == CaptureMode.VIDEO
        val maxW = if (isVideo) MAX_VIDEO_PREVIEW_WIDTH else MAX_PHOTO_PREVIEW_WIDTH
        val maxH = if (isVideo) MAX_VIDEO_PREVIEW_HEIGHT else MAX_PHOTO_PREVIEW_HEIGHT
        val targetRatio = if (isVideo) {
            16f / 9f
        } else {
            when (aspectRatio) {
                AspectRatioOption.RATIO_16_9 -> 16f / 9f
                AspectRatioOption.RATIO_4_3,
                AspectRatioOption.RATIO_1_1,
                AspectRatioOption.FULL -> 4f / 3f
            }
        }

        val candidates = previewSizes
            .filter { it.width <= maxW && it.height <= maxH }
            .ifEmpty { previewSizes }

        val ratioMatched = candidates.filter { abs(it.aspectRatio - targetRatio) <= 0.06f }
        if (ratioMatched.isNotEmpty()) {
            return ratioMatched.maxByOrNull { it.width.toLong() * it.height.toLong() }!!
        }

        return candidates.minWithOrNull(
            compareBy<Size2D> { abs(it.aspectRatio - targetRatio) }
                .thenByDescending { it.width.toLong() * it.height.toLong() }
        ) ?: if (isVideo) Size2D(1920, 1080) else Size2D(1280, 960)
    }

    /**
     * Selects the best `(lower, upper)` FPS range from Camera2 available ranges for [targetFps].
     * Prioritizes exact fixed `[fps, fps]`, then variable capped at `fps`, then covering ranges,
     * then closest range overall.
     */
    fun selectBestFpsRangeBounds(
        ranges: List<Pair<Int, Int>>,
        targetFps: Int
    ): Pair<Int, Int>? {
        val valid = ranges.filter { it.first > 0 && it.second >= it.first }
        if (valid.isEmpty()) return null

        // 1. Exact fixed match [targetFps, targetFps]
        valid.firstOrNull { it.first == targetFps && it.second == targetFps }?.let { return it }

        // 2. Variable range capped exactly at targetFps (e.g. [15, 24] or [24, 30])
        val upperExact = valid.filter { it.second == targetFps }
        if (upperExact.isNotEmpty()) {
            return upperExact.maxByOrNull { it.first }
        }

        // 3. Ranges covering targetFps (lower <= targetFps <= upper)
        val covering = valid.filter { it.first <= targetFps && targetFps <= it.second }
        if (covering.isNotEmpty()) {
            return covering.minWithOrNull(
                compareBy<Pair<Int, Int>> { abs(it.second - targetFps) }
                    .thenBy { it.second - it.first }
                    .thenByDescending { it.first }
            )
        }

        // 4. Closest range overall
        return valid.minWithOrNull(
            compareBy<Pair<Int, Int>> { range ->
                maxOf(0, range.first - targetFps, targetFps - range.second)
            }.thenBy { range ->
                abs(range.second - targetFps)
            }.thenBy { range ->
                range.second - range.first
            }.thenByDescending { range ->
                range.second
            }
        )
    }
}

/**
 * Pure burst count and per-frame exposure planner for flagship computational capture modes.
 */
internal object FlagshipCapturePlanner {
    const val AEB_FRAME_COUNT = 3
    const val LONG_EXP_MIN_FRAMES = 2
    const val LONG_EXP_MAX_FRAMES = 10
    const val NIGHT_MIN_FRAMES = 2
    const val NIGHT_MAX_FRAMES = 6
    val AEB_SHUTTER_MULTIPLIERS = doubleArrayOf(0.33, 1.0, 3.0)

    data class FrameExposureOverride(
        val evOffsetSteps: Int = 0,
        val exposureTimeNsOverride: Long? = null
    )

    fun computeBurstCount(mode: CaptureMode, requestedBurstCount: Int, maxFallbackBurst: Int = 10): Int =
        when (mode) {
            CaptureMode.AEB -> AEB_FRAME_COUNT
            CaptureMode.LONG_EXP -> requestedBurstCount.coerceIn(LONG_EXP_MIN_FRAMES, LONG_EXP_MAX_FRAMES)
            CaptureMode.NIGHT -> requestedBurstCount.coerceIn(NIGHT_MIN_FRAMES, NIGHT_MAX_FRAMES)
            else -> requestedBurstCount.coerceIn(1, maxFallbackBurst)
        }

    fun buildFrameOverrides(
        mode: CaptureMode,
        burstCount: Int,
        settings: ProSettings,
        lens: LensInfo,
        aebEvStep: Int,
        manualShutterActive: Boolean,
        fallbackExposureTimeNs: Long
    ): List<FrameExposureOverride> {
        if (mode == CaptureMode.AEB) {
            if (manualShutterActive) {
                val baseExp = (if (!settings.shutterAuto) settings.exposureTimeNs else fallbackExposureTimeNs)
                    .coerceIn(lens.exposureTimeRangeNs)
                return AEB_SHUTTER_MULTIPLIERS.map { mult ->
                    val targetExp = (baseExp.toDouble() * mult)
                        .roundToLong()
                        .coerceIn(lens.exposureTimeRangeNs)
                    FrameExposureOverride(exposureTimeNsOverride = targetExp)
                }
            }
            val evPerStep = lens.exposureCompensationStep.coerceAtLeast(0.05f)
            val stepDelta = (aebEvStep.coerceAtLeast(1) / evPerStep).roundToInt().coerceAtLeast(1)
            val rawOffsets = listOf(-stepDelta, 0, stepDelta)
            return rawOffsets.map { rawOffset ->
                val clampedTarget = (settings.evCompensation + rawOffset).coerceIn(lens.exposureCompensationRange)
                FrameExposureOverride(evOffsetSteps = clampedTarget - settings.evCompensation)
            }
        }

        if (burstCount <= 1) return listOf(FrameExposureOverride())

        if (mode == CaptureMode.AUTO_PLUS && settings.isoAuto && settings.shutterAuto &&
            lens.exposureCompensationRange.first < lens.exposureCompensationRange.last
        ) {
            val oneEvSteps = (1.0f / lens.exposureCompensationStep.coerceAtLeast(0.1f))
                .roundToInt()
                .coerceAtLeast(1)
            val offsets = when (burstCount) {
                2 -> listOf(0, -oneEvSteps)
                3 -> listOf(-oneEvSteps, 0, oneEvSteps)
                else -> List(burstCount) { idx ->
                    when (idx % 3) {
                        0 -> 0
                        1 -> -oneEvSteps
                        else -> oneEvSteps
                    }
                }
            }
            return offsets.map { FrameExposureOverride(evOffsetSteps = it) }
        }

        // LONG_EXP and NIGHT capture sequential frames at consistent exposure for clean accumulation/stacking.
        return List(burstCount) { FrameExposureOverride() }
    }
}
