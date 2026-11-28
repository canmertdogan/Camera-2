package com.camera20.pro.ui.state

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.camera20.pro.camera.AudioLevelMeter
import com.camera20.pro.camera.Camera2Controller
import com.camera20.pro.camera.CameraDeviceEnumerator
import com.camera20.pro.camera.SensorOrientationManager
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CaptureRequestSpec
import com.camera20.pro.domain.model.CapturedFrameBundle
import com.camera20.pro.domain.model.CapturedPhoto
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.FlashMode
import com.camera20.pro.domain.model.FocusPointUi
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.HistogramViewMode
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.MeteringPointUi
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.graphics.CubeLutParser
import com.camera20.pro.graphics.FullResOffscreenRenderer
import com.camera20.pro.graphics.MediaStoreSaver
import com.camera20.pro.graphics.MultiFrameProcessor
import com.camera20.pro.graphics.ProCameraGLSurfaceView
import com.camera20.pro.graphics.VideoRecorderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.roundToLong

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val deviceEnumerator = CameraDeviceEnumerator(application)
    private val cameraController = Camera2Controller(application)
    private val sensorOrientationManager = SensorOrientationManager(application)
    private val audioLevelMeter = AudioLevelMeter(application)
    private val videoRecorderBridge = VideoRecorderBridge(application)
    private val multiFrameProcessor = MultiFrameProcessor()
    private val fullResRenderer = FullResOffscreenRenderer()
    private val mediaStoreSaver = MediaStoreSaver(application)
    private val presetStorage = ProPresetStorage(application)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var surfaceViewRef: WeakReference<ProCameraGLSurfaceView>? = null
    private var currentSurfaceTexture: SurfaceTexture? = null

    private var surfaceObserverJob: Job? = null
    private var visualSyncJob: Job? = null
    private var lutSyncJob: Job? = null
    private var focusClearJob: Job? = null
    private var captureJob: Job? = null
    private var bannerClearJob: Job? = null
    private var galleryLoadJob: Job? = null
    private var galleryRenderJob: Job? = null
    private var videoTimerJob: Job? = null
    private var intervalJob: Job? = null
    private var focusPullJob: Job? = null

    private var lastFocusNormX: Float = 0.5f
    private var lastFocusNormY: Float = 0.5f

    init {
        val builtInLuts = CubeLutParser.createBuiltInLuts()
        _uiState.update {
            it.copy(
                customBanks = presetStorage.loadBanks(),
                availableLuts = builtInLuts,
                userRecipes = presetStorage.loadRecipes(),
                hasAudioPermission = hasRecordAudioPermission()
            )
        }

        viewModelScope.launch {
            cameraController.telemetry.collect { telemetry ->
                _uiState.update { it.copy(telemetry = telemetry) }
            }
        }
        viewModelScope.launch {
            cameraController.cameraError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _uiState.update { it.copy(errorMessage = err) }
                }
            }
        }
        viewModelScope.launch {
            sensorOrientationManager.levelState.collect { level ->
                _uiState.update { it.copy(levelState = level) }
            }
        }
        viewModelScope.launch {
            audioLevelMeter.normalizedPeak.collect { peak ->
                _uiState.update { it.copy(audioNormalizedPeak = peak) }
            }
        }
        viewModelScope.launch {
            audioLevelMeter.dbLevel.collect { db ->
                _uiState.update { it.copy(audioDbLevel = db) }
            }
        }
    }

    fun onHistogramUpdated(histogram: HistogramData) {
        _uiState.update { it.copy(histogram = histogram) }
    }

    fun onPermissionResult(granted: Boolean) {
        val audioGranted = hasRecordAudioPermission()
        _uiState.update {
            it.copy(
                hasCameraPermission = granted,
                hasAudioPermission = audioGranted
            )
        }
        if (!granted) return

        sensorOrientationManager.start()
        if (audioGranted &&
            _uiState.value.settings.captureMode == CaptureMode.VIDEO &&
            _uiState.value.settings.recordAudioEnabled
        ) {
            audioLevelMeter.start()
        }

        viewModelScope.launch {
            val lenses = withContext(Dispatchers.Default) {
                deviceEnumerator.discoverLenses()
            }
            val currentSelected = _uiState.value.selectedLens
            val resolvedLens = lenses.firstOrNull { it.cameraId == currentSelected?.cameraId }
                ?: CameraModePolicy.pickDefaultLens(lenses)

            _uiState.update { state ->
                val clamped = ProSettingsFormatter.clampProSettings(state.settings, resolvedLens)
                state.copy(
                    lenses = lenses,
                    selectedLens = resolvedLens,
                    settings = clamped
                )
            }

            if (resolvedLens != null) {
                openSelectedLensIfReady()
            } else {
                _uiState.update { it.copy(errorMessage = "No compatible camera sensors found") }
            }

            refreshRecentPhotos()
        }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        val resolved = granted || hasRecordAudioPermission()
        _uiState.update { it.copy(hasAudioPermission = resolved) }
        val state = _uiState.value
        if (resolved && state.settings.captureMode == CaptureMode.VIDEO && state.settings.recordAudioEnabled && !state.showGalleryStudio) {
            audioLevelMeter.start()
        } else if (!resolved && !state.isRecordingVideo) {
            audioLevelMeter.stop()
        }
    }

    fun attachSurface(surfaceView: ProCameraGLSurfaceView) {
        val existing = surfaceViewRef?.get()
        if (existing === surfaceView && surfaceObserverJob?.isActive == true) {
            return
        }

        surfaceViewRef = WeakReference(surfaceView)
        surfaceObserverJob?.cancel()
        visualSyncJob?.cancel()
        lutSyncJob?.cancel()

        surfaceView.setCustomLut(_uiState.value.activeLut)

        surfaceObserverJob = viewModelScope.launch {
            surfaceView.renderer.previewSurfaceTexture.collect { texture ->
                currentSurfaceTexture = texture
                if (texture != null) {
                    openSelectedLensIfReady()
                }
            }
        }

        visualSyncJob = viewModelScope.launch {
            _uiState
                .map { state ->
                    VisualSyncPayload(
                        preset = state.selectedPreset,
                        adjustments = state.adjustments,
                        settings = state.settings,
                        splitPosition = state.splitComparePosition
                    )
                }
                .distinctUntilChanged()
                .collect { payload ->
                    surfaceViewRef?.get()?.updateVisualParams(
                        preset = payload.preset,
                        adjustments = payload.adjustments,
                        settings = payload.settings,
                        splitComparePosition = payload.splitPosition
                    )
                }
        }

        lutSyncJob = viewModelScope.launch {
            _uiState
                .map { it.activeLut }
                .distinctUntilChanged()
                .collect { lut ->
                    surfaceViewRef?.get()?.setCustomLut(lut)
                }
        }
    }

    fun onLifecycleResume() {
        val state = _uiState.value
        val audioGranted = hasRecordAudioPermission()
        if (audioGranted != state.hasAudioPermission) {
            _uiState.update { it.copy(hasAudioPermission = audioGranted) }
        }
        if (state.hasCameraPermission) {
            sensorOrientationManager.start()
            surfaceViewRef?.get()?.onResume()
            if (!state.showGalleryStudio &&
                state.selectedLens != null &&
                currentSurfaceTexture != null &&
                cameraController.activeLens.value == null
            ) {
                openSelectedLensIfReady()
            }
            if (!state.showGalleryStudio &&
                state.settings.captureMode == CaptureMode.VIDEO &&
                state.settings.recordAudioEnabled &&
                audioGranted
            ) {
                audioLevelMeter.start()
            }
            refreshRecentPhotos()
        }
    }

    fun onLifecyclePause() {
        if (_uiState.value.isRecordingVideo) {
            stopVideoRecordingInternal()
        }
        if (_uiState.value.isIntervalRunning) {
            stopIntervalometerInternal()
        }
        focusPullJob?.cancel()
        _uiState.update { it.copy(isFocusPulling = false) }
        audioLevelMeter.stop()
        sensorOrientationManager.stop()
        surfaceViewRef?.get()?.onPause()
        cameraController.closeCamera()
    }

    fun selectLens(lens: LensInfo) {
        val current = _uiState.value
        if (current.isRecordingVideo) {
            showStatusBanner("Stop recording before switching lenses")
            return
        }
        if (current.selectedLens?.cameraId == lens.cameraId && cameraController.activeLens.value != null) {
            return
        }
        val resetSettings = ProSettingsFormatter.clampProSettings(
            current.settings.copy(
                zoomRatio = 1.0f,
                aeAfLocked = false,
                rawSaveEnabled = if (current.settings.captureMode == CaptureMode.RAW) lens.supportsRaw else current.settings.rawSaveEnabled && lens.supportsRaw
            ),
            lens
        )
        _uiState.update {
            it.copy(
                selectedLens = lens,
                settings = resetSettings,
                focusPoint = null,
                meteringPoint = if (resetSettings.splitAeAfEnabled) {
                    MeteringPointUi(0.55f, 0.45f, isLocked = false, timestampMs = System.currentTimeMillis())
                } else {
                    null
                }
            )
        }
        openSelectedLensIfReady()
    }

    fun flipCamera() {
        val state = _uiState.value
        val target = CameraModePolicy.findFlipTargetLens(state.lenses, state.selectedLens) ?: return
        selectLens(target)
    }

    fun selectMode(mode: CaptureMode) {
        val state = _uiState.value
        if (state.isRecordingVideo && mode != CaptureMode.VIDEO) {
            showStatusBanner("Stop video recording first")
            return
        }
        if (state.isIntervalRunning && mode != state.settings.captureMode) {
            stopIntervalometerInternal()
        }

        val transition = CameraModePolicy.applyModeTransition(
            currentSettings = state.settings,
            currentManualTab = state.activeManualControl,
            targetMode = mode,
            selectedLens = state.selectedLens
        )
        _uiState.update {
            it.copy(
                settings = transition.settings,
                activeManualControl = transition.activeManualControl
            )
        }
        cameraController.updateSettings(transition.settings)
        if (mode == CaptureMode.VIDEO && transition.settings.recordAudioEnabled && hasRecordAudioPermission()) {
            audioLevelMeter.start()
        } else if (mode != CaptureMode.VIDEO) {
            audioLevelMeter.stop()
        }
        transition.banner?.let { showStatusBanner(it) }
    }

    fun updateSettings(transform: (ProSettings) -> ProSettings) {
        val prev = _uiState.value.settings
        val lens = _uiState.value.selectedLens
        var nextRaw = transform(prev)

        if (nextRaw.captureMode == CaptureMode.VIDEO && nextRaw.shutter180RuleEnabled &&
            (nextRaw.videoFps != prev.videoFps || !prev.shutter180RuleEnabled)
        ) {
            nextRaw = nextRaw.copy(
                shutterAuto = false,
                exposureTimeNs = ProSettingsFormatter.shutter180RuleNs(nextRaw.videoFps.fps)
            )
        }

        val next = ProSettingsFormatter.clampProSettings(nextRaw, lens)
        if (next == prev) return

        _uiState.update { it.copy(settings = next) }
        if (next.aspectRatio != prev.aspectRatio && currentSurfaceTexture != null && lens != null) {
            openSelectedLensIfReady()
        } else {
            cameraController.updateSettings(next)
        }

        if (next.captureMode == CaptureMode.VIDEO && next.recordAudioEnabled != prev.recordAudioEnabled && !_uiState.value.isRecordingVideo) {
            if (next.recordAudioEnabled && hasRecordAudioPermission()) {
                audioLevelMeter.start()
            } else {
                audioLevelMeter.stop()
            }
        }
    }

    fun selectPreset(preset: FilterPreset) {
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                adjustments = preset.defaultAdjustments,
                activeLut = resolveLutById(preset.defaultAdjustments.customLutId)
            )
        }
    }

    fun updateAdjustments(transform: (ImageAdjustments) -> ImageAdjustments) {
        _uiState.update { state ->
            val updated = transform(state.adjustments)
            val resolvedLut = if (updated.customLutId != state.adjustments.customLutId) {
                resolveLutById(updated.customLutId)
            } else {
                state.activeLut
            }
            state.copy(
                adjustments = updated,
                activeLut = resolvedLut
            )
        }
    }

    fun resetAdjustmentsToPreset() {
        _uiState.update { state ->
            state.copy(
                adjustments = state.selectedPreset.defaultAdjustments,
                activeLut = resolveLutById(state.selectedPreset.defaultAdjustments.customLutId)
            )
        }
        showStatusBanner("Reset to ${uiState.value.selectedPreset.name}")
    }

    fun selectManualControlTab(tab: ManualControlTab?) {
        _uiState.update { state ->
            val resolved = if (state.activeManualControl == tab) null else tab
            state.copy(
                activeManualControl = resolved,
                isFilterDrawerOpen = if (resolved != null) false else state.isFilterDrawerOpen
            )
        }
    }

    fun toggleFilterDrawer(forceState: Boolean? = null) {
        _uiState.update { state ->
            val next = forceState ?: !state.isFilterDrawerOpen
            state.copy(
                isFilterDrawerOpen = next,
                activeManualControl = if (next) null else state.activeManualControl,
                isTuneSheetOpen = if (!next) false else state.isTuneSheetOpen,
                isColoristDrawerOpen = if (!next) false else state.isColoristDrawerOpen
            )
        }
    }

    fun toggleTuneSheet(forceState: Boolean? = null) {
        _uiState.update { state ->
            val next = forceState ?: !state.isTuneSheetOpen
            state.copy(
                isTuneSheetOpen = next,
                isColoristDrawerOpen = if (next) false else state.isColoristDrawerOpen,
                isFilterDrawerOpen = if (next) true else state.isFilterDrawerOpen
            )
        }
    }

    fun toggleColoristDrawer(forceState: Boolean? = null) {
        _uiState.update { state ->
            val next = forceState ?: !state.isColoristDrawerOpen
            state.copy(
                isColoristDrawerOpen = next,
                isTuneSheetOpen = if (next) false else state.isTuneSheetOpen,
                isFilterDrawerOpen = if (next) true else state.isFilterDrawerOpen
            )
        }
    }

    fun toggleProOptions(forceState: Boolean? = null) {
        _uiState.update { state ->
            state.copy(isProOptionsOpen = forceState ?: !state.isProOptionsOpen)
        }
    }

    fun toggleHardwareInfoSheet(forceState: Boolean? = null) {
        _uiState.update { state ->
            state.copy(isHardwareInfoOpen = forceState ?: !state.isHardwareInfoOpen)
        }
    }

    fun cycleHistogramMode() {
        val current = _uiState.value.settings.histogramViewMode
        val next = HistogramViewMode.entries[(current.ordinal + 1) % HistogramViewMode.entries.size]
        updateSettings { it.copy(histogramViewMode = next) }
        showStatusBanner("Histogram · ${next.label}")
    }

    fun toggleSplitAeAf() {
        val state = _uiState.value
        val nextEnabled = !state.settings.splitAeAfEnabled
        if (!nextEnabled) {
            cameraController.clearCustomMeteringRegions()
            val nextSettings = state.settings.copy(splitAeAfEnabled = false)
            _uiState.update {
                it.copy(
                    settings = nextSettings,
                    meteringPoint = null
                )
            }
            cameraController.updateSettings(nextSettings)
            showStatusBanner("Split AE/AF Off")
        } else {
            val point = state.meteringPoint ?: MeteringPointUi(
                normalizedX = 0.55f,
                normalizedY = 0.45f,
                isLocked = false,
                timestampMs = System.currentTimeMillis()
            )
            val nextSettings = state.settings.copy(splitAeAfEnabled = true)
            _uiState.update {
                it.copy(
                    settings = nextSettings,
                    meteringPoint = point
                )
            }
            cameraController.updateSettings(nextSettings)
            cameraController.triggerSplitMetering(point.normalizedX, point.normalizedY, point.isLocked)
            showStatusBanner("Split AE/AF · Drag AE Sun")
        }
    }

    fun onMoveSplitMetering(normX: Float, normY: Float, lockAe: Boolean = false) {
        val x = normX.coerceIn(0.05f, 0.95f)
        val y = normY.coerceIn(0.05f, 0.95f)
        val point = MeteringPointUi(
            normalizedX = x,
            normalizedY = y,
            isLocked = lockAe,
            timestampMs = System.currentTimeMillis()
        )
        _uiState.update { state ->
            val nextSettings = if (!state.settings.splitAeAfEnabled) {
                state.settings.copy(splitAeAfEnabled = true)
            } else {
                state.settings
            }
            state.copy(
                settings = nextSettings,
                meteringPoint = point
            )
        }
        cameraController.triggerSplitMetering(x, y, lockAe)
    }

    fun saveCustomBank(slotIndex: Int) {
        val state = _uiState.value
        val updatedBanks = presetStorage.saveBank(
            slotIndex = slotIndex,
            settings = state.settings,
            presetId = state.selectedPreset.id,
            adjustments = state.adjustments
        )
        _uiState.update {
            it.copy(
                customBanks = updatedBanks,
                activeBankSlot = slotIndex
            )
        }
        showStatusBanner("Saved Memory Bank C$slotIndex")
    }

    fun recallCustomBank(slotIndex: Int) {
        val state = _uiState.value
        val bank = state.customBanks.firstOrNull { it.slotIndex == slotIndex }
            ?: presetStorage.loadBanks().firstOrNull { it.slotIndex == slotIndex }
            ?: return

        if (!bank.isSaved) {
            showStatusBanner("Bank C$slotIndex empty · Tap save icon to store")
            return
        }

        val lens = state.selectedLens
        val prevAspect = state.settings.aspectRatio
        val clampedSettings = ProSettingsFormatter.clampProSettings(
            bank.settings.copy(
                rawSaveEnabled = if (bank.settings.captureMode == CaptureMode.RAW) {
                    lens?.supportsRaw == true
                } else {
                    bank.settings.rawSaveEnabled && (lens?.supportsRaw == true)
                }
            ),
            lens
        )
        val preset = FilterCatalog.byId(bank.presetId)
        val nextManualTab = when (clampedSettings.captureMode) {
            CaptureMode.PRO -> state.activeManualControl ?: ManualControlTab.ISO
            CaptureMode.PORTRAIT -> ManualControlTab.BOKEH
            else -> if (state.activeManualControl == ManualControlTab.BOKEH) null else state.activeManualControl
        }
        val nextMetering = if (clampedSettings.splitAeAfEnabled) {
            state.meteringPoint ?: MeteringPointUi(0.55f, 0.45f, false, System.currentTimeMillis())
        } else {
            null
        }

        _uiState.update {
            it.copy(
                settings = clampedSettings,
                selectedPreset = preset,
                adjustments = bank.adjustments,
                activeLut = resolveLutById(bank.adjustments.customLutId),
                activeManualControl = nextManualTab,
                activeBankSlot = slotIndex,
                meteringPoint = nextMetering
            )
        }

        if (clampedSettings.aspectRatio != prevAspect && currentSurfaceTexture != null && lens != null) {
            openSelectedLensIfReady()
        } else {
            cameraController.updateSettings(clampedSettings)
            if (!clampedSettings.splitAeAfEnabled) {
                cameraController.clearCustomMeteringRegions()
            } else if (nextMetering != null) {
                cameraController.triggerSplitMetering(
                    nextMetering.normalizedX,
                    nextMetering.normalizedY,
                    nextMetering.isLocked
                )
            }
        }
        if (clampedSettings.captureMode == CaptureMode.VIDEO && clampedSettings.recordAudioEnabled && hasRecordAudioPermission()) {
            audioLevelMeter.start()
        } else if (clampedSettings.captureMode != CaptureMode.VIDEO && !state.isRecordingVideo) {
            audioLevelMeter.stop()
        }
        showStatusBanner("Recalled C$slotIndex · ${preset.name}")
    }

    fun clearCustomBank(slotIndex: Int) {
        val updatedBanks = presetStorage.clearBank(slotIndex)
        _uiState.update { state ->
            state.copy(
                customBanks = updatedBanks,
                activeBankSlot = if (state.activeBankSlot == slotIndex) null else state.activeBankSlot
            )
        }
        showStatusBanner("Cleared Memory Bank C$slotIndex")
    }

    fun selectCustomLut(lut: CubeLutData?) {
        _uiState.update { state ->
            state.copy(
                activeLut = lut,
                adjustments = state.adjustments.copy(customLutId = lut?.id)
            )
        }
        showStatusBanner(lut?.let { "3D LUT · ${it.name}" } ?: "3D LUT Off")
    }

    fun importCubeLut(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val displayName = withContext(Dispatchers.IO) {
                resolveDisplayNameFromUri(app, uri)
                    ?.substringBeforeLast('.')
                    ?.trim()
                    ?.ifBlank { null }
                    ?: "Custom LUT"
            }
            val lutId = "lut_custom_${System.currentTimeMillis()}"
            val result = withContext(Dispatchers.IO) {
                val stream = app.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure<CubeLutData>(
                        IllegalStateException("Unable to open .cube file")
                    )
                stream.use { input ->
                    CubeLutParser.parseCubeStream(input, id = lutId, name = displayName)
                }
            }

            result
                .onSuccess { parsed ->
                    val currentState = _uiState.value
                    _uiState.update { state ->
                        val updatedLuts = state.availableLuts + parsed
                        if (state.showGalleryStudio) {
                            state.copy(availableLuts = updatedLuts)
                        } else {
                            state.copy(
                                availableLuts = updatedLuts,
                                activeLut = parsed,
                                adjustments = state.adjustments.copy(customLutId = parsed.id)
                            )
                        }
                    }
                    if (currentState.showGalleryStudio) {
                        updateGalleryGrade(
                            currentState.galleryPreset,
                            currentState.galleryAdjustments.copy(customLutId = parsed.id)
                        )
                    }
                    showStatusBanner("Imported LUT · ${parsed.name}")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to parse .cube LUT")
                    }
                }
        }
    }

    fun saveCurrentAsRecipe(name: String, fromGallery: Boolean = _uiState.value.showGalleryStudio) {
        val state = _uiState.value
        val presetId = if (fromGallery) state.galleryPreset.id else state.selectedPreset.id
        val adjustments = if (fromGallery) state.galleryAdjustments else state.adjustments
        val resolvedName = name.trim().ifBlank { "Recipe ${state.userRecipes.size + 1}" }
        val recipe = UserFilmRecipe(
            id = "recipe_${System.currentTimeMillis()}",
            name = resolvedName,
            basePresetId = presetId,
            adjustments = adjustments,
            createdAtMs = System.currentTimeMillis()
        )
        val updated = presetStorage.saveRecipe(recipe)
        _uiState.update { it.copy(userRecipes = updated) }
        showStatusBanner("Saved Recipe · ${recipe.name}")
    }

    fun applyRecipe(recipe: UserFilmRecipe) {
        val state = _uiState.value
        val preset = FilterCatalog.byId(recipe.basePresetId)
        if (state.showGalleryStudio) {
            updateGalleryGrade(preset, recipe.adjustments)
        } else {
            _uiState.update {
                it.copy(
                    selectedPreset = preset,
                    adjustments = recipe.adjustments,
                    activeLut = resolveLutById(recipe.adjustments.customLutId)
                )
            }
        }
        showStatusBanner("Applied · ${recipe.name}")
    }

    fun deleteRecipe(id: String) {
        val updated = presetStorage.deleteRecipe(id)
        _uiState.update { it.copy(userRecipes = updated) }
        showStatusBanner("Recipe removed")
    }

    fun toggleVideoRecording() {
        val state = _uiState.value
        if (state.isRecordingVideo) {
            stopVideoRecordingInternal()
        } else {
            startVideoRecordingInternal()
        }
    }

    private fun startVideoRecordingInternal() {
        val state = _uiState.value
        if (!state.hasCameraPermission || state.selectedLens == null) return
        val surfaceView = surfaceViewRef?.get() ?: return

        val res = state.settings.videoResolution
        val fps = state.settings.videoFps.fps
        // Preview surface is portrait-locked; encode portrait dimensions with CW orientation hint.
        val videoW = res.height
        val videoH = res.width
        val orientationHint = (360 - state.levelState.deviceRotationDegrees) % 360
        val recordAudio = state.settings.recordAudioEnabled && hasRecordAudioPermission()

        val startResult = videoRecorderBridge.startRecording(
            width = videoW,
            height = videoH,
            fps = fps,
            recordAudio = recordAudio,
            orientationDegrees = orientationHint
        )

        startResult
            .onSuccess { surface ->
                surfaceView.attachVideoRecordingSurface(surface, videoW, videoH)
                if (recordAudio) {
                    audioLevelMeter.start()
                } else {
                    audioLevelMeter.stop()
                }
                val startWallMs = System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        isRecordingVideo = true,
                        recordingDurationMs = 0L
                    )
                }
                videoTimerJob?.cancel()
                videoTimerJob = viewModelScope.launch {
                    while (isActive) {
                        delay(200L)
                        _uiState.update {
                            it.copy(recordingDurationMs = System.currentTimeMillis() - startWallMs)
                        }
                    }
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Failed to start video recording")
                }
            }
    }

    private fun stopVideoRecordingInternal() {
        val state = _uiState.value
        if (!state.isRecordingVideo) return

        videoTimerJob?.cancel()
        videoTimerJob = null
        surfaceViewRef?.get()?.attachVideoRecordingSurface(null, 0, 0)

        val elapsedMs = state.recordingDurationMs
        val presetId = state.selectedPreset.id
        val fps = state.settings.videoFps.fps
        val resLabel = state.settings.videoResolution.label

        _uiState.update {
            it.copy(
                isRecordingVideo = false,
                recordingDurationMs = 0L
            )
        }

        viewModelScope.launch {
            val stopResult = withContext(Dispatchers.IO) {
                videoRecorderBridge.stopRecording().fold(
                    onSuccess = { file ->
                        mediaStoreSaver.saveRecordedVideo(
                            videoFile = file,
                            presetId = presetId,
                            fps = fps,
                            resolutionLabel = resLabel,
                            durationMs = elapsedMs
                        )
                    },
                    onFailure = { Result.failure(it) }
                )
            }

            stopResult
                .onSuccess { savedVideo ->
                    _uiState.update { current ->
                        val updatedList = (listOf(savedVideo) + current.recentPhotos)
                            .distinctBy { it.uriString }
                            .take(60)
                        current.copy(
                            recentPhotos = updatedList,
                            latestPhoto = savedVideo
                        )
                    }
                    showStatusBanner("Saved Video · ${savedVideo.exifSummary}")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to finalize video recording")
                    }
                }

            val latestState = _uiState.value
            if (latestState.settings.captureMode != CaptureMode.VIDEO ||
                !latestState.settings.recordAudioEnabled ||
                !hasRecordAudioPermission()
            ) {
                audioLevelMeter.stop()
            }
        }
    }

    fun setFocusPullPointA() {
        val currentDist = _uiState.value.settings.focusDistanceNormalized.coerceIn(0f, 1f)
        _uiState.update { it.copy(focusPullPointA = currentDist) }
        showStatusBanner("Focus Point A (${(currentDist * 100).toInt()}%)")
    }

    fun setFocusPullPointB() {
        val currentDist = _uiState.value.settings.focusDistanceNormalized.coerceIn(0f, 1f)
        _uiState.update { it.copy(focusPullPointB = currentDist) }
        showStatusBanner("Focus Point B (${(currentDist * 100).toInt()}%)")
    }

    fun runFocusPull(durationMs: Long = 2000L) {
        val state = _uiState.value
        if (state.isFocusPulling) {
            focusPullJob?.cancel()
            _uiState.update { it.copy(isFocusPulling = false) }
            showStatusBanner("Focus Pull cancelled")
            return
        }
        val pointA = state.focusPullPointA
        val pointB = state.focusPullPointB
        if (pointA == null || pointB == null) {
            showStatusBanner("Set Focus Points A & B first")
            return
        }
        if (state.selectedLens?.supportsManualFocus != true) {
            showStatusBanner("Manual focus unsupported on this lens")
            return
        }

        focusPullJob?.cancel()
        focusPullJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFocusPulling = true,
                    settings = it.settings.copy(focusAuto = false)
                )
            }
            try {
                val safeDuration = durationMs.coerceIn(300L, 10_000L)
                val startNs = System.nanoTime()
                while (isActive) {
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                    val linearT = (elapsedMs / safeDuration).toFloat().coerceIn(0f, 1f)
                    val easedT = linearT * linearT * (3f - 2f * linearT)
                    val targetNorm = (pointA + (pointB - pointA) * easedT).coerceIn(0f, 1f)
                    cameraController.setManualFocusNormalized(targetNorm)
                    _uiState.update {
                        it.copy(
                            settings = it.settings.copy(
                                focusAuto = false,
                                focusDistanceNormalized = targetNorm
                            )
                        )
                    }
                    if (linearT >= 1f) break
                    delay(20L)
                }
                showStatusBanner("Focus Pull A → B complete")
            } finally {
                _uiState.update { it.copy(isFocusPulling = false) }
            }
        }
    }

    fun startOrStopIntervalometer() {
        val snapshot = _uiState.value
        if (snapshot.isIntervalRunning) {
            stopIntervalometerInternal()
            showStatusBanner("Intervalometer stopped")
            return
        }
        if (!snapshot.hasCameraPermission || snapshot.selectedLens == null) return
        if (snapshot.settings.captureMode == CaptureMode.VIDEO) {
            showStatusBanner("Switch to photo mode for Intervalometer")
            return
        }

        val intervalSec = if (snapshot.settings.intervalSeconds > 0) {
            snapshot.settings.intervalSeconds
        } else {
            updateSettings { it.copy(intervalSeconds = 5) }
            5
        }
        val maxShots = snapshot.settings.intervalMaxShots

        intervalJob?.cancel()
        intervalJob = viewModelScope.launch {
            var shotsTaken = 0
            _uiState.update {
                it.copy(
                    isIntervalRunning = true,
                    intervalShotsTaken = 0,
                    intervalNextCountdownSec = 0
                )
            }
            try {
                while (isActive && (maxShots <= 0 || shotsTaken < maxShots)) {
                    val ok = captureOnceInternal(bypassTimer = true)
                    if (!ok && !_uiState.value.hasCameraPermission) break
                    shotsTaken++
                    _uiState.update { it.copy(intervalShotsTaken = shotsTaken) }

                    if (maxShots > 0 && shotsTaken >= maxShots) break

                    for (sec in intervalSec downTo 1) {
                        if (!isActive) break
                        _uiState.update { it.copy(intervalNextCountdownSec = sec) }
                        delay(1_000L)
                    }
                    _uiState.update { it.copy(intervalNextCountdownSec = 0) }
                }
                showStatusBanner("Intervalometer complete · $shotsTaken shots")
            } finally {
                _uiState.update {
                    it.copy(
                        isIntervalRunning = false,
                        intervalNextCountdownSec = 0
                    )
                }
            }
        }
    }

    private fun stopIntervalometerInternal() {
        intervalJob?.cancel()
        intervalJob = null
        _uiState.update {
            it.copy(
                isIntervalRunning = false,
                intervalNextCountdownSec = 0
            )
        }
    }

    fun onVolumeKeyShutter() {
        val state = _uiState.value
        if (state.hasCameraPermission && !state.showGalleryStudio && state.settings.volumeShutterEnabled) {
            capture()
        }
    }

    fun onTapViewfinder(normX: Float, normY: Float) {
        val x = normX.coerceIn(0.05f, 0.95f)
        val y = normY.coerceIn(0.05f, 0.95f)
        lastFocusNormX = x
        lastFocusNormY = y

        val locked = _uiState.value.settings.aeAfLocked
        _uiState.update {
            it.copy(
                focusPoint = FocusPointUi(
                    normalizedX = x,
                    normalizedY = y,
                    isLocked = locked,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
        cameraController.triggerFocusAndMetering(x, y, locked)
        scheduleFocusReticleTimeout(locked)
    }

    fun toggleAeAfLock() {
        val state = _uiState.value
        val newLock = !state.settings.aeAfLocked
        val nextSettings = state.settings.copy(aeAfLocked = newLock)
        _uiState.update { current ->
            current.copy(
                settings = nextSettings,
                focusPoint = current.focusPoint?.copy(
                    isLocked = newLock,
                    timestampMs = System.currentTimeMillis()
                ) ?: FocusPointUi(
                    normalizedX = lastFocusNormX,
                    normalizedY = lastFocusNormY,
                    isLocked = newLock,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
        cameraController.triggerFocusAndMetering(lastFocusNormX, lastFocusNormY, newLock)
        scheduleFocusReticleTimeout(newLock)
        showStatusBanner(if (newLock) "AE/AF Locked" else "AE/AF Unlocked")
    }

    fun setZoom(zoomRatio: Float) {
        updateSettings { it.copy(zoomRatio = zoomRatio) }
    }

    fun toggleSplitCompare() {
        _uiState.update { state ->
            val nextActive = !state.isSplitCompareActive
            val nextPos = if (nextActive) {
                if (state.splitComparePosition >= 0.98f) 0.5f else state.splitComparePosition
            } else {
                1.0f
            }
            state.copy(
                isSplitCompareActive = nextActive,
                splitComparePosition = nextPos
            )
        }
    }

    fun setSplitComparePosition(pos: Float) {
        val clamped = pos.coerceIn(0.04f, 0.96f)
        _uiState.update {
            it.copy(
                isSplitCompareActive = true,
                splitComparePosition = clamped
            )
        }
    }

    fun capture() {
        val snapshot = _uiState.value
        if (!snapshot.hasCameraPermission || snapshot.selectedLens == null) return

        if (snapshot.settings.captureMode == CaptureMode.VIDEO) {
            toggleVideoRecording()
            return
        }

        if (snapshot.isIntervalRunning) {
            startOrStopIntervalometer()
            return
        }

        // Tapping shutter during countdown cancels the active timer.
        if (snapshot.countdownRemaining > 0 && !snapshot.isCapturing) {
            captureJob?.cancel()
            _uiState.update { it.copy(countdownRemaining = 0) }
            showStatusBanner("Timer cancelled")
            return
        }

        if (snapshot.isCapturing) return

        captureJob = viewModelScope.launch {
            captureOnceInternal(bypassTimer = false)
        }
    }

    private suspend fun captureOnceInternal(bypassTimer: Boolean): Boolean {
        val snapshot = _uiState.value
        if (!snapshot.hasCameraPermission || snapshot.selectedLens == null) return false
        if (snapshot.isCapturing) return false

        return try {
            val timer = if (bypassTimer) 0 else snapshot.settings.timerSeconds
            if (timer > 0) {
                for (sec in timer downTo 1) {
                    _uiState.update { it.copy(countdownRemaining = sec) }
                    delay(1_000L)
                }
                _uiState.update { it.copy(countdownRemaining = 0) }
            }

            val currentState = _uiState.value
            val burstCount = CameraModePolicy.computeBurstCount(currentState.settings)
            val useScreenFlash = currentState.selectedLens?.isFrontFacing == true &&
                currentState.settings.screenFlashSelfieEnabled &&
                currentState.settings.flashMode != FlashMode.OFF

            val spec = CaptureRequestSpec(
                mode = currentState.settings.captureMode,
                settings = currentState.settings,
                preset = currentState.selectedPreset,
                adjustments = currentState.adjustments,
                rotationDegrees = currentState.levelState.deviceRotationDegrees,
                burstCount = burstCount,
                longExposureStyle = currentState.settings.longExposureStyle,
                aebEvStep = currentState.settings.aebEvStep
            )

            _uiState.update {
                it.copy(
                    isCapturing = true,
                    captureFlashPulse = !useScreenFlash,
                    isScreenFlashOverlayVisible = useScreenFlash
                )
            }
            if (useScreenFlash) {
                delay(120L)
            } else {
                viewModelScope.launch {
                    delay(170L)
                    _uiState.update { it.copy(captureFlashPulse = false) }
                }
            }

            val captureResult = cameraController.capturePhoto(spec)
            if (useScreenFlash) {
                _uiState.update { it.copy(isScreenFlashOverlayVisible = false) }
            }

            val bundle = captureResult.getOrElse { throwable ->
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isScreenFlashOverlayVisible = false,
                        errorMessage = throwable.message ?: "Capture failed"
                    )
                }
                return false
            }

            val activeLut = currentState.activeLut ?: resolveLutById(spec.adjustments.customLutId)
            val renderAdjustments = if (spec.settings.logProfileEnabled) {
                spec.adjustments.copy(logProfile = max(spec.adjustments.logProfile, 1f))
            } else {
                spec.adjustments
            }
            val useSuperResZoom = spec.settings.superResZoomEnabled && spec.settings.zoomRatio >= 1.8f

            val savedPhotoResult = withContext(Dispatchers.Default) {
                var fused: Bitmap? = null
                var graded: Bitmap? = null
                try {
                    fused = multiFrameProcessor.fuseBurstFrames(
                        frames = bundle.frames,
                        mode = spec.mode,
                        longExposureStyle = spec.longExposureStyle,
                        superResZoom = useSuperResZoom
                    )
                    val portraitBokeh = if (spec.mode == CaptureMode.PORTRAIT) {
                        spec.settings.portraitBokehStrength
                    } else {
                        0f
                    }
                    graded = fullResRenderer.renderFullResolution(
                        source = fused,
                        preset = spec.preset,
                        adjustments = renderAdjustments,
                        portraitBokehStrength = portraitBokeh,
                        customLut = activeLut
                    )
                    mediaStoreSaver.saveProcessedPhoto(
                        bitmap = graded,
                        dngBytes = bundle.dngBytes,
                        bundle = bundle,
                        spec = spec
                    )
                } finally {
                    for (frame in bundle.frames) {
                        if (frame !== fused && frame !== graded && !frame.isRecycled) {
                            frame.recycle()
                        }
                    }
                    if (fused != null && fused !== graded && !fused.isRecycled) {
                        fused.recycle()
                    }
                    if (graded != null && !graded.isRecycled) {
                        graded.recycle()
                    }
                }
            }

            savedPhotoResult
                .onSuccess { savedPhoto ->
                    _uiState.update { state ->
                        val updatedList = (listOf(savedPhoto) + state.recentPhotos)
                            .distinctBy { it.uriString }
                            .take(60)
                        state.copy(
                            isCapturing = false,
                            recentPhotos = updatedList,
                            latestPhoto = savedPhoto
                        )
                    }
                    val rawTag = if (bundle.dngBytes != null) " · +RAW DNG" else ""
                    val srTag = if (useSuperResZoom && burstCount > 1) " · SR-MFSR" else ""
                    showStatusBanner("Saved ${savedPhoto.presetId.replace('_', ' ').uppercase()}$srTag$rawTag")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCapturing = false,
                            errorMessage = err.message ?: "Failed to save photo"
                        )
                    }
                }
            savedPhotoResult.isSuccess
        } catch (e: CancellationException) {
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    countdownRemaining = 0,
                    captureFlashPulse = false,
                    isScreenFlashOverlayVisible = false
                )
            }
            throw e
        } finally {
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    countdownRemaining = 0,
                    isScreenFlashOverlayVisible = false
                )
            }
        }
    }

    fun openGallery(photo: CapturedPhoto? = null) {
        val currentState = _uiState.value
        if (currentState.isRecordingVideo) {
            stopVideoRecordingInternal()
        }
        if (currentState.isIntervalRunning) {
            stopIntervalometerInternal()
        }
        audioLevelMeter.stop()

        val target = photo ?: currentState.latestPhoto ?: currentState.recentPhotos.firstOrNull()
        _uiState.update {
            it.copy(
                showGalleryStudio = true,
                selectedGalleryPhoto = target,
                gallerySplitPos = 1.0f,
                galleryUndoStack = emptyList(),
                galleryRedoStack = emptyList(),
                showDeleteConfirmDialog = false
            )
        }
        // Pause live camera stream while inside Darkroom Gallery Studio
        cameraController.closeCamera()

        viewModelScope.launch {
            val refreshed = mediaStoreSaver.loadRecentPhotos()
            _uiState.update { state ->
                val active = state.selectedGalleryPhoto
                    ?.let { sel -> refreshed.firstOrNull { it.uriString == sel.uriString } ?: sel }
                    ?: refreshed.firstOrNull()
                state.copy(
                    recentPhotos = refreshed,
                    latestPhoto = refreshed.firstOrNull() ?: state.latestPhoto,
                    selectedGalleryPhoto = active
                )
            }
            val resolved = _uiState.value.selectedGalleryPhoto
            if (resolved != null) {
                loadGalleryPhotoIntoStudio(resolved)
            }
        }
    }

    fun closeGallery() {
        galleryLoadJob?.cancel()
        galleryRenderJob?.cancel()
        _uiState.update {
            it.copy(
                showGalleryStudio = false,
                gallerySourceBitmap = null,
                galleryPreviewBitmap = null,
                gallerySplitPos = 1.0f,
                galleryUndoStack = emptyList(),
                galleryRedoStack = emptyList(),
                showDeleteConfirmDialog = false
            )
        }
        if (_uiState.value.hasCameraPermission && currentSurfaceTexture != null) {
            openSelectedLensIfReady()
        }
        val latest = _uiState.value
        if (latest.settings.captureMode == CaptureMode.VIDEO &&
            latest.settings.recordAudioEnabled &&
            hasRecordAudioPermission()
        ) {
            audioLevelMeter.start()
        }
    }

    fun selectGalleryPhoto(photo: CapturedPhoto) {
        _uiState.update {
            it.copy(
                selectedGalleryPhoto = photo,
                gallerySplitPos = 1.0f,
                galleryUndoStack = emptyList(),
                galleryRedoStack = emptyList(),
                showDeleteConfirmDialog = false
            )
        }
        loadGalleryPhotoIntoStudio(photo)
    }

    fun updateGalleryGrade(preset: FilterPreset, adjustments: ImageAdjustments) {
        val current = _uiState.value
        val changed = preset != current.galleryPreset || adjustments != current.galleryAdjustments
        _uiState.update { state ->
            val nextUndo = if (changed) {
                (state.galleryUndoStack + (state.galleryPreset to state.galleryAdjustments))
                    .takeLast(MAX_GALLERY_HISTORY)
            } else {
                state.galleryUndoStack
            }
            state.copy(
                galleryPreset = preset,
                galleryAdjustments = adjustments,
                galleryUndoStack = nextUndo,
                galleryRedoStack = if (changed) emptyList() else state.galleryRedoStack
            )
        }
        renderGalleryPreviewAsync(preset, adjustments)
    }

    fun undoGalleryEdit() {
        val state = _uiState.value
        val prev = state.galleryUndoStack.lastOrNull() ?: return
        _uiState.update {
            it.copy(
                galleryPreset = prev.first,
                galleryAdjustments = prev.second,
                galleryUndoStack = it.galleryUndoStack.dropLast(1),
                galleryRedoStack = (it.galleryRedoStack + (it.galleryPreset to it.galleryAdjustments))
                    .takeLast(MAX_GALLERY_HISTORY)
            )
        }
        renderGalleryPreviewAsync(prev.first, prev.second)
    }

    fun redoGalleryEdit() {
        val state = _uiState.value
        val next = state.galleryRedoStack.lastOrNull() ?: return
        _uiState.update {
            it.copy(
                galleryPreset = next.first,
                galleryAdjustments = next.second,
                galleryRedoStack = it.galleryRedoStack.dropLast(1),
                galleryUndoStack = (it.galleryUndoStack + (it.galleryPreset to it.galleryAdjustments))
                    .takeLast(MAX_GALLERY_HISTORY)
            )
        }
        renderGalleryPreviewAsync(next.first, next.second)
    }

    fun requestDeleteGalleryPhoto() {
        if (_uiState.value.selectedGalleryPhoto != null) {
            _uiState.update { it.copy(showDeleteConfirmDialog = true) }
        }
    }

    fun dismissDeleteGalleryPhoto() {
        _uiState.update { it.copy(showDeleteConfirmDialog = false) }
    }

    fun confirmDeleteGalleryPhoto() {
        val target = _uiState.value.selectedGalleryPhoto ?: return
        _uiState.update { it.copy(showDeleteConfirmDialog = false) }

        viewModelScope.launch {
            mediaStoreSaver.deletePhoto(target.uriString)
                .onSuccess {
                    val remaining = _uiState.value.recentPhotos.filterNot { it.uriString == target.uriString }
                    val nextSelected = remaining.firstOrNull()
                    _uiState.update {
                        it.copy(
                            recentPhotos = remaining,
                            latestPhoto = remaining.firstOrNull(),
                            selectedGalleryPhoto = nextSelected,
                            gallerySourceBitmap = if (nextSelected == null) null else it.gallerySourceBitmap,
                            galleryPreviewBitmap = if (nextSelected == null) null else it.galleryPreviewBitmap,
                            galleryUndoStack = emptyList(),
                            galleryRedoStack = emptyList()
                        )
                    }
                    if (nextSelected != null) {
                        loadGalleryPhotoIntoStudio(nextSelected)
                    }
                    showStatusBanner("Deleted ${target.displayName}")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to delete ${target.displayName}")
                    }
                }
        }
    }

    fun setGallerySplitPos(pos: Float) {
        _uiState.update { it.copy(gallerySplitPos = pos.coerceIn(0.04f, 1.0f)) }
    }

    fun saveGalleryEditCopy() {
        val state = _uiState.value
        val targetPhoto = state.selectedGalleryPhoto ?: return
        if (targetPhoto.isVideo) {
            showStatusBanner("Video re-grading export is not supported; use photos for Save Copy")
            return
        }
        if (state.isSavingGalleryEdit) return

        val preset = state.galleryPreset
        val adjustments = state.galleryAdjustments
        val activeGalleryLut = resolveLutById(adjustments.customLutId)

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingGalleryEdit = true) }
            try {
                val result = withContext(Dispatchers.Default) {
                    val fullSource = mediaStoreSaver.loadBitmapFromUri(
                        uriString = targetPhoto.uriString,
                        maxEdgePx = 4096
                    ) ?: return@withContext Result.failure(IllegalStateException("Unable to decode original photo"))

                    val rendered = try {
                        fullResRenderer.renderFullResolution(
                            source = fullSource,
                            preset = preset,
                            adjustments = adjustments,
                            portraitBokehStrength = 0f,
                            customLut = activeGalleryLut
                        )
                    } finally {
                        if (!fullSource.isRecycled) fullSource.recycle()
                    }

                    try {
                        val bundle = parseExifSummaryToBundle(targetPhoto.exifSummary, state.settings)
                        val spec = CaptureRequestSpec(
                            mode = CaptureMode.PRO,
                            settings = state.settings,
                            preset = preset,
                            adjustments = adjustments,
                            rotationDegrees = 0,
                            burstCount = 1
                        )
                        mediaStoreSaver.saveProcessedPhoto(
                            bitmap = rendered,
                            dngBytes = null,
                            bundle = bundle,
                            spec = spec
                        )
                    } finally {
                        if (!rendered.isRecycled) rendered.recycle()
                    }
                }

                result
                    .onSuccess { savedCopy ->
                        val refreshed = mediaStoreSaver.loadRecentPhotos()
                        _uiState.update { current ->
                            val updatedList = if (refreshed.isNotEmpty()) {
                                refreshed
                            } else {
                                (listOf(savedCopy) + current.recentPhotos).distinctBy { it.uriString }
                            }
                            current.copy(
                                isSavingGalleryEdit = false,
                                recentPhotos = updatedList,
                                latestPhoto = updatedList.firstOrNull() ?: savedCopy,
                                selectedGalleryPhoto = savedCopy
                            )
                        }
                        showStatusBanner("Enhanced copy saved to DCIM/Camera 2.0")
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isSavingGalleryEdit = false,
                                errorMessage = err.message ?: "Failed to save enhanced copy"
                            )
                        }
                    }
            } finally {
                _uiState.update { it.copy(isSavingGalleryEdit = false) }
            }
        }
    }

    fun dismissStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        audioLevelMeter.stop()
        videoRecorderBridge.release()
        sensorOrientationManager.stop()
        cameraController.closeCamera()
        surfaceObserverJob?.cancel()
        visualSyncJob?.cancel()
        lutSyncJob?.cancel()
        captureJob?.cancel()
        videoTimerJob?.cancel()
        intervalJob?.cancel()
        focusPullJob?.cancel()
        galleryLoadJob?.cancel()
        galleryRenderJob?.cancel()
    }

    private fun openSelectedLensIfReady() {
        val state = _uiState.value
        val lens = state.selectedLens ?: return
        val texture = currentSurfaceTexture ?: return
        if (!state.hasCameraPermission || state.showGalleryStudio) return

        cameraController.openCamera(
            lens = lens,
            previewSurfaceTexture = texture,
            initialSettings = state.settings,
            onPreviewSizeSelected = { size ->
                surfaceViewRef?.get()?.setPreviewSize(
                    width = size.width,
                    height = size.height,
                    sensorOrientation = lens.sensorOrientation,
                    isFrontFacing = lens.isFrontFacing
                )
            }
        )
    }

    private fun refreshRecentPhotos() {
        viewModelScope.launch {
            val photos = mediaStoreSaver.loadRecentPhotos()
            _uiState.update {
                it.copy(
                    recentPhotos = photos,
                    latestPhoto = photos.firstOrNull()
                )
            }
        }
    }

    private fun loadGalleryPhotoIntoStudio(photo: CapturedPhoto) {
        galleryLoadJob?.cancel()
        galleryRenderJob?.cancel()
        galleryLoadJob = viewModelScope.launch {
            val source = if (photo.isVideo) {
                loadVideoPosterBitmap(photo.uriString)
            } else {
                mediaStoreSaver.loadBitmapFromUri(photo.uriString, maxEdgePx = 1600)
            }
            if (source == null) {
                _uiState.update {
                    it.copy(
                        gallerySourceBitmap = null,
                        galleryPreviewBitmap = null,
                        errorMessage = if (photo.isVideo) null else "Could not load ${photo.displayName}"
                    )
                }
                return@launch
            }
            val preset = FilterCatalog.byId(photo.presetId)
            val adjustments = preset.defaultAdjustments
            val activeLut = resolveLutById(adjustments.customLutId)
            val preview = if (photo.isVideo) {
                source
            } else {
                withContext(Dispatchers.Default) {
                    fullResRenderer.renderFullResolution(
                        source = source,
                        preset = preset,
                        adjustments = adjustments,
                        portraitBokehStrength = 0f,
                        customLut = activeLut
                    )
                }
            }
            _uiState.update {
                it.copy(
                    gallerySourceBitmap = source,
                    galleryPreviewBitmap = preview,
                    galleryPreset = preset,
                    galleryAdjustments = adjustments,
                    galleryUndoStack = emptyList(),
                    galleryRedoStack = emptyList()
                )
            }
        }
    }

    private fun renderGalleryPreviewAsync(preset: FilterPreset, adjustments: ImageAdjustments) {
        val selected = _uiState.value.selectedGalleryPhoto
        if (selected?.isVideo == true) return
        val source = _uiState.value.gallerySourceBitmap ?: return
        val activeGalleryLut = resolveLutById(adjustments.customLutId)
        galleryRenderJob?.cancel()
        galleryRenderJob = viewModelScope.launch {
            delay(45L)
            val preview = withContext(Dispatchers.Default) {
                fullResRenderer.renderFullResolution(
                    source = source,
                    preset = preset,
                    adjustments = adjustments,
                    portraitBokehStrength = 0f,
                    customLut = activeGalleryLut
                )
            }
            _uiState.update { it.copy(galleryPreviewBitmap = preview) }
        }
    }

    private suspend fun loadVideoPosterBitmap(uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(getApplication(), uri)
            }
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveLutById(id: String?): CubeLutData? {
        if (id.isNullOrBlank()) return null
        return _uiState.value.availableLuts.firstOrNull { it.id == id }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun resolveDisplayNameFromUri(app: Application, uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        } ?: uri.lastPathSegment
    }.getOrNull()

    private fun scheduleFocusReticleTimeout(isLocked: Boolean) {
        focusClearJob?.cancel()
        if (isLocked) return
        focusClearJob = viewModelScope.launch {
            delay(2_800L)
            _uiState.update { state ->
                if (state.focusPoint?.isLocked == false) state.copy(focusPoint = null) else state
            }
        }
    }

    private fun showStatusBanner(message: String) {
        bannerClearJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerClearJob = viewModelScope.launch {
            delay(2_200L)
            _uiState.update { state ->
                if (state.statusBanner == message) state.copy(statusBanner = null) else state
            }
        }
    }

    private fun parseExifSummaryToBundle(exifSummary: String, settings: ProSettings): CapturedFrameBundle {
        var iso = _uiState.value.telemetry.iso
        var exposureNs = _uiState.value.telemetry.exposureTimeNs
        var aperture = _uiState.value.telemetry.aperture
        var focalMm = _uiState.value.telemetry.focalLengthMm

        val separator = if (exifSummary.contains("·")) "·" else "|"
        exifSummary.split(separator).map { it.trim() }.forEach { token ->
            when {
                token.startsWith("ISO ") -> token.removePrefix("ISO ").toIntOrNull()?.let { iso = it }
                token.startsWith("f/") -> token.removePrefix("f/").toFloatOrNull()?.let { aperture = it }
                token.endsWith("mm") -> token.removeSuffix("mm").toFloatOrNull()?.let { focalMm = it }
                token.startsWith("1/") && token.endsWith("s") -> {
                    token.removePrefix("1/").removeSuffix("s").toDoubleOrNull()?.let { denom ->
                        if (denom > 0.0) exposureNs = (1_000_000_000.0 / denom).roundToLong()
                    }
                }
                token.endsWith("\"") -> {
                    token.removeSuffix("\"").toDoubleOrNull()?.let { secs ->
                        if (secs > 0.0) exposureNs = (secs * 1_000_000_000.0).roundToLong()
                    }
                }
            }
        }

        return CapturedFrameBundle(
            frames = emptyList(),
            dngBytes = null,
            iso = iso,
            exposureTimeNs = exposureNs,
            focalLengthMm = focalMm,
            aperture = aperture,
            rotationDegrees = 0,
            isFrontFacing = _uiState.value.selectedLens?.isFrontFacing == true
        )
    }

    private data class VisualSyncPayload(
        val preset: FilterPreset,
        val adjustments: ImageAdjustments,
        val settings: ProSettings,
        val splitPosition: Float
    )

    companion object {
        private const val MAX_GALLERY_HISTORY = 20
    }
}
