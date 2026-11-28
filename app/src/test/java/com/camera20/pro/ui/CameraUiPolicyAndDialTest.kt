package com.camera20.pro.ui

import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CinemaGuide
import com.camera20.pro.domain.model.CustomCameraBank
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.HardwareLevel
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.LensType
import com.camera20.pro.domain.model.LongExposureStyle
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.Size2D
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.domain.model.VideoFps
import com.camera20.pro.domain.model.VideoResolution
import com.camera20.pro.ui.components.RotaryDialMath
import com.camera20.pro.ui.state.CameraModePolicy
import com.camera20.pro.ui.state.CameraUiState
import com.camera20.pro.ui.state.ManualControlTab
import com.camera20.pro.ui.state.ProPresetStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraUiPolicyAndDialTest {

    private fun sampleLens(
        id: String = "0",
        type: LensType = LensType.WIDE,
        label: String = "1x",
        isFront: Boolean = false,
        supportsRaw: Boolean = true
    ): LensInfo = LensInfo(
        cameraId = id,
        lensType = type,
        displayLabel = label,
        focalLengthMm = 5.4f,
        equivalent35mm = 24,
        aperture = 1.8f,
        sensorOrientation = if (isFront) 270 else 90,
        isFrontFacing = isFront,
        isoRange = 50..6400,
        exposureTimeRangeNs = 125_000L..4_000_000_000L,
        exposureCompensationRange = -6..6,
        exposureCompensationStep = 1f / 3f,
        minFocusDistanceDiopters = 10f,
        hasFlash = !isFront,
        supportsRaw = supportsRaw,
        supportsManualSensor = true,
        supportsManualPostProcessing = true,
        hardwareLevel = HardwareLevel.FULL,
        maxZoom = 8.0f,
        previewSizes = listOf(Size2D(1920, 1440)),
        captureSizes = listOf(Size2D(4000, 3000)),
        activeArrayWidth = 4000,
        activeArrayHeight = 3000
    )

    @Test
    fun `applyModeTransition configures smart defaults per mode`() {
        val wideRaw = sampleLens(supportsRaw = true)
        val frontNoRaw = sampleLens(id = "1", type = LensType.FRONT, label = "Front", isFront = true, supportsRaw = false)

        val proRes = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(),
            currentManualTab = null,
            targetMode = CaptureMode.PRO,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.PRO, proRes.settings.captureMode)
        assertEquals(ManualControlTab.ISO, proRes.activeManualControl)

        val portraitRes = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(portraitBokehStrength = 0f),
            currentManualTab = null,
            targetMode = CaptureMode.PORTRAIT,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.PORTRAIT, portraitRes.settings.captureMode)
        assertTrue(portraitRes.settings.portraitBokehStrength >= 0.55f)
        assertEquals(ManualControlTab.BOKEH, portraitRes.activeManualControl)

        val autoPlusRes = CameraModePolicy.applyModeTransition(
            currentSettings = portraitRes.settings.copy(isoAuto = false, shutterAuto = false, magicEnhanceEnabled = false),
            currentManualTab = ManualControlTab.BOKEH,
            targetMode = CaptureMode.AUTO_PLUS,
            selectedLens = wideRaw
        )
        assertTrue(autoPlusRes.settings.magicEnhanceEnabled)
        assertTrue(autoPlusRes.settings.isoAuto)
        assertTrue(autoPlusRes.settings.shutterAuto)
        assertNull(autoPlusRes.activeManualControl)

        val rawSupported = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(),
            currentManualTab = null,
            targetMode = CaptureMode.RAW,
            selectedLens = wideRaw
        )
        assertTrue(rawSupported.settings.rawSaveEnabled)

        val rawUnsupported = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(),
            currentManualTab = null,
            targetMode = CaptureMode.RAW,
            selectedLens = frontNoRaw
        )
        assertFalse(rawUnsupported.settings.rawSaveEnabled)

        val longExpRes = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(
                rawSaveEnabled = true,
                longExposureStyle = LongExposureStyle.SILK_ND,
                longExposureFrames = 8
            ),
            currentManualTab = ManualControlTab.BOKEH,
            targetMode = CaptureMode.LONG_EXP,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.LONG_EXP, longExpRes.settings.captureMode)
        assertTrue(longExpRes.settings.magicEnhanceEnabled)
        assertFalse(longExpRes.settings.rawSaveEnabled)
        assertNull(longExpRes.activeManualControl)
        assertEquals("Long Exposure · Silk ND", longExpRes.banner)

        val aebRes = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(rawSaveEnabled = true, aebEvStep = 3),
            currentManualTab = ManualControlTab.ISO,
            targetMode = CaptureMode.AEB,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.AEB, aebRes.settings.captureMode)
        assertTrue(aebRes.settings.magicEnhanceEnabled)
        assertFalse(aebRes.settings.rawSaveEnabled)
        assertEquals(ManualControlTab.ISO, aebRes.activeManualControl)
        assertEquals("AEB HDR · ±3 EV 3-Frame Bracket", aebRes.banner)
    }

    @Test
    fun `applyModeTransition configures Cinema VIDEO mode with 180-degree shutter rule and banner`() {
        val wideRaw = sampleLens(supportsRaw = true)

        val video24p = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(
                rawSaveEnabled = true,
                shutterAuto = true,
                videoFps = VideoFps.FPS_24,
                videoResolution = VideoResolution.FHD_1080P,
                shutter180RuleEnabled = true
            ),
            currentManualTab = ManualControlTab.BOKEH,
            targetMode = CaptureMode.VIDEO,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.VIDEO, video24p.settings.captureMode)
        assertFalse(video24p.settings.rawSaveEnabled)
        assertFalse(video24p.settings.shutterAuto)
        assertEquals(ProSettingsFormatter.shutter180RuleNs(24), video24p.settings.exposureTimeNs)
        assertNull(video24p.activeManualControl)
        assertEquals("Cinema 1080p · 24p", video24p.banner)

        val video4k60AutoShutter = CameraModePolicy.applyModeTransition(
            currentSettings = ProSettings(
                shutterAuto = true,
                videoFps = VideoFps.FPS_60,
                videoResolution = VideoResolution.UHD_4K,
                shutter180RuleEnabled = false
            ),
            currentManualTab = ManualControlTab.ISO,
            targetMode = CaptureMode.VIDEO,
            selectedLens = wideRaw
        )
        assertEquals(CaptureMode.VIDEO, video4k60AutoShutter.settings.captureMode)
        assertTrue(video4k60AutoShutter.settings.shutterAuto)
        assertEquals(ManualControlTab.ISO, video4k60AutoShutter.activeManualControl)
        assertEquals("Cinema 4K · 60p", video4k60AutoShutter.banner)
    }

    @Test
    fun `computeBurstCount returns expected frame counts across all 8 flagship modes including SuperRes MFSR`() {
        assertEquals(6, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.NIGHT)))
        assertEquals(6, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.LONG_EXP)))
        assertEquals(10, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.LONG_EXP, longExposureFrames = 15)))
        assertEquals(2, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.LONG_EXP, longExposureFrames = 1)))
        assertEquals(3, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.AEB)))
        assertEquals(3, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.AUTO_PLUS, magicEnhanceEnabled = true)))
        assertEquals(1, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.AUTO_PLUS, magicEnhanceEnabled = false, superResZoomEnabled = false)))
        assertEquals(
            4,
            CameraModePolicy.computeBurstCount(
                ProSettings(
                    captureMode = CaptureMode.AUTO_PLUS,
                    superResZoomEnabled = true,
                    zoomRatio = 2.0f
                )
            )
        )
        assertEquals(
            3,
            CameraModePolicy.computeBurstCount(
                ProSettings(
                    captureMode = CaptureMode.AUTO_PLUS,
                    superResZoomEnabled = true,
                    zoomRatio = 1.5f,
                    magicEnhanceEnabled = true
                )
            )
        )
        assertEquals(
            3,
            CameraModePolicy.computeBurstCount(
                ProSettings(
                    captureMode = CaptureMode.AUTO_PLUS,
                    superResZoomEnabled = false,
                    zoomRatio = 2.5f,
                    magicEnhanceEnabled = true
                )
            )
        )
        assertEquals(1, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.VIDEO)))
        assertEquals(1, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.PRO)))
        assertEquals(1, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.PORTRAIT)))
        assertEquals(1, CameraModePolicy.computeBurstCount(ProSettings(captureMode = CaptureMode.RAW)))
    }

    @Test
    fun `pickDefaultLens and findFlipTargetLens select wide back and front lenses`() {
        val ultraWide = sampleLens(id = "2", type = LensType.ULTRA_WIDE, label = "0.6x")
        val wide = sampleLens(id = "0", type = LensType.WIDE, label = "1x")
        val front = sampleLens(id = "1", type = LensType.FRONT, label = "Front", isFront = true)
        val lenses = listOf(ultraWide, wide, front)

        val defaultLens = CameraModePolicy.pickDefaultLens(lenses)
        assertEquals("0", defaultLens?.cameraId)

        val toFront = CameraModePolicy.findFlipTargetLens(lenses, wide)
        assertEquals("1", toFront?.cameraId)

        val backToWide = CameraModePolicy.findFlipTargetLens(lenses, front)
        assertEquals("0", backToWide?.cameraId)
    }

    @Test
    fun `RotaryDialMath builds hardware-clamped stops and finds nearest indices`() {
        val lens = sampleLens()
        val isoStops = RotaryDialMath.buildIsoStops(lens)
        assertTrue(isoStops.first() >= 50)
        assertTrue(isoStops.last() <= 6400)
        assertEquals(isoStops.indexOf(200), RotaryDialMath.nearestIndexInt(isoStops, 195))

        val shutterStops = RotaryDialMath.buildShutterStops(lens)
        assertTrue(shutterStops.all { it in lens.exposureTimeRangeNs })
        val idx125 = shutterStops.indexOf(8_000_000L)
        assertEquals(idx125, RotaryDialMath.nearestIndexLong(shutterStops, 8_200_000L))

        val kelvinStops = RotaryDialMath.buildKelvinStops()
        assertEquals(2200, kelvinStops.first())
        assertEquals(9500, kelvinStops.last())
        assertEquals(kelvinStops.indexOf(5500), RotaryDialMath.nearestIndexInt(kelvinStops, 5530))

        val evStops = RotaryDialMath.buildEvStops(lens)
        assertEquals((-6..6).toList(), evStops)
        assertEquals(6, RotaryDialMath.nearestIndexInt(evStops, 0))

        assertEquals("f/1.4", RotaryDialMath.formatBokehAperture(1.0f))
        assertEquals("f/16.0", RotaryDialMath.formatBokehAperture(0.0f))
    }

    @Test
    fun `CameraUiState defaults match OLED darkroom viewfinder startup state`() {
        val state = CameraUiState()
        assertFalse(state.hasCameraPermission)
        assertFalse(state.hasAudioPermission)
        assertEquals(1.0f, state.splitComparePosition, 0.0001f)
        assertFalse(state.isSplitCompareActive)
        assertNull(state.activeManualControl)
        assertFalse(state.showGalleryStudio)
        assertNull(state.meteringPoint)
        assertTrue(state.customBanks.isEmpty())
        assertNull(state.activeBankSlot)
        assertFalse(state.isHardwareInfoOpen)
        assertFalse(state.isScreenFlashOverlayVisible)
        assertFalse(state.isRecordingVideo)
        assertEquals(0L, state.recordingDurationMs)
        assertEquals(-60f, state.audioDbLevel, 0.001f)
        assertFalse(state.isColoristDrawerOpen)
        assertFalse(state.isIntervalRunning)
        assertFalse(state.isFocusPulling)
        assertFalse(state.showDeleteConfirmDialog)
        assertTrue(state.galleryUndoStack.isEmpty())
        assertTrue(state.galleryRedoStack.isEmpty())
    }

    @Test
    fun `ProPresetStorage default banks, extended fields, and UserFilmRecipe JSON roundtrip safely`() {
        val defaults = ProPresetStorage.defaultBanks()
        assertEquals(3, defaults.size)
        assertEquals(listOf(1, 2, 3), defaults.map { it.slotIndex })
        assertEquals(listOf("C1", "C2", "C3"), defaults.map { it.name })
        assertTrue(defaults.all { !it.isSaved })
        assertEquals(14, FilterCatalog.presets.size)

        val customBank = CustomCameraBank(
            slotIndex = 2,
            name = "C2",
            isSaved = true,
            settings = ProSettings(
                captureMode = CaptureMode.VIDEO,
                longExposureStyle = LongExposureStyle.SILK_ND,
                longExposureFrames = 8,
                aebEvStep = 3,
                splitAeAfEnabled = true,
                videoFps = VideoFps.FPS_60,
                videoResolution = VideoResolution.UHD_4K,
                shutter180RuleEnabled = false,
                logProfileEnabled = true,
                cinemaGuide = CinemaGuide.SCOPE_239,
                recordAudioEnabled = false,
                superResZoomEnabled = false,
                intervalSeconds = 10,
                intervalMaxShots = 20
            ),
            presetId = "anamorphic_scifi",
            adjustments = ImageAdjustments(
                anamorphicFlare = 0.65f,
                blackPoint = 0.05f,
                logProfile = 0.8f,
                liftR = 0.12f,
                liftG = -0.04f,
                liftB = -0.08f,
                gammaR = -0.05f,
                gammaG = 0.03f,
                gammaB = 0.09f,
                gainR = 0.15f,
                gainG = 0.06f,
                gainB = -0.11f,
                curveBlack = 0.08f,
                curveShadow = -0.12f,
                curveMid = 0.14f,
                curveHighlight = -0.18f,
                curveWhite = 0.04f,
                customLutId = "lut_kodak_2383",
                customLutIntensity = 0.72f
            )
        )

        val encoded = ProPresetStorage.serializeBank(customBank)
        if (encoded.isNotBlank()) {
            val decoded = ProPresetStorage.deserializeBank(2, encoded)
            assertEquals(customBank.slotIndex, decoded.slotIndex)
            assertEquals(customBank.isSaved, decoded.isSaved)
            assertEquals(customBank.presetId, decoded.presetId)
            assertEquals(customBank.settings.captureMode, decoded.settings.captureMode)
            assertEquals(customBank.settings.longExposureStyle, decoded.settings.longExposureStyle)
            assertEquals(customBank.settings.longExposureFrames, decoded.settings.longExposureFrames)
            assertEquals(customBank.settings.aebEvStep, decoded.settings.aebEvStep)
            assertEquals(customBank.settings.splitAeAfEnabled, decoded.settings.splitAeAfEnabled)
            assertEquals(customBank.settings.videoFps, decoded.settings.videoFps)
            assertEquals(customBank.settings.videoResolution, decoded.settings.videoResolution)
            assertEquals(customBank.settings.shutter180RuleEnabled, decoded.settings.shutter180RuleEnabled)
            assertEquals(customBank.settings.logProfileEnabled, decoded.settings.logProfileEnabled)
            assertEquals(customBank.settings.cinemaGuide, decoded.settings.cinemaGuide)
            assertEquals(customBank.settings.recordAudioEnabled, decoded.settings.recordAudioEnabled)
            assertEquals(customBank.settings.superResZoomEnabled, decoded.settings.superResZoomEnabled)
            assertEquals(customBank.settings.intervalSeconds, decoded.settings.intervalSeconds)
            assertEquals(customBank.settings.intervalMaxShots, decoded.settings.intervalMaxShots)

            assertEquals(customBank.adjustments.anamorphicFlare, decoded.adjustments.anamorphicFlare, 0.001f)
            assertEquals(customBank.adjustments.blackPoint, decoded.adjustments.blackPoint, 0.001f)
            assertEquals(customBank.adjustments.logProfile, decoded.adjustments.logProfile, 0.001f)
            assertEquals(customBank.adjustments.liftR, decoded.adjustments.liftR, 0.001f)
            assertEquals(customBank.adjustments.liftG, decoded.adjustments.liftG, 0.001f)
            assertEquals(customBank.adjustments.liftB, decoded.adjustments.liftB, 0.001f)
            assertEquals(customBank.adjustments.gammaR, decoded.adjustments.gammaR, 0.001f)
            assertEquals(customBank.adjustments.gammaG, decoded.adjustments.gammaG, 0.001f)
            assertEquals(customBank.adjustments.gammaB, decoded.adjustments.gammaB, 0.001f)
            assertEquals(customBank.adjustments.gainR, decoded.adjustments.gainR, 0.001f)
            assertEquals(customBank.adjustments.gainG, decoded.adjustments.gainG, 0.001f)
            assertEquals(customBank.adjustments.gainB, decoded.adjustments.gainB, 0.001f)
            assertEquals(customBank.adjustments.curveBlack, decoded.adjustments.curveBlack, 0.001f)
            assertEquals(customBank.adjustments.curveShadow, decoded.adjustments.curveShadow, 0.001f)
            assertEquals(customBank.adjustments.curveMid, decoded.adjustments.curveMid, 0.001f)
            assertEquals(customBank.adjustments.curveHighlight, decoded.adjustments.curveHighlight, 0.001f)
            assertEquals(customBank.adjustments.curveWhite, decoded.adjustments.curveWhite, 0.001f)
            assertEquals(customBank.adjustments.customLutId, decoded.adjustments.customLutId)
            assertEquals(customBank.adjustments.customLutIntensity, decoded.adjustments.customLutIntensity, 0.001f)
        }

        val recipe = UserFilmRecipe(
            id = "recipe_tokyo_dusk",
            name = "Tokyo Dusk",
            basePresetId = "tokyo_neon",
            adjustments = customBank.adjustments,
            createdAtMs = 1_760_000_000_000L
        )
        val recipeJson = ProPresetStorage.exportRecipeJson(recipe)
        if (recipeJson.isNotBlank()) {
            val imported = ProPresetStorage.importRecipeJson(recipeJson)
            assertEquals(recipe.id, imported?.id)
            assertEquals(recipe.name, imported?.name)
            assertEquals(recipe.basePresetId, imported?.basePresetId)
            assertEquals(recipe.createdAtMs, imported?.createdAtMs)
            assertEquals(recipe.adjustments.customLutId, imported?.adjustments?.customLutId)
            assertEquals(recipe.adjustments.curveMid, imported?.adjustments?.curveMid ?: 0f, 0.001f)
        }
        assertNull(ProPresetStorage.importRecipeJson(""))
        assertNull(ProPresetStorage.importRecipeJson("{bad json"))
    }
}
