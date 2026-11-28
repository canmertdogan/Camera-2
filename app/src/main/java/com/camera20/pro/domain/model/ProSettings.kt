package com.camera20.pro.domain.model

import java.util.Locale
import kotlin.math.roundToInt

enum class CaptureMode(val label: String, val badge: String) {
    AUTO_PLUS("AUTO+", "AI+"),
    PRO("PRO", "M"),
    VIDEO("VIDEO", "CINE"),
    NIGHT("NIGHT", "NGT"),
    LONG_EXP("LONG EXP", "ND"),
    PORTRAIT("PORTRAIT", "PRT"),
    AEB("AEB", "HDR3"),
    RAW("RAW", "DNG")
}

enum class VideoFps(val fps: Int, val label: String) {
    FPS_24(24, "24p"),
    FPS_30(30, "30p"),
    FPS_60(60, "60p")
}

enum class VideoResolution(val width: Int, val height: Int, val label: String) {
    FHD_1080P(1920, 1080, "1080p"),
    UHD_4K(3840, 2160, "4K")
}

enum class CinemaGuide(val label: String, val ratio: Float) {
    NONE("Off", 0f),
    SCOPE_239("2.39:1", 2.39f),
    CINEMA_185("1.85:1", 1.85f)
}

enum class LongExposureStyle(val label: String) {
    LIGHT_TRAILS("Light Trails"),
    SILK_ND("Silk ND")
}

enum class HistogramViewMode(val label: String) {
    COMBINED("RGB+L"),
    PARADE("PARADE"),
    ZONES("IRE")
}

enum class WhiteBalancePreset(val label: String, val kelvin: Int) {
    AUTO("AWB", 5500),
    DAYLIGHT("Day", 5500),
    CLOUDY("Cloudy", 6500),
    SHADE("Shade", 7500),
    TUNGSTEN("Tungsten", 3200),
    FLUORESCENT("Fluor", 4200),
    CUSTOM("Kelvin", 5500)
}

enum class FlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On"),
    TORCH("Torch")
}

enum class GridOverlay(val label: String) {
    NONE("Off"),
    THIRDS("3x3"),
    GOLDEN("Phi"),
    SQUARE("1:1"),
    CROSSHAIR("+")
}

enum class AspectRatioOption(val label: String, val ratio: Float) {
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_1_1("1:1", 1f),
    FULL("FULL", 0f)
}

enum class FocusPeakingColor(val label: String, val hexColor: Long) {
    CYAN("Cyan", 0xFF22D3EE),
    AMBER("Amber", 0xFFF59E0B),
    RED("Red", 0xFFEF4444)
}

/**
 * Full manual & computational camera configuration state.
 */
data class ProSettings(
    val captureMode: CaptureMode = CaptureMode.AUTO_PLUS,
    val isoAuto: Boolean = true,
    val iso: Int = 200,
    val shutterAuto: Boolean = true,
    val exposureTimeNs: Long = 16_666_666L,
    val focusAuto: Boolean = true,
    val focusDistanceNormalized: Float = 0.0f,
    val whiteBalancePreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val kelvin: Int = 5500,
    val wbTint: Float = 0f,
    val evCompensation: Int = 0,
    val zoomRatio: Float = 1.0f,
    val flashMode: FlashMode = FlashMode.OFF,
    val aeAfLocked: Boolean = false,
    val timerSeconds: Int = 0,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val gridOverlay: GridOverlay = GridOverlay.THIRDS,
    val levelerEnabled: Boolean = true,
    val histogramEnabled: Boolean = true,
    val focusPeakingEnabled: Boolean = false,
    val focusPeakingColor: FocusPeakingColor = FocusPeakingColor.AMBER,
    val zebraEnabled: Boolean = false,
    val falseColorEnabled: Boolean = false,
    val magicEnhanceEnabled: Boolean = true,
    val rawSaveEnabled: Boolean = false,
    val portraitBokehStrength: Float = 0.55f,
    val longExposureStyle: LongExposureStyle = LongExposureStyle.LIGHT_TRAILS,
    val longExposureFrames: Int = 6,
    val aebEvStep: Int = 2,
    val splitAeAfEnabled: Boolean = false,
    val stabilizationEnabled: Boolean = true,
    val screenFlashSelfieEnabled: Boolean = true,
    val volumeShutterEnabled: Boolean = true,
    val histogramViewMode: HistogramViewMode = HistogramViewMode.COMBINED,
    val videoFps: VideoFps = VideoFps.FPS_24,
    val videoResolution: VideoResolution = VideoResolution.FHD_1080P,
    val shutter180RuleEnabled: Boolean = true,
    val logProfileEnabled: Boolean = false,
    val cinemaGuide: CinemaGuide = CinemaGuide.NONE,
    val recordAudioEnabled: Boolean = true,
    val superResZoomEnabled: Boolean = true,
    val highRes108MpEnabled: Boolean = false,
    val intervalSeconds: Int = 0,
    val intervalMaxShots: Int = 10
)

/**
 * Standard shutter stops (in nanoseconds) and formatting helpers for Pro controls & EXIF HUD.
 */
object ProSettingsFormatter {
    val STANDARD_SHUTTER_NS: List<Long> = listOf(
        125_000L,          // 1/8000s
        250_000L,          // 1/4000s
        500_000L,          // 1/2000s
        1_000_000L,        // 1/1000s
        2_000_000L,        // 1/500s
        4_000_000L,        // 1/250s
        8_000_000L,        // 1/125s
        16_666_666L,       // 1/60s
        33_333_333L,       // 1/30s
        66_666_666L,       // 1/15s
        125_000_000L,      // 1/8s
        250_000_000L,      // 1/4s
        500_000_000L,      // 1/2s
        1_000_000_000L,    // 1s
        2_000_000_000L,    // 2s
        4_000_000_000L,    // 4s
        8_000_000_000L,    // 8s
        15_000_000_000L,   // 15s
        30_000_000_000L    // 30s
    )

    val STANDARD_ISO_STOPS: List<Int> = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800,
        1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 12800
    )

    fun formatShutter(exposureTimeNs: Long): String {
        if (exposureTimeNs <= 0L) return "AUTO"
        val seconds = exposureTimeNs / 1_000_000_000.0
        return when {
            seconds >= 1.0 -> {
                val rounded = (seconds * 10.0).roundToInt() / 10.0
                if (rounded % 1.0 == 0.0) "${rounded.toInt()}\"" else "$rounded\""
            }
            seconds >= 0.3 -> {
                val tenths = (seconds * 10.0).roundToInt() / 10.0
                "$tenths\""
            }
            else -> {
                val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
                "1/${denom}s"
            }
        }
    }

    fun formatIso(iso: Int, isAuto: Boolean = false): String =
        if (isAuto) "AUTO ($iso)" else "ISO $iso"

    fun formatEv(steps: Int, stepSize: Float): String {
        val ev = steps * stepSize
        return when {
            ev > 0.01f -> String.format(Locale.US, "+%.1f EV", ev)
            ev < -0.01f -> String.format(Locale.US, "%.1f EV", ev)
            else -> "0.0 EV"
        }
    }

    fun formatKelvin(kelvin: Int, isAuto: Boolean = false): String =
        if (isAuto) "AWB" else "${kelvin}K"

    fun shutter180RuleNs(fps: Int): Long =
        1_000_000_000L / (fps.coerceAtLeast(1) * 2L)

    fun clampProSettings(settings: ProSettings, lens: LensInfo?): ProSettings {
        if (lens == null) return settings
        return settings.copy(
            iso = settings.iso.coerceIn(lens.isoRange),
            exposureTimeNs = settings.exposureTimeNs.coerceIn(lens.exposureTimeRangeNs),
            evCompensation = settings.evCompensation.coerceIn(lens.exposureCompensationRange),
            zoomRatio = settings.zoomRatio.coerceIn(1.0f, lens.maxZoom.coerceAtLeast(1.0f)),
            focusDistanceNormalized = settings.focusDistanceNormalized.coerceIn(0f, 1f),
            kelvin = settings.kelvin.coerceIn(2200, 9500)
        )
    }

    /**
     * Computes normalized white-balance channel multipliers centered around `(1.0, 1.0, 1.0, 1.0)`
     * at 5500K / 0 tint so they can safely scale a sensor's calibrated AWB gains without introducing
     * magenta/pink casts.
     */
    fun kelvinToRgbGains(kelvin: Int, tint: Float = 0f): FloatArray {
        val k = kelvin.coerceIn(2000, 10000)
        // Normalized shift relative to 5500K neutral daylight (-1.0 cool .. +1.0 warm)
        val normWarm = ((k - 5500f) / 3500f).coerceIn(-1.0f, 1.2f)
        val tintNorm = (tint.coerceIn(-50f, 50f) / 50f)

        val redMult = (1.0f + normWarm * 0.42f + tintNorm * 0.14f).coerceIn(0.55f, 1.85f)
        val greenMult = (1.0f - tintNorm * 0.18f).coerceIn(0.75f, 1.35f)
        val blueMult = (1.0f - normWarm * 0.40f + tintNorm * 0.14f).coerceIn(0.55f, 1.85f)
        return floatArrayOf(redMult, greenMult, greenMult, blueMult)
    }
}
