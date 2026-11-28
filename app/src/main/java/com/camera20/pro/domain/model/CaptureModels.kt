package com.camera20.pro.domain.model

data class HistogramData(
    val red: FloatArray = FloatArray(64),
    val green: FloatArray = FloatArray(64),
    val blue: FloatArray = FloatArray(64),
    val luma: FloatArray = FloatArray(64),
    val clippingHighlightRatio: Float = 0f,
    val clippingShadowRatio: Float = 0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HistogramData) return false
        return red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue) &&
            luma.contentEquals(other.luma) &&
            clippingHighlightRatio == other.clippingHighlightRatio &&
            clippingShadowRatio == other.clippingShadowRatio
    }

    override fun hashCode(): Int {
        var result = red.contentHashCode()
        result = 31 * result + green.contentHashCode()
        result = 31 * result + blue.contentHashCode()
        result = 31 * result + luma.contentHashCode()
        return result
    }
}

data class SensorLevelState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val deviceRotationDegrees: Int = 0,
    val isLevel: Boolean = false
)

data class FocusPointUi(
    val normalizedX: Float,
    val normalizedY: Float,
    val isLocked: Boolean,
    val timestampMs: Long
)

data class MeteringPointUi(
    val normalizedX: Float,
    val normalizedY: Float,
    val isLocked: Boolean,
    val timestampMs: Long
)

data class CaptureTelemetry(
    val iso: Int = 100,
    val exposureTimeNs: Long = 16_666_666L,
    val aperture: Float = 1.8f,
    val focalLengthMm: Float = 24f,
    val focusState: String = "AF-C",
    val isStabilized: Boolean = false
)

data class CustomCameraBank(
    val slotIndex: Int,
    val name: String,
    val isSaved: Boolean = false,
    val settings: ProSettings = ProSettings(),
    val presetId: String = "magic_hdr",
    val adjustments: ImageAdjustments = FilterCatalog.presets.first().defaultAdjustments
)

data class CapturedPhoto(
    val uriString: String,
    val displayName: String,
    val timestampMs: Long,
    val width: Int,
    val height: Int,
    val presetId: String,
    val exifSummary: String,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L
)

data class CubeLutData(
    val id: String,
    val name: String,
    val size: Int,
    val rgbaBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CubeLutData) return false
        return id == other.id && name == other.name && size == other.size && rgbaBytes.contentEquals(other.rgbaBytes)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + size
        result = 31 * result + rgbaBytes.contentHashCode()
        return result
    }
}

data class UserFilmRecipe(
    val id: String,
    val name: String,
    val basePresetId: String,
    val adjustments: ImageAdjustments,
    val createdAtMs: Long
)

data class CaptureRequestSpec(
    val mode: CaptureMode,
    val settings: ProSettings,
    val preset: FilterPreset,
    val adjustments: ImageAdjustments,
    val rotationDegrees: Int,
    val burstCount: Int,
    val longExposureStyle: LongExposureStyle = settings.longExposureStyle,
    val aebEvStep: Int = settings.aebEvStep
)

/**
 * Raw frames and hardware metadata produced by Camera2Controller before computational stacking
 * and full-resolution GPU filter rendering.
 */
data class CapturedFrameBundle(
    val frames: List<android.graphics.Bitmap>,
    val dngBytes: ByteArray? = null,
    val iso: Int,
    val exposureTimeNs: Long,
    val focalLengthMm: Float,
    val aperture: Float,
    val rotationDegrees: Int,
    val isFrontFacing: Boolean
)

