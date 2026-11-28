package com.camera20.pro.camera

import android.graphics.Rect
import android.hardware.camera2.params.MeteringRectangle
import kotlin.math.roundToInt

/**
 * Pure coordinate transformation utilities between normalized preview UI coordinates,
 * Camera2 active sensor array coordinates, zoom crop regions, and JPEG EXIF orientations.
 */
object CoordinateMapper {

    internal data class IntBounds(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    ) {
        val right: Int get() = left + width
        val bottom: Int get() = top + height
    }

    /**
     * Maps a normalized tap point ([normX], [normY] in 0f..1f in portrait screen space)
     * into a Camera2 [MeteringRectangle] in [activeArray] coordinates, accounting for
     * [sensorOrientation], front-camera horizontal mirroring, and active [zoomRatio].
     */
    fun mapTapToMeteringRect(
        normX: Float,
        normY: Float,
        activeArray: Rect,
        sensorOrientation: Int,
        isFrontFacing: Boolean,
        zoomRatio: Float,
        regionFraction: Float = 0.12f
    ): MeteringRectangle {
        val bounds = computeMeteringBounds(
            normX = normX,
            normY = normY,
            activeLeft = activeArray.left,
            activeTop = activeArray.top,
            activeRight = activeArray.right,
            activeBottom = activeArray.bottom,
            sensorOrientation = sensorOrientation,
            isFrontFacing = isFrontFacing,
            zoomRatio = zoomRatio,
            regionFraction = regionFraction
        )
        return MeteringRectangle(
            bounds.left,
            bounds.top,
            bounds.width,
            bounds.height,
            MeteringRectangle.METERING_WEIGHT_MAX
        )
    }

    /**
     * Computes a centered [Rect] crop region inside [activeArray] for the given [zoomRatio].
     */
    fun computeZoomCropRegion(activeArray: Rect, zoomRatio: Float): Rect {
        val bounds = computeZoomCropBounds(
            activeLeft = activeArray.left,
            activeTop = activeArray.top,
            activeRight = activeArray.right,
            activeBottom = activeArray.bottom,
            zoomRatio = zoomRatio
        )
        return Rect(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    /**
     * Computes Camera2 JPEG_ORIENTATION in degrees (0, 90, 180, 270) given [sensorOrientation]
     * and quantized [deviceRotationDegrees] (counter-clockwise Surface.ROTATION_* degrees).
     */
    fun computeJpegOrientation(
        sensorOrientation: Int,
        deviceRotationDegrees: Int,
        isFrontFacing: Boolean
    ): Int {
        val sensorDeg = normalizeQuarterTurn(sensorOrientation)
        val deviceDeg = normalizeQuarterTurn(deviceRotationDegrees)
        return if (isFrontFacing) {
            (sensorDeg + deviceDeg) % 360
        } else {
            (sensorDeg - deviceDeg + 360) % 360
        }
    }

    internal fun computeMeteringBounds(
        normX: Float,
        normY: Float,
        activeLeft: Int,
        activeTop: Int,
        activeRight: Int,
        activeBottom: Int,
        sensorOrientation: Int,
        isFrontFacing: Boolean,
        zoomRatio: Float,
        regionFraction: Float = 0.12f
    ): IntBounds {
        val activeWidth = activeRight - activeLeft
        val activeHeight = activeBottom - activeTop
        if (activeWidth <= 0 || activeHeight <= 0) {
            return IntBounds(activeLeft, activeTop, 1, 1)
        }

        val clampedX = if (normX.isFinite()) normX.coerceIn(0f, 1f) else 0.5f
        val clampedY = if (normY.isFinite()) normY.coerceIn(0f, 1f) else 0.5f
        val effectiveX = if (isFrontFacing) 1f - clampedX else clampedX

        val sensorXNorm: Float
        val sensorYNorm: Float
        when (normalizeQuarterTurn(sensorOrientation)) {
            0 -> {
                sensorXNorm = effectiveX
                sensorYNorm = clampedY
            }
            90 -> {
                sensorXNorm = clampedY
                sensorYNorm = 1f - effectiveX
            }
            180 -> {
                sensorXNorm = 1f - effectiveX
                sensorYNorm = 1f - clampedY
            }
            else -> { // 270
                sensorXNorm = 1f - clampedY
                sensorYNorm = effectiveX
            }
        }

        val crop = computeZoomCropBounds(activeLeft, activeTop, activeRight, activeBottom, zoomRatio)
        val centerX = (crop.left + sensorXNorm * crop.width).roundToInt()
        val centerY = (crop.top + sensorYNorm * crop.height).roundToInt()

        val safeFraction = if (regionFraction.isFinite()) regionFraction.coerceIn(0.02f, 0.5f) else 0.12f
        val rectWidth = (crop.width * safeFraction).roundToInt().coerceIn(1, activeWidth)
        val rectHeight = (crop.height * safeFraction).roundToInt().coerceIn(1, activeHeight)

        val maxLeft = (activeRight - rectWidth).coerceAtLeast(activeLeft)
        val maxTop = (activeBottom - rectHeight).coerceAtLeast(activeTop)
        val left = (centerX - rectWidth / 2).coerceIn(activeLeft, maxLeft)
        val top = (centerY - rectHeight / 2).coerceIn(activeTop, maxTop)

        return IntBounds(left, top, rectWidth, rectHeight)
    }

    internal fun computeZoomCropBounds(
        activeLeft: Int,
        activeTop: Int,
        activeRight: Int,
        activeBottom: Int,
        zoomRatio: Float
    ): IntBounds {
        val width = activeRight - activeLeft
        val height = activeBottom - activeTop
        if (width <= 0 || height <= 0) {
            return IntBounds(activeLeft, activeTop, width.coerceAtLeast(0), height.coerceAtLeast(0))
        }

        val safeZoom = if (zoomRatio.isFinite()) zoomRatio.coerceAtLeast(1.0f) else 1.0f
        if (safeZoom <= 1.0f) {
            return IntBounds(activeLeft, activeTop, width, height)
        }

        val cropWidth = (width / safeZoom).roundToInt().coerceIn(1, width)
        val cropHeight = (height / safeZoom).roundToInt().coerceIn(1, height)

        val centerX = activeLeft + width / 2
        val centerY = activeTop + height / 2
        val left = (centerX - cropWidth / 2).coerceIn(activeLeft, activeRight - cropWidth)
        val top = (centerY - cropHeight / 2).coerceIn(activeTop, activeBottom - cropHeight)

        return IntBounds(left, top, cropWidth, cropHeight)
    }

    private fun normalizeQuarterTurn(degrees: Int): Int {
        val mod = ((degrees % 360) + 360) % 360
        return ((mod + 45) / 90 % 4) * 90
    }
}
