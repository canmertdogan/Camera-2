package com.camera20.pro.domain.model

/**
 * Logical lens classification derived from Camera2 focal length and facing direction.
 */
enum class LensType {
    ULTRA_WIDE,
    WIDE,
    TELEPHOTO,
    MACRO,
    FRONT,
    EXTERNAL
}

/**
 * Hardware capability level reported by CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL.
 */
enum class HardwareLevel {
    LEGACY,
    LIMITED,
    FULL,
    LEVEL_3,
    EXTERNAL
}

/**
 * Lightweight immutable 2D dimension model independent of android.util.Size for pure unit testing.
 */
data class Size2D(
    val width: Int,
    val height: Int
) {
    val megapixels: Float
        get() = (width.toLong() * height.toLong()) / 1_000_000f

    val aspectRatio: Float
        get() = if (height == 0) 0f else width.toFloat() / height.toFloat()
}

/**
 * Complete hardware capability descriptor for a single camera lens/sensor on the device.
 */
data class LensInfo(
    val cameraId: String,
    val lensType: LensType,
    val displayLabel: String,
    val focalLengthMm: Float,
    val equivalent35mm: Int,
    val aperture: Float,
    val sensorOrientation: Int,
    val isFrontFacing: Boolean,
    val isoRange: IntRange,
    val exposureTimeRangeNs: LongRange,
    val exposureCompensationRange: IntRange,
    val exposureCompensationStep: Float,
    val minFocusDistanceDiopters: Float,
    val hasFlash: Boolean,
    val supportsRaw: Boolean,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val hardwareLevel: HardwareLevel,
    val maxZoom: Float,
    val previewSizes: List<Size2D>,
    val captureSizes: List<Size2D>,
    val activeArrayWidth: Int,
    val activeArrayHeight: Int,
    val supportsOis: Boolean = false,
    val deviceTuningTag: String? = null
) {
    val supportsManualFocus: Boolean
        get() = minFocusDistanceDiopters > 0f

    val maxMegapixels: Float
        get() = captureSizes.maxOfOrNull { it.megapixels } ?: 0f

    val supportsHighResMode: Boolean
        get() = maxMegapixels >= 40f

    val supportsInSensor2xZoom: Boolean
        get() = !isFrontFacing && lensType == LensType.WIDE && (supportsHighResMode || maxZoom >= 2.0f)
}
