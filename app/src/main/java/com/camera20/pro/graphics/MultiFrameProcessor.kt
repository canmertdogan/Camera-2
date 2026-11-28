package com.camera20.pro.graphics

import android.graphics.Bitmap
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.LongExposureStyle
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class AlignmentOffset(
    val dx: Int,
    val dy: Int
)

internal data class SuperResBufferResult(
    val pixels: IntArray,
    val width: Int,
    val height: Int
)

/**
 * Pure-Kotlin computational alignment and temporal/exposure fusion engine operating on
 * packed ARGB_8888 [IntArray] pixel buffers so all math can be unit-tested on the JVM.
 */
internal object BurstFusionEngine {

    const val DEFAULT_SEARCH_RADIUS = 12

    fun extractLumaPatch(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        patchX: Int,
        patchY: Int,
        patchW: Int,
        patchH: Int
    ): IntArray {
        val luma = IntArray(patchW * patchH)
        var dst = 0
        for (py in 0 until patchH) {
            val rowOffset = (patchY + py) * width + patchX
            for (px in 0 until patchW) {
                val c = argbPixels[rowOffset + px]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                luma[dst++] = (2126 * r + 7152 * g + 722 * b) / 10_000
            }
        }
        return luma
    }

    fun argbToLuma(argbPixels: IntArray, outLuma: IntArray) {
        for (i in argbPixels.indices) {
            val c = argbPixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            outLuma[i] = (2126 * r + 7152 * g + 722 * b) / 10_000
        }
    }

    /**
     * Scales [targetLuma] mean brightness toward [refLuma] so AEB exposure brackets (-EV/0/+EV)
     * align on scene edges rather than global exposure offsets.
     */
    fun normalizePatchLumaToReference(refLuma: IntArray, targetLuma: IntArray): IntArray {
        var sumRef = 0L
        var sumTgt = 0L
        for (i in refLuma.indices) {
            sumRef += refLuma[i]
            sumTgt += targetLuma[i]
        }
        val scale = (sumRef.toDouble() / sumTgt.coerceAtLeast(1L).toDouble())
            .toFloat()
            .coerceIn(0.15f, 6.0f)
        return IntArray(targetLuma.size) { i ->
            (targetLuma[i] * scale + 0.5f).toInt().coerceIn(0, 255)
        }
    }

    /**
     * Finds translational (dx, dy) within [+-searchRadius] minimizing SAD between [refLuma] and
     * [targetLuma] using a fast two-stage coarse-to-fine block search.
     */
    fun estimateTranslation(
        refLuma: IntArray,
        targetLuma: IntArray,
        patchW: Int,
        patchH: Int,
        searchRadius: Int = DEFAULT_SEARCH_RADIUS
    ): AlignmentOffset {
        if (patchW <= 4 || patchH <= 4) return AlignmentOffset(0, 0)
        val radius = min(searchRadius, min(patchW, patchH) / 4).coerceAtLeast(0)
        if (radius == 0) return AlignmentOffset(0, 0)

        val xStart = radius
        val xEnd = patchW - radius
        val yStart = radius
        val yEnd = patchH - radius

        fun sadForOffset(dx: Int, dy: Int, stride: Int): Long {
            var sad = 0L
            var y = yStart
            while (y < yEnd) {
                val refRow = y * patchW
                val tgtRow = (y + dy) * patchW + dx
                var x = xStart
                while (x < xEnd) {
                    sad += abs(refLuma[refRow + x] - targetLuma[tgtRow + x])
                    x += stride
                }
                y += stride
            }
            return sad
        }

        // Coarse pass (step = 2)
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val coarseStride = if (patchW >= 96 && patchH >= 96) 2 else 1

        var dy = -radius
        while (dy <= radius) {
            var dx = -radius
            while (dx <= radius) {
                val sad = sadForOffset(dx, dy, coarseStride)
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
                dx += 2
            }
            dy += 2
        }

        // Fine refinement around best coarse offset
        val fineMinDx = max(-radius, bestDx - 2)
        val fineMaxDx = min(radius, bestDx + 2)
        val fineMinDy = max(-radius, bestDy - 2)
        val fineMaxDy = min(radius, bestDy + 2)

        bestSad = Long.MAX_VALUE
        for (fdy in fineMinDy..fineMaxDy) {
            for (fdx in fineMinDx..fineMaxDx) {
                val sad = sadForOffset(fdx, fdy, 1)
                if (sad < bestSad || (sad == bestSad && abs(fdx) + abs(fdy) < abs(bestDx) + abs(bestDy))) {
                    bestSad = sad
                    bestDx = fdx
                    bestDy = fdy
                }
            }
        }
        return AlignmentOffset(bestDx, bestDy)
    }

    /**
     * Pure-Kotlin full-buffer fusion helper suitable for unit testing without Android Bitmap.
     */
    fun fusePixelBuffers(
        frames: List<IntArray>,
        width: Int,
        height: Int,
        mode: CaptureMode,
        longExposureStyle: LongExposureStyle = LongExposureStyle.LIGHT_TRAILS
    ): IntArray {
        require(frames.isNotEmpty()) { "frames must not be empty" }
        val pixelCount = width * height
        if (frames.size == 1) {
            return frames[0].copyOf()
        }

        val offsets = if (mode == CaptureMode.LONG_EXP) {
            Array(frames.size) { AlignmentOffset(0, 0) }
        } else {
            val patchW = min(width, 192)
            val patchH = min(height, 192)
            val patchX = (width - patchW) / 2
            val patchY = (height - patchH) / 2

            val refPatchLuma = extractLumaPatch(frames[0], width, height, patchX, patchY, patchW, patchH)
            Array(frames.size) { index ->
                if (index == 0) {
                    AlignmentOffset(0, 0)
                } else {
                    val rawTgtPatch = extractLumaPatch(frames[index], width, height, patchX, patchY, patchW, patchH)
                    val tgtPatch = if (mode == CaptureMode.AEB) {
                        normalizePatchLumaToReference(refPatchLuma, rawTgtPatch)
                    } else {
                        rawTgtPatch
                    }
                    estimateTranslation(refPatchLuma, tgtPatch, patchW, patchH)
                }
            }
        }

        val sumR = FloatArray(pixelCount)
        val sumG = FloatArray(pixelCount)
        val sumB = FloatArray(pixelCount)
        val sumW = FloatArray(pixelCount)
        val trackLightTrails = mode == CaptureMode.LONG_EXP && longExposureStyle == LongExposureStyle.LIGHT_TRAILS
        val peakLuma = if (trackLightTrails) FloatArray(pixelCount) else null
        val peakPixel = if (trackLightTrails) IntArray(pixelCount) else null

        initAccumulationFromReference(
            refStrip = frames[0],
            width = width,
            stripRows = height,
            mode = mode,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            sumW = sumW,
            peakLuma = peakLuma,
            peakPixel = peakPixel
        )

        for (k in 1 until frames.size) {
            accumulateAlignedStrip(
                refStrip = frames[0],
                altStrip = frames[k],
                width = width,
                stripRows = height,
                globalYStart = 0,
                altStripStartY = 0,
                altStripRows = height,
                totalHeight = height,
                dx = offsets[k].dx,
                dy = offsets[k].dy,
                mode = mode,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW,
                peakLuma = peakLuma,
                peakPixel = peakPixel
            )
        }

        val output = IntArray(pixelCount)
        normalizeAccumulatedStrip(
            refStrip = frames[0],
            outStrip = output,
            count = pixelCount,
            mode = mode,
            longExposureStyle = longExposureStyle,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            sumW = sumW,
            peakLuma = peakLuma,
            peakPixel = peakPixel
        )
        return output
    }

    fun initAccumulationFromReference(
        refStrip: IntArray,
        width: Int,
        stripRows: Int,
        mode: CaptureMode,
        sumR: FloatArray,
        sumG: FloatArray,
        sumB: FloatArray,
        sumW: FloatArray,
        peakLuma: FloatArray? = null,
        peakPixel: IntArray? = null
    ) {
        for (y in 0 until stripRows) {
            val rowBase = y * width
            for (x in 0 until width) {
                val i = rowBase + x
                val c = refStrip[i]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val w = when (mode) {
                    CaptureMode.AEB -> computeAebMertensWeight(refStrip, x, y, width, stripRows)
                    CaptureMode.LONG_EXP -> 1.0f
                    else -> computeMertensWeight(r, g, b, mode)
                }
                sumR[i] = r * w
                sumG[i] = g * w
                sumB[i] = b * w
                sumW[i] = w
                if (peakLuma != null && peakPixel != null) {
                    peakLuma[i] = pixelLuma01(c)
                    peakPixel[i] = c
                }
            }
        }
    }

    fun accumulateAlignedStrip(
        refStrip: IntArray,
        altStrip: IntArray,
        width: Int,
        stripRows: Int,
        globalYStart: Int,
        altStripStartY: Int,
        altStripRows: Int,
        totalHeight: Int,
        dx: Int,
        dy: Int,
        mode: CaptureMode,
        sumR: FloatArray,
        sumG: FloatArray,
        sumB: FloatArray,
        sumW: FloatArray,
        peakLuma: FloatArray? = null,
        peakPixel: IntArray? = null
    ) {
        val ghostCutoff = if (mode == CaptureMode.NIGHT) 125 else 85
        val sigma = if (mode == CaptureMode.NIGHT) 46f else 32f
        val invTwoSigmaSq = 1f / (2f * sigma * sigma)
        val maxX = width - 1
        val maxY = totalHeight - 1
        val maxAltRow = altStripRows - 1

        for (localY in 0 until stripRows) {
            val globalSrcY = (globalYStart + localY + dy).coerceIn(0, maxY)
            val altLocalY = (globalSrcY - altStripStartY).coerceIn(0, maxAltRow)
            val refRowBase = localY * width
            val altRowBase = altLocalY * width

            for (x in 0 until width) {
                val idx = refRowBase + x
                val srcX = (x + dx).coerceIn(0, maxX)
                val altC = altStrip[altRowBase + srcX]
                val rk = (altC ushr 16) and 0xFF
                val gk = (altC ushr 8) and 0xFF
                val bk = altC and 0xFF

                when (mode) {
                    CaptureMode.AEB -> {
                        val w = computeAebMertensWeight(altStrip, srcX, altLocalY, width, altStripRows)
                        sumR[idx] += rk * w
                        sumG[idx] += gk * w
                        sumB[idx] += bk * w
                        sumW[idx] += w
                    }
                    CaptureMode.LONG_EXP -> {
                        sumR[idx] += rk
                        sumG[idx] += gk
                        sumB[idx] += bk
                        sumW[idx] += 1.0f
                        if (peakLuma != null && peakPixel != null) {
                            val frameLuma = pixelLuma01(altC)
                            if (frameLuma > peakLuma[idx]) {
                                peakLuma[idx] = frameLuma
                                peakPixel[idx] = altC
                            }
                        }
                    }
                    else -> {
                        val refC = refStrip[idx]
                        val r0 = (refC ushr 16) and 0xFF
                        val g0 = (refC ushr 8) and 0xFF
                        val b0 = refC and 0xFF

                        val diff = abs(rk - r0) + abs(gk - g0) + abs(bk - b0)
                        if (diff <= ghostCutoff) {
                            val temporalW = exp(-(diff * diff) * invTwoSigmaSq)
                            val mertensW = computeMertensWeight(rk, gk, bk, mode)
                            val w = temporalW * mertensW
                            sumR[idx] += rk * w
                            sumG[idx] += gk * w
                            sumB[idx] += bk * w
                            sumW[idx] += w
                        }
                    }
                }
            }
        }
    }

    fun normalizeAccumulatedStrip(
        refStrip: IntArray,
        outStrip: IntArray,
        count: Int,
        mode: CaptureMode,
        longExposureStyle: LongExposureStyle,
        sumR: FloatArray,
        sumG: FloatArray,
        sumB: FloatArray,
        sumW: FloatArray,
        peakLuma: FloatArray? = null,
        peakPixel: IntArray? = null
    ) {
        val applyLightTrails = mode == CaptureMode.LONG_EXP &&
            longExposureStyle == LongExposureStyle.LIGHT_TRAILS &&
            peakLuma != null &&
            peakPixel != null
        val activePeakLuma = if (applyLightTrails) peakLuma else null
        val activePeakPixel = if (applyLightTrails) peakPixel else null

        for (i in 0 until count) {
            val w = sumW[i]
            if (w <= 1e-5f) {
                outStrip[i] = refStrip[i]
            } else {
                val invW = 1f / w
                val r = (sumR[i] * invW + 0.5f).toInt().coerceIn(0, 255)
                val g = (sumG[i] * invW + 0.5f).toInt().coerceIn(0, 255)
                val b = (sumB[i] * invW + 0.5f).toInt().coerceIn(0, 255)
                if (activePeakLuma != null && activePeakPixel != null) {
                    val avgLuma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
                    if (activePeakLuma[i] > avgLuma + 0.08f) {
                        outStrip[i] = activePeakPixel[i]
                        continue
                    }
                }
                val a = (refStrip[i] ushr 24) and 0xFF
                outStrip[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun pixelLuma01(argb: Int): Float {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
    }

    private fun computeAebMertensWeight(
        strip: IntArray,
        x: Int,
        y: Int,
        width: Int,
        rows: Int
    ): Float {
        val luma = pixelLuma01(strip[y * width + x])
        val centered = luma - 0.5f
        val wellExposed = exp(-(centered * centered) / (2f * 0.22f * 0.22f))

        val lL = pixelLuma01(strip[y * width + max(0, x - 1)])
        val lR = pixelLuma01(strip[y * width + min(width - 1, x + 1)])
        val lU = pixelLuma01(strip[max(0, y - 1) * width + x])
        val lD = pixelLuma01(strip[min(rows - 1, y + 1) * width + x])
        val localContrast = abs(luma - (lL + lR + lU + lD) * 0.25f)

        return (wellExposed * (1.0f + 2.0f * localContrast) + 0.25f * localContrast).coerceAtLeast(1e-4f)
    }

    private fun computeMertensWeight(r: Int, g: Int, b: Int, mode: CaptureMode): Float {
        if (mode != CaptureMode.AUTO_PLUS && mode != CaptureMode.NIGHT) {
            return 1.0f
        }
        val luma = ((2126 * r + 7152 * g + 722 * b) / 10_000) / 255f
        val centered = luma - 0.5f
        val wellExposed = exp(-(centered * centered) / (2f * 0.25f * 0.25f)).coerceAtLeast(0.10f)
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val saturation = (maxC - minC) / 255f
        return when (mode) {
            CaptureMode.NIGHT -> {
                val highlightPenalty = if (luma > 0.94f) 0.55f else 1.0f
                (wellExposed + 0.10f * saturation) * highlightPenalty
            }
            else -> wellExposed + 0.14f * saturation
        }
    }

    fun chooseSuperResScale(width: Int, height: Int): Float =
        if (width * height <= 3_200_000) 2.0f else 1.5f

    /**
     * Bilinearly upscales a sub-rectangle `[dstXStart, dstXStart + dstRectW) x [dstYStart, dstYStart + dstRectH)`
     * from a source strip starting at [srcStripStartY] (with [srcStripRows] rows of width [srcTotalW]).
     */
    fun bilinearUpscaleRect(
        srcStrip: IntArray,
        srcTotalW: Int,
        srcTotalH: Int,
        srcStripStartY: Int,
        srcStripRows: Int,
        dstTotalW: Int,
        dstTotalH: Int,
        dstXStart: Int,
        dstYStart: Int,
        dstRectW: Int,
        dstRectH: Int,
        outRect: IntArray
    ) {
        val maxSrcX = srcTotalW - 1
        val maxSrcY = srcTotalH - 1
        val maxStripRow = srcStripRows - 1
        val scaleX = srcTotalW.toFloat() / dstTotalW.toFloat()
        val scaleY = srcTotalH.toFloat() / dstTotalH.toFloat()

        // Precompute X interpolation indices & weights for the rectangle width
        val x0Arr = IntArray(dstRectW)
        val x1Arr = IntArray(dstRectW)
        val wxArr = FloatArray(dstRectW)
        for (lx in 0 until dstRectW) {
            val gx = dstXStart + lx
            val fx = ((gx + 0.5f) * scaleX - 0.5f).coerceIn(0f, maxSrcX.toFloat())
            val x0 = floor(fx).toInt().coerceIn(0, maxSrcX)
            x0Arr[lx] = x0
            x1Arr[lx] = min(x0 + 1, maxSrcX)
            wxArr[lx] = fx - x0
        }

        for (ly in 0 until dstRectH) {
            val gy = dstYStart + ly
            val fy = ((gy + 0.5f) * scaleY - 0.5f).coerceIn(0f, maxSrcY.toFloat())
            val y0 = floor(fy).toInt().coerceIn(0, maxSrcY)
            val y1 = min(y0 + 1, maxSrcY)
            val wy = fy - y0
            val oneMinusWy = 1f - wy

            val row0 = (y0 - srcStripStartY).coerceIn(0, maxStripRow) * srcTotalW
            val row1 = (y1 - srcStripStartY).coerceIn(0, maxStripRow) * srcTotalW
            val outRow = ly * dstRectW

            for (lx in 0 until dstRectW) {
                val x0 = x0Arr[lx]
                val x1 = x1Arr[lx]
                val wx = wxArr[lx]
                val oneMinusWx = 1f - wx

                val c00 = srcStrip[row0 + x0]
                val c10 = srcStrip[row0 + x1]
                val c01 = srcStrip[row1 + x0]
                val c11 = srcStrip[row1 + x1]

                val w00 = oneMinusWx * oneMinusWy
                val w10 = wx * oneMinusWy
                val w01 = oneMinusWx * wy
                val w11 = wx * wy

                val r = (((c00 ushr 16) and 0xFF) * w00 + ((c10 ushr 16) and 0xFF) * w10 +
                    ((c01 ushr 16) and 0xFF) * w01 + ((c11 ushr 16) and 0xFF) * w11 + 0.5f)
                    .toInt().coerceIn(0, 255)
                val g = (((c00 ushr 8) and 0xFF) * w00 + ((c10 ushr 8) and 0xFF) * w10 +
                    ((c01 ushr 8) and 0xFF) * w01 + ((c11 ushr 8) and 0xFF) * w11 + 0.5f)
                    .toInt().coerceIn(0, 255)
                val b = ((c00 and 0xFF) * w00 + (c10 and 0xFF) * w10 +
                    (c01 and 0xFF) * w01 + (c11 and 0xFF) * w11 + 0.5f)
                    .toInt().coerceIn(0, 255)
                val a = (((c00 ushr 24) and 0xFF) * w00 + ((c10 ushr 24) and 0xFF) * w10 +
                    ((c01 ushr 24) and 0xFF) * w01 + ((c11 ushr 24) and 0xFF) * w11 + 0.5f)
                    .toInt().coerceIn(0, 255)

                outRect[outRow + lx] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /**
     * Applies a gentle detail-preserving 3x3 unsharp mask over `[outStartRow, outStartRow + outRows)`
     * within [srcStrip] (which has [totalRows] rows of width [width]).
     */
    fun applyDetailUnsharpStrip(
        srcStrip: IntArray,
        width: Int,
        totalRows: Int,
        outStartRow: Int,
        outRows: Int,
        outStrip: IntArray,
        amount: Float = 0.36f,
        threshold: Float = 3.5f
    ) {
        val maxX = width - 1
        val maxY = totalRows - 1

        fun lumaAt(x: Int, y: Int): Float {
            val c = srcStrip[y * width + x]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            return 0.2126f * r + 0.7152f * g + 0.0722f * b
        }

        for (ly in 0 until outRows) {
            val y = (outStartRow + ly).coerceIn(0, maxY)
            val yU = max(0, y - 1)
            val yD = min(maxY, y + 1)
            val srcRow = y * width
            val dstRow = ly * width

            for (x in 0 until width) {
                val xL = max(0, x - 1)
                val xR = min(maxX, x + 1)

                val c = srcStrip[srcRow + x]
                val lC = lumaAt(x, y)
                val lBlur = (
                    4f * lC +
                        2f * (lumaAt(x, yU) + lumaAt(x, yD) + lumaAt(xL, y) + lumaAt(xR, y)) +
                        (lumaAt(xL, yU) + lumaAt(xR, yU) + lumaAt(xL, yD) + lumaAt(xR, yD))
                    ) * (1f / 16f)

                val detail = lC - lBlur
                val absDetail = abs(detail)
                if (absDetail <= threshold) {
                    outStrip[dstRow + x] = c
                } else {
                    val softMask = ((absDetail - threshold) / 12f).coerceIn(0f, 1f)
                    val delta = (detail * amount * softMask).coerceIn(-24f, 24f)
                    val a = (c ushr 24) and 0xFF
                    val r = (((c ushr 16) and 0xFF) + delta + 0.5f).toInt().coerceIn(0, 255)
                    val g = (((c ushr 8) and 0xFF) + delta + 0.5f).toInt().coerceIn(0, 255)
                    val b = ((c and 0xFF) + delta + 0.5f).toInt().coerceIn(0, 255)
                    outStrip[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }

    /**
     * Pure-Kotlin MFSR Super-Resolution buffer fusion for unit testing and small buffers:
     * 1.5x-2x bilinear upscaling, +/-2px fine Drizzle temporal fusion, and detail-preserving unsharp pass.
     */
    fun fuseSuperResBuffers(
        frames: List<IntArray>,
        width: Int,
        height: Int,
        mode: CaptureMode = CaptureMode.AUTO_PLUS,
        scale: Float = chooseSuperResScale(width, height)
    ): SuperResBufferResult {
        require(frames.isNotEmpty()) { "frames must not be empty" }
        val dstW = (width * scale).roundToInt().coerceAtLeast(width + 1)
        val dstH = (height * scale).roundToInt().coerceAtLeast(height + 1)
        val dstCount = dstW * dstH

        // Coarse 1x alignment
        val patchW = min(width, 192)
        val patchH = min(height, 192)
        val patchX = (width - patchW) / 2
        val patchY = (height - patchH) / 2
        val refPatch = extractLumaPatch(frames[0], width, height, patchX, patchY, patchW, patchH)

        val coarseOffsets = Array(frames.size) { idx ->
            if (idx == 0) {
                AlignmentOffset(0, 0)
            } else {
                val rawTgt = extractLumaPatch(frames[idx], width, height, patchX, patchY, patchW, patchH)
                val tgt = if (mode == CaptureMode.AEB) normalizePatchLumaToReference(refPatch, rawTgt) else rawTgt
                estimateTranslation(refPatch, tgt, patchW, patchH)
            }
        }

        // Bilinearly upscale all frames
        val upscaledFrames = frames.map { src ->
            IntArray(dstCount).also { dst ->
                bilinearUpscaleRect(
                    srcStrip = src,
                    srcTotalW = width,
                    srcTotalH = height,
                    srcStripStartY = 0,
                    srcStripRows = height,
                    dstTotalW = dstW,
                    dstTotalH = dstH,
                    dstXStart = 0,
                    dstYStart = 0,
                    dstRectW = dstW,
                    dstRectH = dstH,
                    outRect = dst
                )
            }
        }

        // Fine +/-2px Drizzle alignment in upscaled space
        val upPatchW = min(dstW, 192)
        val upPatchH = min(dstH, 192)
        val upPatchX = (dstW - upPatchW) / 2
        val upPatchY = (dstH - upPatchH) / 2
        val upRefPatch = extractLumaPatch(upscaledFrames[0], dstW, dstH, upPatchX, upPatchY, upPatchW, upPatchH)

        val finalOffsets = Array(frames.size) { idx ->
            if (idx == 0) {
                AlignmentOffset(0, 0)
            } else {
                val cdx = (coarseOffsets[idx].dx * scale).roundToInt()
                val cdy = (coarseOffsets[idx].dy * scale).roundToInt()
                val shiftedX = (upPatchX + cdx).coerceIn(0, (dstW - upPatchW).coerceAtLeast(0))
                val shiftedY = (upPatchY + cdy).coerceIn(0, (dstH - upPatchH).coerceAtLeast(0))
                val rawUpTgt = extractLumaPatch(upscaledFrames[idx], dstW, dstH, shiftedX, shiftedY, upPatchW, upPatchH)
                val upTgt = if (mode == CaptureMode.AEB) normalizePatchLumaToReference(upRefPatch, rawUpTgt) else rawUpTgt
                val fine = estimateTranslation(upRefPatch, upTgt, upPatchW, upPatchH, searchRadius = 2)
                AlignmentOffset(cdx + fine.dx, cdy + fine.dy)
            }
        }

        val sumR = FloatArray(dstCount)
        val sumG = FloatArray(dstCount)
        val sumB = FloatArray(dstCount)
        val sumW = FloatArray(dstCount)

        initAccumulationFromReference(
            refStrip = upscaledFrames[0],
            width = dstW,
            stripRows = dstH,
            mode = mode,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            sumW = sumW
        )

        for (k in 1 until upscaledFrames.size) {
            accumulateAlignedStrip(
                refStrip = upscaledFrames[0],
                altStrip = upscaledFrames[k],
                width = dstW,
                stripRows = dstH,
                globalYStart = 0,
                altStripStartY = 0,
                altStripRows = dstH,
                totalHeight = dstH,
                dx = finalOffsets[k].dx,
                dy = finalOffsets[k].dy,
                mode = mode,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW
            )
        }

        val fused = IntArray(dstCount)
        normalizeAccumulatedStrip(
            refStrip = upscaledFrames[0],
            outStrip = fused,
            count = dstCount,
            mode = mode,
            longExposureStyle = LongExposureStyle.SILK_ND,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            sumW = sumW
        )

        val sharpened = IntArray(dstCount)
        applyDetailUnsharpStrip(
            srcStrip = fused,
            width = dstW,
            totalRows = dstH,
            outStartRow = 0,
            outRows = dstH,
            outStrip = sharpened
        )

        return SuperResBufferResult(pixels = sharpened, width = dstW, height = dstH)
    }
}

/**
 * Computational burst frame aligner & fuser.
 * Aligns handheld translational shake within +-12px via a center luminance patch, rejects moving
 * ghost pixels, and performs Mertens-inspired exposure/noise fusion (including AEB multi-exposure
 * HDR fusion and Long Exposure Silk ND / Light Trails) in strip memory to avoid OOM even on
 * high-megapixel phone sensors.
 */
class MultiFrameProcessor {

    fun fuseBurstFrames(
        frames: List<Bitmap>,
        mode: CaptureMode,
        longExposureStyle: LongExposureStyle = LongExposureStyle.LIGHT_TRAILS,
        superResZoom: Boolean = false
    ): Bitmap {
        require(frames.isNotEmpty()) { "Burst frame list must not be empty" }
        val ref = frames[0]
        if (frames.size == 1) {
            return ref.copy(Bitmap.Config.ARGB_8888, false)
        }

        val width = ref.width
        val height = ref.height
        val compatibleFrames = frames.filter { it.width == width && it.height == height }
        if (compatibleFrames.size <= 1) {
            return ref.copy(Bitmap.Config.ARGB_8888, false)
        }

        if (superResZoom && mode != CaptureMode.LONG_EXP) {
            return fuseSuperResBitmaps(compatibleFrames, width, height, mode)
        }

        val offsets = if (mode == CaptureMode.LONG_EXP) {
            Array(compatibleFrames.size) { AlignmentOffset(0, 0) }
        } else {
            estimateFrameOffsets(compatibleFrames, width, height, mode)
        }

        val stripHeight = (MAX_STRIP_PIXELS / width.coerceAtLeast(1)).coerceIn(32, 256)
        val maxStripPixels = width * stripHeight
        val refStrip = IntArray(maxStripPixels)
        val altStrip = IntArray(maxStripPixels)
        val outStrip = IntArray(maxStripPixels)
        val sumR = FloatArray(maxStripPixels)
        val sumG = FloatArray(maxStripPixels)
        val sumB = FloatArray(maxStripPixels)
        val sumW = FloatArray(maxStripPixels)
        val trackLightTrails = mode == CaptureMode.LONG_EXP && longExposureStyle == LongExposureStyle.LIGHT_TRAILS
        val peakLuma = if (trackLightTrails) FloatArray(maxStripPixels) else null
        val peakPixel = if (trackLightTrails) IntArray(maxStripPixels) else null

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        var y0 = 0
        while (y0 < height) {
            val rows = min(stripHeight, height - y0)
            val count = rows * width

            compatibleFrames[0].getPixels(refStrip, 0, width, 0, y0, width, rows)
            BurstFusionEngine.initAccumulationFromReference(
                refStrip = refStrip,
                width = width,
                stripRows = rows,
                mode = mode,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW,
                peakLuma = peakLuma,
                peakPixel = peakPixel
            )

            for (k in 1 until compatibleFrames.size) {
                val off = offsets[k]
                val srcYStart = (y0 + off.dy).coerceIn(0, height - 1)
                val srcYEnd = (y0 + rows - 1 + off.dy).coerceIn(0, height - 1)
                val srcRows = (srcYEnd - srcYStart + 1).coerceIn(1, rows)

                compatibleFrames[k].getPixels(altStrip, 0, width, 0, srcYStart, width, srcRows)
                BurstFusionEngine.accumulateAlignedStrip(
                    refStrip = refStrip,
                    altStrip = altStrip,
                    width = width,
                    stripRows = rows,
                    globalYStart = y0,
                    altStripStartY = srcYStart,
                    altStripRows = srcRows,
                    totalHeight = height,
                    dx = off.dx,
                    dy = off.dy,
                    mode = mode,
                    sumR = sumR,
                    sumG = sumG,
                    sumB = sumB,
                    sumW = sumW,
                    peakLuma = peakLuma,
                    peakPixel = peakPixel
                )
            }

            BurstFusionEngine.normalizeAccumulatedStrip(
                refStrip = refStrip,
                outStrip = outStrip,
                count = count,
                mode = mode,
                longExposureStyle = longExposureStyle,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW,
                peakLuma = peakLuma,
                peakPixel = peakPixel
            )
            result.setPixels(outStrip, 0, width, 0, y0, width, rows)
            y0 += rows
        }

        return result
    }

    private fun fuseSuperResBitmaps(
        frames: List<Bitmap>,
        width: Int,
        height: Int,
        mode: CaptureMode
    ): Bitmap {
        val scale = BurstFusionEngine.chooseSuperResScale(width, height)
        val dstW = (width * scale).roundToInt().coerceAtLeast(width + 1)
        val dstH = (height * scale).roundToInt().coerceAtLeast(height + 1)

        val coarseOffsets = estimateFrameOffsets(frames, width, height, mode)
        val fineOffsets = estimateSuperResFineOffsets(
            frames = frames,
            width = width,
            height = height,
            dstW = dstW,
            dstH = dstH,
            scale = scale,
            coarseOffsets = coarseOffsets,
            mode = mode
        )

        val stripHeight = (MAX_STRIP_PIXELS / dstW.coerceAtLeast(1)).coerceIn(32, 256)
        val maxFusedRows = stripHeight + 2
        val maxFusedPixels = dstW * maxFusedRows

        val upRefStrip = IntArray(maxFusedPixels)
        val upAltStrip = IntArray(maxFusedPixels)
        val fusedStrip = IntArray(maxFusedPixels)
        val sharpOutStrip = IntArray(dstW * stripHeight)
        val sumR = FloatArray(maxFusedPixels)
        val sumG = FloatArray(maxFusedPixels)
        val sumB = FloatArray(maxFusedPixels)
        val sumW = FloatArray(maxFusedPixels)

        val maxSrcRows = ((maxFusedRows / scale).roundToInt() + 6).coerceIn(4, height)
        val srcStrip = IntArray(width * maxSrcRows)

        val result = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)

        var y0 = 0
        while (y0 < dstH) {
            val outRows = min(stripHeight, dstH - y0)
            val haloTop = if (y0 > 0) 1 else 0
            val haloBot = if (y0 + outRows < dstH) 1 else 0
            val workY0 = y0 - haloTop
            val workRows = outRows + haloTop + haloBot
            val workCount = workRows * dstW

            // Upscale reference strip
            val refSrcY0 = floor(((workY0 + 0.5f) * height / dstH - 0.5f)).toInt().coerceIn(0, height - 1)
            val refSrcY1 = floor(((workY0 + workRows - 1 + 0.5f) * height / dstH - 0.5f)).toInt()
                .plus(1).coerceIn(refSrcY0, height - 1)
            val refSrcRows = (refSrcY1 - refSrcY0 + 1).coerceIn(1, maxSrcRows)
            frames[0].getPixels(srcStrip, 0, width, 0, refSrcY0, width, refSrcRows)
            BurstFusionEngine.bilinearUpscaleRect(
                srcStrip = srcStrip,
                srcTotalW = width,
                srcTotalH = height,
                srcStripStartY = refSrcY0,
                srcStripRows = refSrcRows,
                dstTotalW = dstW,
                dstTotalH = dstH,
                dstXStart = 0,
                dstYStart = workY0,
                dstRectW = dstW,
                dstRectH = workRows,
                outRect = upRefStrip
            )

            BurstFusionEngine.initAccumulationFromReference(
                refStrip = upRefStrip,
                width = dstW,
                stripRows = workRows,
                mode = mode,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW
            )

            for (k in 1 until frames.size) {
                val off = fineOffsets[k]
                val altDstYStart = (workY0 + off.dy).coerceIn(0, dstH - 1)
                val altDstYEnd = (workY0 + workRows - 1 + off.dy).coerceIn(0, dstH - 1)
                val altDstRows = (altDstYEnd - altDstYStart + 1).coerceIn(1, workRows)

                val altSrcY0 = floor(((altDstYStart + 0.5f) * height / dstH - 0.5f)).toInt().coerceIn(0, height - 1)
                val altSrcY1 = floor(((altDstYStart + altDstRows - 1 + 0.5f) * height / dstH - 0.5f)).toInt()
                    .plus(1).coerceIn(altSrcY0, height - 1)
                val altSrcRows = (altSrcY1 - altSrcY0 + 1).coerceIn(1, maxSrcRows)

                frames[k].getPixels(srcStrip, 0, width, 0, altSrcY0, width, altSrcRows)
                BurstFusionEngine.bilinearUpscaleRect(
                    srcStrip = srcStrip,
                    srcTotalW = width,
                    srcTotalH = height,
                    srcStripStartY = altSrcY0,
                    srcStripRows = altSrcRows,
                    dstTotalW = dstW,
                    dstTotalH = dstH,
                    dstXStart = 0,
                    dstYStart = altDstYStart,
                    dstRectW = dstW,
                    dstRectH = altDstRows,
                    outRect = upAltStrip
                )

                BurstFusionEngine.accumulateAlignedStrip(
                    refStrip = upRefStrip,
                    altStrip = upAltStrip,
                    width = dstW,
                    stripRows = workRows,
                    globalYStart = workY0,
                    altStripStartY = altDstYStart,
                    altStripRows = altDstRows,
                    totalHeight = dstH,
                    dx = off.dx,
                    dy = off.dy,
                    mode = mode,
                    sumR = sumR,
                    sumG = sumG,
                    sumB = sumB,
                    sumW = sumW
                )
            }

            BurstFusionEngine.normalizeAccumulatedStrip(
                refStrip = upRefStrip,
                outStrip = fusedStrip,
                count = workCount,
                mode = mode,
                longExposureStyle = LongExposureStyle.SILK_ND,
                sumR = sumR,
                sumG = sumG,
                sumB = sumB,
                sumW = sumW
            )

            BurstFusionEngine.applyDetailUnsharpStrip(
                srcStrip = fusedStrip,
                width = dstW,
                totalRows = workRows,
                outStartRow = haloTop,
                outRows = outRows,
                outStrip = sharpOutStrip
            )

            result.setPixels(sharpOutStrip, 0, dstW, 0, y0, dstW, outRows)
            y0 += outRows
        }

        return result
    }

    private fun estimateSuperResFineOffsets(
        frames: List<Bitmap>,
        width: Int,
        height: Int,
        dstW: Int,
        dstH: Int,
        scale: Float,
        coarseOffsets: Array<AlignmentOffset>,
        mode: CaptureMode
    ): Array<AlignmentOffset> {
        val upPatchW = min(dstW, 192)
        val upPatchH = min(dstH, 192)
        val upPatchX = (dstW - upPatchW) / 2
        val upPatchY = (dstH - upPatchH) / 2

        fun extractUpscaledCenterLuma(bitmap: Bitmap, dstX: Int, dstY: Int): IntArray {
            val srcY0 = floor(((dstY + 0.5f) * height / dstH - 0.5f)).toInt().coerceIn(0, height - 1)
            val srcY1 = floor(((dstY + upPatchH - 1 + 0.5f) * height / dstH - 0.5f)).toInt()
                .plus(1).coerceIn(srcY0, height - 1)
            val srcRows = (srcY1 - srcY0 + 1).coerceIn(1, height)
            val srcStrip = IntArray(width * srcRows)
            bitmap.getPixels(srcStrip, 0, width, 0, srcY0, width, srcRows)

            val upPatch = IntArray(upPatchW * upPatchH)
            BurstFusionEngine.bilinearUpscaleRect(
                srcStrip = srcStrip,
                srcTotalW = width,
                srcTotalH = height,
                srcStripStartY = srcY0,
                srcStripRows = srcRows,
                dstTotalW = dstW,
                dstTotalH = dstH,
                dstXStart = dstX,
                dstYStart = dstY,
                dstRectW = upPatchW,
                dstRectH = upPatchH,
                outRect = upPatch
            )
            val luma = IntArray(upPatchW * upPatchH)
            BurstFusionEngine.argbToLuma(upPatch, luma)
            return luma
        }

        val refUpLuma = extractUpscaledCenterLuma(frames[0], upPatchX, upPatchY)

        return Array(frames.size) { idx ->
            if (idx == 0) {
                AlignmentOffset(0, 0)
            } else {
                val cdx = (coarseOffsets[idx].dx * scale).roundToInt()
                val cdy = (coarseOffsets[idx].dy * scale).roundToInt()
                val shiftedX = (upPatchX + cdx).coerceIn(0, (dstW - upPatchW).coerceAtLeast(0))
                val shiftedY = (upPatchY + cdy).coerceIn(0, (dstH - upPatchH).coerceAtLeast(0))
                val rawUpTgt = extractUpscaledCenterLuma(frames[idx], shiftedX, shiftedY)
                val upTgt = if (mode == CaptureMode.AEB) {
                    BurstFusionEngine.normalizePatchLumaToReference(refUpLuma, rawUpTgt)
                } else {
                    rawUpTgt
                }
                val fine = BurstFusionEngine.estimateTranslation(
                    refLuma = refUpLuma,
                    targetLuma = upTgt,
                    patchW = upPatchW,
                    patchH = upPatchH,
                    searchRadius = 2
                )
                AlignmentOffset(cdx + fine.dx, cdy + fine.dy)
            }
        }
    }

    private fun estimateFrameOffsets(
        frames: List<Bitmap>,
        width: Int,
        height: Int,
        mode: CaptureMode
    ): Array<AlignmentOffset> {
        val patchW = min(width, 192)
        val patchH = min(height, 192)
        val patchX = (width - patchW) / 2
        val patchY = (height - patchH) / 2

        val tmpPixels = IntArray(patchW * patchH)
        val refLuma = IntArray(patchW * patchH)
        frames[0].getPixels(tmpPixels, 0, patchW, patchX, patchY, patchW, patchH)
        BurstFusionEngine.argbToLuma(tmpPixels, refLuma)

        val tgtLuma = IntArray(patchW * patchH)
        return Array(frames.size) { index ->
            if (index == 0) {
                AlignmentOffset(0, 0)
            } else {
                frames[index].getPixels(tmpPixels, 0, patchW, patchX, patchY, patchW, patchH)
                BurstFusionEngine.argbToLuma(tmpPixels, tgtLuma)
                val alignedPatch = if (mode == CaptureMode.AEB) {
                    BurstFusionEngine.normalizePatchLumaToReference(refLuma, tgtLuma)
                } else {
                    tgtLuma
                }
                BurstFusionEngine.estimateTranslation(refLuma, alignedPatch, patchW, patchH)
            }
        }
    }

    companion object {
        private const val MAX_STRIP_PIXELS = 1_048_576
    }
}
