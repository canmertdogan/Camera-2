package com.camera20.pro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.HistogramViewMode
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import kotlin.math.roundToInt

/**
 * Compact translucent live cinema exposure monitor supporting 3 tappable modes:
 * - [HistogramViewMode.COMBINED]: RGB + Luminance waveform
 * - [HistogramViewMode.PARADE]: Stacked 3-lane Red / Green / Blue parade
 * - [HistogramViewMode.ZONES]: IRE shadow / midtone / highlight distribution bar + clipping %
 */
@Composable
fun HistogramView(
    histogram: HistogramData,
    mode: HistogramViewMode = HistogramViewMode.COMBINED,
    onCycleMode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val shadowClipped = histogram.clippingShadowRatio > 0.02f
    val highlightClipped = histogram.clippingHighlightRatio > 0.02f

    val modeHeader = when (mode) {
        HistogramViewMode.COMBINED -> "RGB · LUMA"
        HistogramViewMode.PARADE -> "RGB PARADE"
        HistogramViewMode.ZONES -> "IRE ZONES"
    }

    Column(
        modifier = modifier
            .width(132.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ProColors.GlassBackdrop)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(10.dp))
            .clickable { onCycleMode() }
            .padding(horizontal = 7.dp, vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (shadowClipped) ProColors.Cyan else ProColors.HairlineStrong)
            )
            Text(
                text = modeHeader,
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp, letterSpacing = 0.6.sp),
                color = ProColors.TextSecondary
            )
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (highlightClipped) ProColors.Crimson else ProColors.HairlineStrong)
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        when (mode) {
            HistogramViewMode.COMBINED -> CombinedWaveformCanvas(
                histogram = histogram,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            )
            HistogramViewMode.PARADE -> ParadeWaveformCanvas(
                histogram = histogram,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            )
            HistogramViewMode.ZONES -> IreZonesMonitor(
                histogram = histogram,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            )
        }
    }
}

@Composable
private fun CombinedWaveformCanvas(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val gridColor = Color(0x28FFFFFF)
        for (q in 1..3) {
            val gx = w * (q / 4f)
            drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 0.75f)
        }

        drawPath(buildLanePath(histogram.red, w, 0f, h, closeToBottom = true), Color(0x45EF4444))
        drawPath(buildLanePath(histogram.green, w, 0f, h, closeToBottom = true), Color(0x4510B981))
        drawPath(buildLanePath(histogram.blue, w, 0f, h, closeToBottom = true), Color(0x453B82F6))

        drawPath(
            path = buildLanePath(histogram.luma, w, 0f, h, closeToBottom = false),
            color = ProColors.TextPrimary.copy(alpha = 0.92f),
            style = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun ParadeWaveformCanvas(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val laneGap = 2.dp.toPx()
        val laneH = ((h - laneGap * 2f) / 3f).coerceAtLeast(1f)

        val lanes = listOf(
            Triple(histogram.red, 0f, Color(0xFFEF4444)),
            Triple(histogram.green, laneH + laneGap, Color(0xFF10B981)),
            Triple(histogram.blue, (laneH + laneGap) * 2f, Color(0xFF3B82F6))
        )

        lanes.forEachIndexed { idx, (bins, topY, color) ->
            if (idx > 0) {
                val sepY = topY - laneGap / 2f
                drawLine(Color(0x24FFFFFF), Offset(0f, sepY), Offset(w, sepY), strokeWidth = 0.6f)
            }
            drawPath(
                path = buildLanePath(bins, w, topY, laneH, closeToBottom = true),
                color = color.copy(alpha = 0.34f)
            )
            drawPath(
                path = buildLanePath(bins, w, topY, laneH, closeToBottom = false),
                color = color.copy(alpha = 0.95f),
                style = Stroke(width = 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun IreZonesMonitor(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    val luma = histogram.luma
    val totalBins = luma.size
    var shadowSum = 0f
    var midSum = 0f
    var highSum = 0f

    if (totalBins > 0) {
        val shadowEnd = (totalBins * 0.25f).toInt().coerceIn(1, totalBins)
        val highStart = (totalBins * 0.75f).toInt().coerceIn(shadowEnd, totalBins)
        for (i in 0 until shadowEnd) shadowSum += luma[i].coerceAtLeast(0f)
        for (i in shadowEnd until highStart) midSum += luma[i].coerceAtLeast(0f)
        for (i in highStart until totalBins) highSum += luma[i].coerceAtLeast(0f)
    }

    val total = (shadowSum + midSum + highSum).coerceAtLeast(0.0001f)
    val shadowFrac = (shadowSum / total).coerceIn(0f, 1f)
    val midFrac = (midSum / total).coerceIn(0f, 1f)
    val highFrac = (1f - shadowFrac - midFrac).coerceIn(0f, 1f)

    val shdClipPct = (histogram.clippingShadowRatio * 100f).coerceIn(0f, 99.9f).roundToInt()
    val hltClipPct = (histogram.clippingHighlightRatio * 100f).coerceIn(0f, 99.9f).roundToInt()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            val w = size.width
            val h = size.height
            val sw = w * shadowFrac
            val mw = w * midFrac
            val hw = (w - sw - mw).coerceAtLeast(0f)

            drawRoundRect(
                color = ProColors.SurfaceMuted,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(4f, 4f)
            )

            if (sw > 0.5f) {
                drawRect(Color(0xFF3B82F6), Offset(0f, 2f), Size(sw, h - 4f))
            }
            if (mw > 0.5f) {
                drawRect(ProColors.Emerald, Offset(sw, 2f), Size(mw, h - 4f))
            }
            if (hw > 0.5f) {
                drawRect(ProColors.AmberBright, Offset(sw + mw, 2f), Size(hw, h - 4f))
            }

            // IRE 25 / 50 / 75 zone dividers
            for (q in 1..3) {
                val x = w * (q / 4f)
                drawLine(Color(0x8809090B), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "S ${shdClipPct}%",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = if (histogram.clippingShadowRatio > 0.02f) ProColors.Cyan else ProColors.TextSecondary
            )
            Text(
                text = "${(midFrac * 100).roundToInt()}M",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = ProColors.Emerald
            )
            Text(
                text = "H ${hltClipPct}%",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = if (histogram.clippingHighlightRatio > 0.02f) ProColors.Crimson else ProColors.TextSecondary
            )
        }
    }
}

private fun buildLanePath(
    bins: FloatArray,
    width: Float,
    topY: Float,
    laneHeight: Float,
    closeToBottom: Boolean
): Path {
    val path = Path()
    if (bins.isEmpty()) return path
    val count = bins.size
    val stepX = width / (count - 1).coerceAtLeast(1)
    val bottomY = topY + laneHeight

    if (closeToBottom) {
        path.moveTo(0f, bottomY)
        path.lineTo(0f, bottomY - (bins[0].coerceIn(0f, 1f) * laneHeight))
    } else {
        path.moveTo(0f, bottomY - (bins[0].coerceIn(0f, 1f) * laneHeight))
    }

    for (i in 1 until count) {
        val x = i * stepX
        val y = bottomY - (bins[i].coerceIn(0f, 1f) * laneHeight)
        path.lineTo(x, y)
    }

    if (closeToBottom) {
        path.lineTo(width, bottomY)
        path.close()
    }
    return path
}
