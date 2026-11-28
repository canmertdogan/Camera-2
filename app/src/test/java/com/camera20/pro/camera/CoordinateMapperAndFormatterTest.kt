package com.camera20.pro.camera

import android.graphics.Rect
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CaptureTelemetry
import com.camera20.pro.domain.model.CinemaGuide
import com.camera20.pro.domain.model.HardwareLevel
import com.camera20.pro.domain.model.HistogramViewMode
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.LensType
import com.camera20.pro.domain.model.LongExposureStyle
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.Size2D
import com.camera20.pro.domain.model.VideoFps
import com.camera20.pro.domain.model.VideoResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateMapperAndFormatterTest {

    @Test
    fun `computeJpegOrientation handles back and front cameras across all rotations`() {
        // Back camera with 90 deg sensor orientation
        assertEquals(90, CoordinateMapper.computeJpegOrientation(90, 0, isFrontFacing = false))
        assertEquals(0, CoordinateMapper.computeJpegOrientation(90, 90, isFrontFacing = false))
        assertEquals(270, CoordinateMapper.computeJpegOrientation(90, 180, isFrontFacing = false))
        assertEquals(180, CoordinateMapper.computeJpegOrientation(90, 270, isFrontFacing = false))

        // Front camera with 270 deg sensor orientation
        assertEquals(270, CoordinateMapper.computeJpegOrientation(270, 0, isFrontFacing = true))
        assertEquals(0, CoordinateMapper.computeJpegOrientation(270, 90, isFrontFacing = true))
        assertEquals(90, CoordinateMapper.computeJpegOrientation(270, 180, isFrontFacing = true))
        assertEquals(180, CoordinateMapper.computeJpegOrientation(270, 270, isFrontFacing = true))

        // Negative or non-canonical angles normalize cleanly
        assertEquals(90, CoordinateMapper.computeJpegOrientation(-270, 360, isFrontFacing = false))
    }

    @Test
    fun `computeZoomCropBounds returns centered crop and clamps to activeArray`() {
        val noZoom = CoordinateMapper.computeZoomCropBounds(0, 0, 4000, 3000, 1.0f)
        assertEquals(0, noZoom.left)
        assertEquals(0, noZoom.top)
        assertEquals(4000, noZoom.right)
        assertEquals(3000, noZoom.bottom)

        val zoom2x = CoordinateMapper.computeZoomCropBounds(0, 0, 4000, 3000, 2.0f)
        assertEquals(2000, zoom2x.width)
        assertEquals(1500, zoom2x.height)
        assertEquals(1000, zoom2x.left)
        assertEquals(750, zoom2x.top)
        assertEquals(3000, zoom2x.right)
        assertEquals(2250, zoom2x.bottom)

        // Zoom < 1 or NaN safely clamps to 1x full activeArray
        val zoomBelowOne = CoordinateMapper.computeZoomCropBounds(100, 50, 4100, 3050, 0.5f)
        assertEquals(100, zoomBelowOne.left)
        assertEquals(50, zoomBelowOne.top)
        assertEquals(4100, zoomBelowOne.right)
        assertEquals(3050, zoomBelowOne.bottom)

        // Framework Rect/MeteringRectangle wrappers handle even stubbed/empty Rect safely
        assertNotNull(CoordinateMapper.computeZoomCropRegion(Rect(), 2.0f))
        assertNotNull(CoordinateMapper.mapTapToMeteringRect(0.5f, 0.5f, Rect(), 90, false, 1.0f))
    }

    @Test
    fun `computeMeteringBounds rotates back camera 90deg and mirrors front camera 270deg`() {
        // Back camera 90 deg: top-center tap (0.5, 0.1) -> sensor left-center (sx=0.1 -> 400, sy=0.5 -> 1500)
        val backTopTap = CoordinateMapper.computeMeteringBounds(
            normX = 0.5f,
            normY = 0.1f,
            activeLeft = 0,
            activeTop = 0,
            activeRight = 4000,
            activeBottom = 3000,
            sensorOrientation = 90,
            isFrontFacing = false,
            zoomRatio = 1.0f,
            regionFraction = 0.1f
        )
        assertEquals(400, backTopTap.width)
        assertEquals(300, backTopTap.height)
        assertEquals(200, backTopTap.left)
        assertEquals(1350, backTopTap.top)

        // Back camera 90 deg: right-center tap (0.9, 0.5) -> sensor top-center (sx=0.5 -> 2000, sy=0.1 -> 300)
        val backRightTap = CoordinateMapper.computeMeteringBounds(
            normX = 0.9f,
            normY = 0.5f,
            activeLeft = 0,
            activeTop = 0,
            activeRight = 4000,
            activeBottom = 3000,
            sensorOrientation = 90,
            isFrontFacing = false,
            zoomRatio = 1.0f,
            regionFraction = 0.1f
        )
        assertEquals(1800, backRightTap.left)
        assertEquals(150, backRightTap.top)

        // Front camera 270 deg: top-left tap (0.0, 0.0) -> sensor (sx=1.0, sy=1.0) clamped inside activeArray
        val frontCorner = CoordinateMapper.computeMeteringBounds(
            normX = 0.0f,
            normY = 0.0f,
            activeLeft = 0,
            activeTop = 0,
            activeRight = 4000,
            activeBottom = 3000,
            sensorOrientation = 270,
            isFrontFacing = true,
            zoomRatio = 1.0f,
            regionFraction = 0.1f
        )
        assertTrue(frontCorner.left >= 0 && frontCorner.right <= 4000)
        assertTrue(frontCorner.top >= 0 && frontCorner.bottom <= 3000)
        assertEquals(3600, frontCorner.left)
        assertEquals(2700, frontCorner.top)
    }

    @Test
    fun `computeMeteringBounds accounts for zoomRatio and clamps out-of-bounds taps`() {
        // With 2x zoom, center tap (0.5, 0.5) remains centered at (2000, 1500) with half-sized box
        val zoomedCenter = CoordinateMapper.computeMeteringBounds(
            normX = 0.5f,
            normY = 0.5f,
            activeLeft = 0,
            activeTop = 0,
            activeRight = 4000,
            activeBottom = 3000,
            sensorOrientation = 90,
            isFrontFacing = false,
            zoomRatio = 2.0f,
            regionFraction = 0.1f
        )
        assertEquals(200, zoomedCenter.width)
        assertEquals(150, zoomedCenter.height)
        assertEquals(1900, zoomedCenter.left)
        assertEquals(1425, zoomedCenter.top)

        // Out-of-bounds tap gets clamped cleanly inside non-zero-origin activeArray
        val clamped = CoordinateMapper.computeMeteringBounds(
            normX = -0.5f,
            normY = 1.8f,
            activeLeft = 16,
            activeTop = 16,
            activeRight = 4016,
            activeBottom = 3016,
            sensorOrientation = 90,
            isFrontFacing = false,
            zoomRatio = 1.0f
        )
        assertTrue(clamped.left >= 16)
        assertTrue(clamped.top >= 16)
        assertTrue(clamped.right <= 4016)
        assertTrue(clamped.bottom <= 3016)
    }

    @Test
    fun `ProSettingsFormatter formats shutter ISO EV and Kelvin accurately`() {
        assertEquals("AUTO", ProSettingsFormatter.formatShutter(0L))
        assertEquals("1/1000s", ProSettingsFormatter.formatShutter(1_000_000L))
        assertEquals("1/60s", ProSettingsFormatter.formatShutter(16_666_666L))
        assertEquals("2\"", ProSettingsFormatter.formatShutter(2_000_000_000L))
        assertEquals("0.5\"", ProSettingsFormatter.formatShutter(500_000_000L))

        assertEquals("ISO 400", ProSettingsFormatter.formatIso(400, isAuto = false))
        assertEquals("AUTO (800)", ProSettingsFormatter.formatIso(800, isAuto = true))

        assertEquals("0.0 EV", ProSettingsFormatter.formatEv(0, 0.333f))
        assertEquals("+1.0 EV", ProSettingsFormatter.formatEv(3, 0.33333334f))
        assertEquals("-1.0 EV", ProSettingsFormatter.formatEv(-3, 0.33333334f))

        assertEquals("AWB", ProSettingsFormatter.formatKelvin(5500, isAuto = true))
        assertEquals("6500K", ProSettingsFormatter.formatKelvin(6500, isAuto = false))
    }

    @Test
    fun `ProSettingsFormatter clampProSettings and kelvinToRgbGains stay in valid bounds`() {
        val lens = LensInfo(
            cameraId = "0",
            lensType = LensType.WIDE,
            displayLabel = "1x",
            focalLengthMm = 4.7f,
            equivalent35mm = 26,
            aperture = 1.8f,
            sensorOrientation = 90,
            isFrontFacing = false,
            isoRange = 50..3200,
            exposureTimeRangeNs = 100_000L..1_000_000_000L,
            exposureCompensationRange = -6..6,
            exposureCompensationStep = 0.3333f,
            minFocusDistanceDiopters = 10f,
            hasFlash = true,
            supportsRaw = true,
            supportsManualSensor = true,
            supportsManualPostProcessing = true,
            hardwareLevel = HardwareLevel.FULL,
            maxZoom = 8.0f,
            previewSizes = listOf(Size2D(1920, 1440)),
            captureSizes = listOf(Size2D(4000, 3000)),
            activeArrayWidth = 4000,
            activeArrayHeight = 3000
        )

        val unclamped = ProSettings(
            iso = 12800,
            exposureTimeNs = 30_000_000_000L,
            evCompensation = 12,
            zoomRatio = 15.0f,
            focusDistanceNormalized = 1.5f,
            kelvin = 12000
        )
        val clamped = ProSettingsFormatter.clampProSettings(unclamped, lens)
        assertEquals(3200, clamped.iso)
        assertEquals(1_000_000_000L, clamped.exposureTimeNs)
        assertEquals(6, clamped.evCompensation)
        assertEquals(8.0f, clamped.zoomRatio, 0.001f)
        assertEquals(1.0f, clamped.focusDistanceNormalized, 0.001f)
        assertEquals(9500, clamped.kelvin)

        val warmGains = ProSettingsFormatter.kelvinToRgbGains(8500, tint = 0f)
        val coolGains = ProSettingsFormatter.kelvinToRgbGains(2500, tint = 0f)
        assertEquals(4, warmGains.size)
        assertEquals(4, coolGains.size)
        assertTrue(warmGains.all { it.isFinite() && it > 0f })
        assertTrue(coolGains.all { it.isFinite() && it > 0f })
        assertFalse(warmGains[0] == coolGains[0] && warmGains[3] == coolGains[3])
    }

    @Test
    fun `ProSettings and LensInfo flagship defaults match Camera 2_0 spec`() {
        val defaults = ProSettings()
        assertEquals(LongExposureStyle.LIGHT_TRAILS, defaults.longExposureStyle)
        assertEquals(6, defaults.longExposureFrames)
        assertEquals(2, defaults.aebEvStep)
        assertFalse(defaults.splitAeAfEnabled)
        assertTrue(defaults.stabilizationEnabled)
        assertTrue(defaults.screenFlashSelfieEnabled)
        assertTrue(defaults.volumeShutterEnabled)
        assertEquals(HistogramViewMode.COMBINED, defaults.histogramViewMode)

        val defaultTelemetry = CaptureTelemetry()
        assertFalse(defaultTelemetry.isStabilized)

        val lens = sampleLens(supportsOis = true)
        assertTrue(lens.supportsOis)
        assertEquals("AEB", CaptureMode.AEB.label)
        assertEquals("HDR3", CaptureMode.AEB.badge)
        assertEquals("LONG EXP", CaptureMode.LONG_EXP.label)
        assertEquals("ND", CaptureMode.LONG_EXP.badge)
    }

    @Test
    fun `FlagshipCapturePlanner computes AEB EV and manual shutter brackets accurately`() {
        val lens = sampleLens(
            exposureCompensationRange = -6..6,
            exposureCompensationStep = 1f / 3f,
            exposureTimeRangeNs = 100_000L..1_000_000_000L
        )

        // AE active: +/-2 EV with 1/3 EV step -> [-6, 0, +6] steps
        val aeOverrides = FlagshipCapturePlanner.buildFrameOverrides(
            mode = CaptureMode.AEB,
            burstCount = 3,
            settings = ProSettings(captureMode = CaptureMode.AEB, isoAuto = true, shutterAuto = true),
            lens = lens,
            aebEvStep = 2,
            manualShutterActive = false,
            fallbackExposureTimeNs = 16_666_666L
        )
        assertEquals(3, aeOverrides.size)
        assertEquals(listOf(-6, 0, 6), aeOverrides.map { it.evOffsetSteps })
        assertTrue(aeOverrides.all { it.exposureTimeNsOverride == null })

        // AE active with tighter hardware EV range clamps cleanly
        val tightLens = sampleLens(
            exposureCompensationRange = -4..4,
            exposureCompensationStep = 1f / 3f
        )
        val clampedAeOverrides = FlagshipCapturePlanner.buildFrameOverrides(
            mode = CaptureMode.AEB,
            burstCount = 3,
            settings = ProSettings(captureMode = CaptureMode.AEB),
            lens = tightLens,
            aebEvStep = 2,
            manualShutterActive = false,
            fallbackExposureTimeNs = 16_666_666L
        )
        assertEquals(listOf(-4, 0, 4), clampedAeOverrides.map { it.evOffsetSteps })

        // Manual shutter active: [0.33x, 1.0x, 3.0x] clamped to exposureTimeRangeNs
        val manualOverrides = FlagshipCapturePlanner.buildFrameOverrides(
            mode = CaptureMode.AEB,
            burstCount = 3,
            settings = ProSettings(
                captureMode = CaptureMode.AEB,
                shutterAuto = false,
                exposureTimeNs = 500_000_000L
            ),
            lens = lens,
            aebEvStep = 2,
            manualShutterActive = true,
            fallbackExposureTimeNs = 16_666_666L
        )
        assertEquals(3, manualOverrides.size)
        assertEquals(165_000_000L, manualOverrides[0].exposureTimeNsOverride)
        assertEquals(500_000_000L, manualOverrides[1].exposureTimeNsOverride)
        // 500ms * 3 = 1500ms -> clamped to lens max 1000ms
        assertEquals(1_000_000_000L, manualOverrides[2].exposureTimeNsOverride)
    }

    @Test
    fun `FlagshipCapturePlanner clamps LONG_EXP NIGHT and AEB burst counts`() {
        assertEquals(3, FlagshipCapturePlanner.computeBurstCount(CaptureMode.AEB, requestedBurstCount = 1))
        assertEquals(3, FlagshipCapturePlanner.computeBurstCount(CaptureMode.AEB, requestedBurstCount = 9))

        assertEquals(2, FlagshipCapturePlanner.computeBurstCount(CaptureMode.LONG_EXP, requestedBurstCount = 1))
        assertEquals(6, FlagshipCapturePlanner.computeBurstCount(CaptureMode.LONG_EXP, requestedBurstCount = 6))
        assertEquals(10, FlagshipCapturePlanner.computeBurstCount(CaptureMode.LONG_EXP, requestedBurstCount = 15))

        assertEquals(2, FlagshipCapturePlanner.computeBurstCount(CaptureMode.NIGHT, requestedBurstCount = 1))
        assertEquals(4, FlagshipCapturePlanner.computeBurstCount(CaptureMode.NIGHT, requestedBurstCount = 4))
        assertEquals(6, FlagshipCapturePlanner.computeBurstCount(CaptureMode.NIGHT, requestedBurstCount = 12))

        val lens = sampleLens()
        val longExpOverrides = FlagshipCapturePlanner.buildFrameOverrides(
            mode = CaptureMode.LONG_EXP,
            burstCount = 8,
            settings = ProSettings(captureMode = CaptureMode.LONG_EXP, longExposureFrames = 8),
            lens = lens,
            aebEvStep = 2,
            manualShutterActive = false,
            fallbackExposureTimeNs = 16_666_666L
        )
        assertEquals(8, longExpOverrides.size)
        assertTrue(longExpOverrides.all { it.evOffsetSteps == 0 && it.exposureTimeNsOverride == null })
    }

    @Test
    fun `ProSettingsFormatter shutter180RuleNs computes exact 180 degree shutter speeds`() {
        val ns24 = ProSettingsFormatter.shutter180RuleNs(24)
        val ns30 = ProSettingsFormatter.shutter180RuleNs(30)
        val ns60 = ProSettingsFormatter.shutter180RuleNs(60)

        assertEquals(1_000_000_000L / 48L, ns24)
        assertEquals("1/48s", ProSettingsFormatter.formatShutter(ns24))

        assertEquals(1_000_000_000L / 60L, ns30)
        assertEquals("1/60s", ProSettingsFormatter.formatShutter(ns30))

        assertEquals(1_000_000_000L / 120L, ns60)
        assertEquals("1/120s", ProSettingsFormatter.formatShutter(ns60))

        // Non-positive FPS clamps safely to 1 fps -> 1/2s
        assertEquals(500_000_000L, ProSettingsFormatter.shutter180RuleNs(0))
        assertEquals("0.5\"", ProSettingsFormatter.formatShutter(ProSettingsFormatter.shutter180RuleNs(-10)))
    }

    @Test
    fun `CaptureMode VIDEO and ProSettings cinema defaults match Paket 1 spec`() {
        assertEquals("VIDEO", CaptureMode.VIDEO.label)
        assertEquals("CINE", CaptureMode.VIDEO.badge)

        val defaults = ProSettings()
        assertEquals(VideoFps.FPS_24, defaults.videoFps)
        assertEquals(24, defaults.videoFps.fps)
        assertEquals("24p", defaults.videoFps.label)
        assertEquals(VideoResolution.FHD_1080P, defaults.videoResolution)
        assertEquals(1920, defaults.videoResolution.width)
        assertEquals(1080, defaults.videoResolution.height)
        assertTrue(defaults.shutter180RuleEnabled)
        assertFalse(defaults.logProfileEnabled)
        assertEquals(CinemaGuide.NONE, defaults.cinemaGuide)
        assertTrue(defaults.recordAudioEnabled)
    }

    @Test
    fun `VideoStreamPlanner selects 16_9 preview up to 1080p and best FPS range`() {
        val sizes = listOf(
            Size2D(3840, 2160),
            Size2D(1920, 1440),
            Size2D(1920, 1080),
            Size2D(1440, 1080),
            Size2D(1280, 720)
        )
        val videoPreview = VideoStreamPlanner.selectPreviewSize(
            previewSizes = sizes,
            captureMode = CaptureMode.VIDEO,
            aspectRatio = AspectRatioOption.RATIO_4_3
        )
        assertEquals(Size2D(1920, 1080), videoPreview)

        // Exact fixed FPS range wins
        assertEquals(
            24 to 24,
            VideoStreamPlanner.selectBestFpsRangeBounds(
                listOf(15 to 30, 24 to 24, 24 to 30, 30 to 30),
                targetFps = 24
            )
        )
        // Variable capped at target wins when fixed is absent
        assertEquals(
            15 to 24,
            VideoStreamPlanner.selectBestFpsRangeBounds(
                listOf(12 to 24, 15 to 24, 15 to 30, 30 to 30),
                targetFps = 24
            )
        )
        // Covering range wins when neither fixed nor upper-exact exists
        assertEquals(
            20 to 30,
            VideoStreamPlanner.selectBestFpsRangeBounds(
                listOf(15 to 30, 20 to 30, 30 to 60),
                targetFps = 24
            )
        )
        // Closest range wins when target 60 is unsupported
        assertEquals(
            30 to 30,
            VideoStreamPlanner.selectBestFpsRangeBounds(
                listOf(15 to 30, 30 to 30),
                targetFps = 60
            )
        )
    }

    @Test
    fun `AudioMeterMath computes bounded RMS dB and normalized VU peak`() {
        val silent = ShortArray(512)
        val (silentDb, silentPeak) = AudioMeterMath.computeSmoothedDbAndPeak(
            samples = silent,
            count = silent.size,
            previousDb = -60f
        )
        assertEquals(-60f, silentDb, 0.001f)
        assertEquals(0f, silentPeak, 0.001f)

        val loud = ShortArray(512) { Short.MAX_VALUE }
        val (loudDb, loudPeak) = AudioMeterMath.computeSmoothedDbAndPeak(
            samples = loud,
            count = loud.size,
            previousDb = -60f
        )
        assertTrue(loudDb in -60f..0f && loudDb > -60f)
        assertTrue(loudPeak in 0f..1f && loudPeak > 0f)
    }

    @Test
    fun `kelvinToRgbGains is neutral at 5500K and XiaomiCameraProfile classifies Macro and safe binned sizes`() {
        val neutral = ProSettingsFormatter.kelvinToRgbGains(5500, tint = 0f)
        assertEquals(1.0f, neutral[0], 0.02f)
        assertEquals(1.0f, neutral[1], 0.02f)
        assertEquals(1.0f, neutral[2], 0.02f)
        assertEquals(1.0f, neutral[3], 0.02f)

        assertTrue(
            XiaomiCameraProfile.isMacroSensor(
                focalLengthMm = 1.9f,
                minFocusDiopters = 25f,
                captureSizes = listOf(Size2D(1600, 1200)),
                isFrontFacing = false,
                hasFlash = false
            )
        )
        assertFalse(
            XiaomiCameraProfile.isMacroSensor(
                focalLengthMm = 5.9f,
                minFocusDiopters = 10f,
                captureSizes = listOf(Size2D(4000, 3000)),
                isFrontFacing = false,
                hasFlash = true
            )
        )

        val safeSize = XiaomiCameraProfile.selectSafeCaptureSize(
            captureSizes = listOf(
                Size2D(12000, 9000), // 108MP unbinned
                Size2D(4000, 3000),  // 12MP binned
                Size2D(1920, 1440)
            ),
            targetRatio = 4f / 3f
        )
        assertEquals(Size2D(4000, 3000), safeSize)
    }

    private fun sampleLens(
        exposureCompensationRange: IntRange = -6..6,
        exposureCompensationStep: Float = 1f / 3f,
        exposureTimeRangeNs: LongRange = 100_000L..1_000_000_000L,
        supportsOis: Boolean = false
    ) = LensInfo(
        cameraId = "0",
        lensType = LensType.WIDE,
        displayLabel = "1x",
        focalLengthMm = 4.7f,
        equivalent35mm = 26,
        aperture = 1.8f,
        sensorOrientation = 90,
        isFrontFacing = false,
        isoRange = 50..3200,
        exposureTimeRangeNs = exposureTimeRangeNs,
        exposureCompensationRange = exposureCompensationRange,
        exposureCompensationStep = exposureCompensationStep,
        minFocusDistanceDiopters = 10f,
        hasFlash = true,
        supportsRaw = true,
        supportsManualSensor = true,
        supportsManualPostProcessing = true,
        hardwareLevel = HardwareLevel.FULL,
        maxZoom = 8.0f,
        previewSizes = listOf(Size2D(1920, 1440)),
        captureSizes = listOf(Size2D(4000, 3000)),
        activeArrayWidth = 4000,
        activeArrayHeight = 3000,
        supportsOis = supportsOis
    )
}
