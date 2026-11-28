package com.camera20.pro.ui.state

import android.graphics.Bitmap
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CaptureTelemetry
import com.camera20.pro.domain.model.CapturedPhoto
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.CustomCameraBank
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.FocusPointUi
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.LensType
import com.camera20.pro.domain.model.MeteringPointUi
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.SensorLevelState
import com.camera20.pro.domain.model.UserFilmRecipe

enum class ManualControlTab(val label: String) {
    ISO("ISO"),
    SHUTTER("S"),
    FOCUS("MF"),
    WB("WB"),
    EV("EV"),
    BOKEH("BOKEH")
}

data class CameraUiState(
    val hasCameraPermission: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val lenses: List<LensInfo> = emptyList(),
    val selectedLens: LensInfo? = null,
    val settings: ProSettings = ProSettings(),
    val selectedPreset: FilterPreset = FilterCatalog.presets.first(),
    val adjustments: ImageAdjustments = FilterCatalog.presets.first().defaultAdjustments,
    val telemetry: CaptureTelemetry = CaptureTelemetry(),
    val histogram: HistogramData = HistogramData(),
    val levelState: SensorLevelState = SensorLevelState(),
    val focusPoint: FocusPointUi? = null,
    val meteringPoint: MeteringPointUi? = null,
    val splitComparePosition: Float = 1.0f,
    val isSplitCompareActive: Boolean = false,
    val activeManualControl: ManualControlTab? = null,
    val isFilterDrawerOpen: Boolean = false,
    val isTuneSheetOpen: Boolean = false,
    val isColoristDrawerOpen: Boolean = false,
    val isProOptionsOpen: Boolean = false,
    val isHardwareInfoOpen: Boolean = false,
    val isScreenFlashOverlayVisible: Boolean = false,
    val customBanks: List<CustomCameraBank> = emptyList(),
    val activeBankSlot: Int? = null,
    val isCapturing: Boolean = false,
    val countdownRemaining: Int = 0,
    val captureFlashPulse: Boolean = false,
    val isRecordingVideo: Boolean = false,
    val recordingDurationMs: Long = 0L,
    val audioNormalizedPeak: Float = 0f,
    val audioDbLevel: Float = -60f,
    val availableLuts: List<CubeLutData> = emptyList(),
    val activeLut: CubeLutData? = null,
    val userRecipes: List<UserFilmRecipe> = emptyList(),
    val isIntervalRunning: Boolean = false,
    val intervalShotsTaken: Int = 0,
    val intervalNextCountdownSec: Int = 0,
    val focusPullPointA: Float? = null,
    val focusPullPointB: Float? = null,
    val isFocusPulling: Boolean = false,
    val recentPhotos: List<CapturedPhoto> = emptyList(),
    val latestPhoto: CapturedPhoto? = null,
    val showGalleryStudio: Boolean = false,
    val selectedGalleryPhoto: CapturedPhoto? = null,
    val gallerySourceBitmap: Bitmap? = null,
    val galleryPreviewBitmap: Bitmap? = null,
    val galleryPreset: FilterPreset = FilterCatalog.presets.first(),
    val galleryAdjustments: ImageAdjustments = FilterCatalog.presets.first().defaultAdjustments,
    val gallerySplitPos: Float = 1.0f,
    val galleryUndoStack: List<Pair<FilterPreset, ImageAdjustments>> = emptyList(),
    val galleryRedoStack: List<Pair<FilterPreset, ImageAdjustments>> = emptyList(),
    val showDeleteConfirmDialog: Boolean = false,
    val isSavingGalleryEdit: Boolean = false,
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

/**
 * Pure policy helpers for mode transitions, burst count selection, and lens switching.
 */
object CameraModePolicy {

    data class ModeTransitionResult(
        val settings: ProSettings,
        val activeManualControl: ManualControlTab?,
        val banner: String? = null
    )

    fun applyModeTransition(
        currentSettings: ProSettings,
        currentManualTab: ManualControlTab?,
        targetMode: CaptureMode,
        selectedLens: LensInfo?
    ): ModeTransitionResult {
        val updatedSettings = when (targetMode) {
            CaptureMode.AUTO_PLUS -> currentSettings.copy(
                captureMode = CaptureMode.AUTO_PLUS,
                magicEnhanceEnabled = true,
                isoAuto = true,
                shutterAuto = true,
                focusAuto = true,
                rawSaveEnabled = false
            )
            CaptureMode.PRO -> currentSettings.copy(
                captureMode = CaptureMode.PRO,
                rawSaveEnabled = currentSettings.rawSaveEnabled && (selectedLens?.supportsRaw == true)
            )
            CaptureMode.VIDEO -> currentSettings.copy(
                captureMode = CaptureMode.VIDEO,
                rawSaveEnabled = false,
                shutterAuto = if (currentSettings.shutter180RuleEnabled) false else currentSettings.shutterAuto,
                exposureTimeNs = if (currentSettings.shutter180RuleEnabled) {
                    ProSettingsFormatter.shutter180RuleNs(currentSettings.videoFps.fps)
                } else {
                    currentSettings.exposureTimeNs
                }
            )
            CaptureMode.NIGHT -> currentSettings.copy(
                captureMode = CaptureMode.NIGHT,
                magicEnhanceEnabled = true,
                isoAuto = true,
                shutterAuto = true,
                focusAuto = true,
                rawSaveEnabled = false
            )
            CaptureMode.LONG_EXP -> currentSettings.copy(
                captureMode = CaptureMode.LONG_EXP,
                magicEnhanceEnabled = true,
                rawSaveEnabled = false
            )
            CaptureMode.PORTRAIT -> currentSettings.copy(
                captureMode = CaptureMode.PORTRAIT,
                magicEnhanceEnabled = true,
                portraitBokehStrength = currentSettings.portraitBokehStrength.coerceAtLeast(0.55f),
                rawSaveEnabled = false
            )
            CaptureMode.AEB -> currentSettings.copy(
                captureMode = CaptureMode.AEB,
                magicEnhanceEnabled = true,
                rawSaveEnabled = false
            )
            CaptureMode.RAW -> {
                val canRaw = selectedLens?.supportsRaw == true
                currentSettings.copy(
                    captureMode = CaptureMode.RAW,
                    rawSaveEnabled = canRaw
                )
            }
        }

        val clamped = ProSettingsFormatter.clampProSettings(updatedSettings, selectedLens)

        val nextTab = when (targetMode) {
            CaptureMode.PRO -> currentManualTab ?: ManualControlTab.ISO
            CaptureMode.PORTRAIT -> ManualControlTab.BOKEH
            CaptureMode.AUTO_PLUS, CaptureMode.VIDEO, CaptureMode.NIGHT, CaptureMode.LONG_EXP, CaptureMode.AEB ->
                if (currentManualTab == ManualControlTab.BOKEH) null else currentManualTab
            CaptureMode.RAW ->
                if (currentManualTab == ManualControlTab.BOKEH) ManualControlTab.ISO else currentManualTab
        }

        val banner = when (targetMode) {
            CaptureMode.AUTO_PLUS -> "AI+ Computational HDR Active"
            CaptureMode.VIDEO -> "Cinema ${clamped.videoResolution.label} · ${clamped.videoFps.label}"
            CaptureMode.NIGHT -> "Night Stack · 6-Frame Fusion"
            CaptureMode.LONG_EXP -> "Long Exposure · ${clamped.longExposureStyle.label}"
            CaptureMode.PORTRAIT -> "Portrait Optical Falloff"
            CaptureMode.AEB -> "AEB HDR · ±${clamped.aebEvStep} EV 3-Frame Bracket"
            CaptureMode.RAW -> if (selectedLens?.supportsRaw == true) {
                "12-bit RAW DNG + Graded JPEG"
            } else {
                "RAW DNG unsupported on ${selectedLens?.displayLabel ?: "lens"} · High-Bit JPEG"
            }
            CaptureMode.PRO -> null
        }

        return ModeTransitionResult(
            settings = clamped,
            activeManualControl = nextTab,
            banner = banner
        )
    }

    fun computeBurstCount(settings: ProSettings): Int = when (settings.captureMode) {
        CaptureMode.NIGHT -> 6
        CaptureMode.LONG_EXP -> settings.longExposureFrames.coerceIn(2, 10)
        CaptureMode.AEB -> 3
        CaptureMode.AUTO_PLUS -> when {
            settings.superResZoomEnabled && settings.zoomRatio >= 1.8f -> 4
            settings.magicEnhanceEnabled -> 3
            else -> 1
        }
        CaptureMode.PRO, CaptureMode.VIDEO, CaptureMode.PORTRAIT, CaptureMode.RAW -> 1
    }

    fun pickDefaultLens(lenses: List<LensInfo>): LensInfo? =
        lenses.firstOrNull { !it.isFrontFacing && it.lensType == LensType.WIDE }
            ?: lenses.firstOrNull { !it.isFrontFacing }
            ?: lenses.firstOrNull()

    fun findFlipTargetLens(lenses: List<LensInfo>, currentLens: LensInfo?): LensInfo? {
        if (lenses.isEmpty()) return null
        val wantFront = currentLens?.isFrontFacing != true
        return if (wantFront) {
            lenses.firstOrNull { it.isFrontFacing }
        } else {
            lenses.firstOrNull { !it.isFrontFacing && it.lensType == LensType.WIDE }
                ?: lenses.firstOrNull { !it.isFrontFacing }
        }
    }
}
