package com.camera20.pro.ui.components

import java.util.Locale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CinemaGuide
import com.camera20.pro.domain.model.FocusPointUi
import com.camera20.pro.domain.model.GridOverlay
import com.camera20.pro.domain.model.MeteringPointUi
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.SensorLevelState
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders the active aspect ratio crop mask and composition grid (3x3, Golden Ratio, 1:1, Crosshair).
 */
@Composable
fun ViewfinderGridOverlay(
    gridOverlay: GridOverlay,
    aspectRatio: AspectRatioOption,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val frameRect = computeAspectFrameRect(w, h, aspectRatio)

        // Mask outside chosen aspect ratio frame
        if (aspectRatio != AspectRatioOption.FULL) {
            val maskColor = Color(0x9909090B)
            if (frameRect.top > 0.5f) {
                drawRect(maskColor, Offset.Zero, Size(w, frameRect.top))
                drawRect(maskColor, Offset(0f, frameRect.bottom), Size(w, h - frameRect.bottom))
            }
            if (frameRect.left > 0.5f) {
                drawRect(maskColor, Offset(0f, frameRect.top), Size(frameRect.left, frameRect.height))
                drawRect(
                    maskColor,
                    Offset(frameRect.right, frameRect.top),
                    Size(w - frameRect.right, frameRect.height)
                )
            }
            drawRect(
                color = Color(0x40FFFFFF),
                topLeft = frameRect.topLeft,
                size = frameRect.size,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f)
            )
        }

        val lineColor = Color(0x4DFFFFFF)
        val stroke = 1f

        when (gridOverlay) {
            GridOverlay.NONE -> Unit
            GridOverlay.THIRDS -> {
                for (i in 1..2) {
                    val x = frameRect.left + frameRect.width * (i / 3f)
                    val y = frameRect.top + frameRect.height * (i / 3f)
                    drawLine(lineColor, Offset(x, frameRect.top), Offset(x, frameRect.bottom), stroke)
                    drawLine(lineColor, Offset(frameRect.left, y), Offset(frameRect.right, y), stroke)
                }
            }
            GridOverlay.GOLDEN -> {
                val ratios = floatArrayOf(0.382f, 0.618f)
                for (r in ratios) {
                    val x = frameRect.left + frameRect.width * r
                    val y = frameRect.top + frameRect.height * r
                    drawLine(lineColor, Offset(x, frameRect.top), Offset(x, frameRect.bottom), stroke)
                    drawLine(lineColor, Offset(frameRect.left, y), Offset(frameRect.right, y), stroke)
                }
            }
            GridOverlay.SQUARE -> {
                val side = min(frameRect.width, frameRect.height)
                val left = frameRect.center.x - side / 2f
                val top = frameRect.center.y - side / 2f
                drawRect(
                    color = Color(0x70FFFFFF),
                    topLeft = Offset(left, top),
                    size = Size(side, side),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                )
            }
            GridOverlay.CROSSHAIR -> {
                val cx = frameRect.center.x
                val cy = frameRect.center.y
                val arm = 22.dp.toPx()
                val gap = 6.dp.toPx()
                drawLine(lineColor, Offset(cx - arm, cy), Offset(cx - gap, cy), 1.5f)
                drawLine(lineColor, Offset(cx + gap, cy), Offset(cx + arm, cy), 1.5f)
                drawLine(lineColor, Offset(cx, cy - arm), Offset(cx, cy - gap), 1.5f)
                drawLine(lineColor, Offset(cx, cy + gap), Offset(cx, cy + arm), 1.5f)
            }
        }
    }
}

private fun computeAspectFrameRect(
    viewW: Float,
    viewH: Float,
    aspectRatio: AspectRatioOption
): Rect {
    if (aspectRatio == AspectRatioOption.FULL || aspectRatio.ratio <= 0f) {
        return Rect(0f, 0f, viewW, viewH)
    }
    // Viewfinder is portrait-oriented by default: convert landscape ratio (e.g. 4/3) to portrait (3/4)
    val isPortrait = viewH >= viewW
    val targetAspect = if (isPortrait && aspectRatio.ratio > 1f) {
        1f / aspectRatio.ratio
    } else {
        aspectRatio.ratio
    }
    val viewAspect = viewW / viewH
    return if (viewAspect > targetAspect) {
        val frameW = viewH * targetAspect
        val left = (viewW - frameW) / 2f
        Rect(left, 0f, left + frameW, viewH)
    } else {
        val frameH = viewW / targetAspect
        val top = (viewH - frameH) / 2f
        Rect(0f, top, viewW, top + frameH)
    }
}

/**
 * 2-Axis Electronic Horizon & Pitch Inclinometer:
 * - Upright shooting (`|pitch| < 60°`): rotating artificial horizon bar + vertical pitch line.
 * - Overhead flat-lay / zenith (`|pitch| >= 60°`): dual-crosshair bullseye bubble level.
 */
@Composable
fun HorizonLevelOverlay(
    levelState: SensorLevelState,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val smoothedRoll by animateFloatAsState(
        targetValue = levelState.rollDegrees,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "horizonRoll"
    )
    val smoothedPitch by animateFloatAsState(
        targetValue = levelState.pitchDegrees,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "horizonPitch"
    )

    val isFlatLayMode = abs(levelState.pitchDegrees) >= 60f
    val flatLayDeviation = (90f - abs(smoothedPitch)).coerceAtLeast(0f)
    val isFlatLayLevel = isFlatLayMode && abs(90f - abs(levelState.pitchDegrees)) <= 1.8f
    val isPitchLevelUpright = !isFlatLayMode && abs(levelState.pitchDegrees) <= 2.2f

    AnimatedVisibility(
        visible = enabled,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            if (isFlatLayMode) {
                val bubbleColor = if (isFlatLayLevel) ProColors.Emerald else ProColors.Amber
                Canvas(modifier = Modifier.size(160.dp)) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val targetRadius = 15.dp.toPx()
                    val maxTravel = 36.dp.toPx()

                    // Fixed bullseye ring & crosshair
                    drawCircle(
                        color = Color(0x55FFFFFF),
                        radius = targetRadius,
                        center = center,
                        style = Stroke(width = 1.5f)
                    )
                    drawLine(
                        color = Color(0x44FFFFFF),
                        start = Offset(center.x - targetRadius * 1.6f, center.y),
                        end = Offset(center.x + targetRadius * 1.6f, center.y),
                        strokeWidth = 1.2f
                    )
                    drawLine(
                        color = Color(0x44FFFFFF),
                        start = Offset(center.x, center.y - targetRadius * 1.6f),
                        end = Offset(center.x, center.y + targetRadius * 1.6f),
                        strokeWidth = 1.2f
                    )

                    val tiltFrac = (flatLayDeviation / 30f).coerceIn(0f, 1f)
                    val angleRad = (smoothedRoll * PI / 180.0)
                    val bubbleOffset = Offset(
                        x = (sin(angleRad) * tiltFrac * maxTravel).toFloat(),
                        y = (-cos(angleRad) * tiltFrac * maxTravel).toFloat()
                    )
                    val bubbleCenter = center + bubbleOffset

                    drawCircle(
                        color = bubbleColor.copy(alpha = 0.25f),
                        radius = 10.dp.toPx(),
                        center = bubbleCenter
                    )
                    drawCircle(
                        color = bubbleColor,
                        radius = 10.dp.toPx(),
                        center = bubbleCenter,
                        style = Stroke(width = 2f)
                    )
                    drawLine(
                        color = bubbleColor,
                        start = Offset(bubbleCenter.x - 5.dp.toPx(), bubbleCenter.y),
                        end = Offset(bubbleCenter.x + 5.dp.toPx(), bubbleCenter.y),
                        strokeWidth = 1.6f
                    )
                    drawLine(
                        color = bubbleColor,
                        start = Offset(bubbleCenter.x, bubbleCenter.y - 5.dp.toPx()),
                        end = Offset(bubbleCenter.x, bubbleCenter.y + 5.dp.toPx()),
                        strokeWidth = 1.6f
                    )
                }

                Text(
                    text = String.format(Locale.US, "FLAT %.1f°", flatLayDeviation),
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = bubbleColor,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = 28.dp)
                )
            } else {
                val activeColor = if (levelState.isLevel) ProColors.Emerald else Color(0x88FFFFFF)
                val pitchColor = if (isPitchLevelUpright) ProColors.Emerald else ProColors.Amber.copy(alpha = 0.85f)

                Canvas(modifier = Modifier.size(160.dp)) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val fixedOuter = size.width * 0.42f
                    val fixedInner = size.width * 0.27f

                    // Fixed reference horizon ticks
                    drawLine(
                        color = Color(0x55FFFFFF),
                        start = Offset(center.x - fixedOuter, center.y),
                        end = Offset(center.x - fixedInner, center.y),
                        strokeWidth = 1.5f
                    )
                    drawLine(
                        color = Color(0x55FFFFFF),
                        start = Offset(center.x + fixedInner, center.y),
                        end = Offset(center.x + fixedOuter, center.y),
                        strokeWidth = 1.5f
                    )

                    // Vertical pitch guide rail & floating pitch crosshair bubble
                    val pitchTravel = 24.dp.toPx()
                    drawLine(
                        color = Color(0x38FFFFFF),
                        start = Offset(center.x, center.y - pitchTravel),
                        end = Offset(center.x, center.y + pitchTravel),
                        strokeWidth = 1.2f
                    )
                    val pitchY = center.y + ((smoothedPitch.coerceIn(-45f, 45f) / 45f) * pitchTravel)
                    drawLine(
                        color = pitchColor,
                        start = Offset(center.x - 8.dp.toPx(), pitchY),
                        end = Offset(center.x + 8.dp.toPx(), pitchY),
                        strokeWidth = if (isPitchLevelUpright) 2.2f else 1.5f
                    )

                    // Rotating artificial horizon bar
                    rotate(degrees = -smoothedRoll, pivot = center) {
                        val barHalf = size.width * 0.24f
                        val strokeW = if (levelState.isLevel) 2.5f else 1.8f
                        drawLine(
                            color = activeColor,
                            start = Offset(center.x - barHalf, center.y),
                            end = Offset(center.x - 10f, center.y),
                            strokeWidth = strokeW
                        )
                        drawLine(
                            color = activeColor,
                            start = Offset(center.x + 10f, center.y),
                            end = Offset(center.x + barHalf, center.y),
                            strokeWidth = strokeW
                        )
                        drawCircle(
                            color = activeColor,
                            radius = if (levelState.isLevel) 3.5f else 2.5f,
                            center = center
                        )
                    }
                }

                if (abs(levelState.rollDegrees) <= 45f) {
                    Text(
                        text = String.format(Locale.US, "%.1f° · P%.0f°", levelState.rollDegrees, levelState.pitchDegrees),
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = activeColor,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(y = 32.dp)
                    )
                }
            }
        }
    }
}

/**
 * Independent Split AE Metering reticle (amber sun icon inside ring) that can be dragged
 * anywhere across the viewfinder independently from the cyan AF focus reticle.
 */
@Composable
fun SplitMeteringReticleOverlay(
    meteringPoint: MeteringPointUi?,
    enabled: Boolean,
    onMoveMetering: (Float, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = enabled && meteringPoint != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val point = meteringPoint ?: return@AnimatedVisibility
        val latestPoint by rememberUpdatedState(point)
        val latestOnMove by rememberUpdatedState(onMoveMetering)

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val handleSize = 54.dp
            val handlePx = with(density) { handleSize.toPx() }
            val maxW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
            val maxH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
            val latestMaxW by rememberUpdatedState(maxW)
            val latestMaxH by rememberUpdatedState(maxH)

            val centerX = (point.normalizedX * maxW).coerceIn(handlePx / 2f, maxW - handlePx / 2f)
            val centerY = (point.normalizedY * maxH).coerceIn(handlePx / 2f, maxH - handlePx / 2f)
            val accent = if (point.isLocked) ProColors.AmberBright else ProColors.Amber

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (centerX - handlePx / 2f).roundToInt(),
                            y = (centerY - handlePx / 2f).roundToInt()
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val current = latestPoint
                            val nextX = ((current.normalizedX * latestMaxW + dragAmount.x) / latestMaxW)
                                .coerceIn(0.05f, 0.95f)
                            val nextY = ((current.normalizedY * latestMaxH + dragAmount.y) / latestMaxH)
                                .coerceIn(0.05f, 0.95f)
                            latestOnMove(nextX, nextY, current.isLocked)
                        }
                    }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(ProColors.GlassBackdrop)
                        .border(1.5.dp, accent, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = "Split AE metering point",
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = if (point.isLocked) "AE LOCK" else "AE · DRAG",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = accent,
                    modifier = Modifier
                        .padding(top = 3.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ProColors.GlassBackdrop)
                        .border(0.75.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                        .clickable {
                            latestOnMove(point.normalizedX, point.normalizedY, !point.isLocked)
                        }
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Animated touch-to-focus & metering reticle with AE/AF lock badge and EV readout.
 */
@Composable
fun FocusReticleOverlay(
    focusPoint: FocusPointUi?,
    aeAfLocked: Boolean,
    evCompensation: Int,
    evStep: Float,
    onToggleLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = focusPoint != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val point = focusPoint ?: return@AnimatedVisibility
        val scale by animateFloatAsState(
            targetValue = if (point.isLocked || aeAfLocked) 0.92f else 1.0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "reticleScale"
        )
        val reticleColor = if (aeAfLocked || point.isLocked) ProColors.Amber else ProColors.Cyan

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val reticleSize = (68 * scale).dp
            val reticlePx = with(density) { reticleSize.toPx() }
            val maxW = with(density) { maxWidth.toPx() }
            val maxH = with(density) { maxHeight.toPx() }

            val centerX = (point.normalizedX * maxW).coerceIn(reticlePx / 2f, maxW - reticlePx / 2f)
            val centerY = (point.normalizedY * maxH).coerceIn(reticlePx / 2f, maxH - reticlePx / 2f)

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset {
                    IntOffset(
                        x = (centerX - reticlePx / 2f).roundToInt(),
                        y = (centerY - reticlePx / 2f).roundToInt()
                    )
                }
            ) {
                Canvas(modifier = Modifier.size(reticleSize)) {
                    val s = size.width
                    val corner = s * 0.24f
                    val sw = 2.dp.toPx()

                    // Four crisp optical corner brackets
                    drawLine(reticleColor, Offset(0f, 0f), Offset(corner, 0f), sw)
                    drawLine(reticleColor, Offset(0f, 0f), Offset(0f, corner), sw)

                    drawLine(reticleColor, Offset(s - corner, 0f), Offset(s, 0f), sw)
                    drawLine(reticleColor, Offset(s, 0f), Offset(s, corner), sw)

                    drawLine(reticleColor, Offset(0f, s - corner), Offset(0f, s), sw)
                    drawLine(reticleColor, Offset(0f, s), Offset(corner, s), sw)

                    drawLine(reticleColor, Offset(s - corner, s), Offset(s, s), sw)
                    drawLine(reticleColor, Offset(s, s - corner), Offset(s, s), sw)

                    drawCircle(
                        color = reticleColor.copy(alpha = 0.85f),
                        radius = 3.dp.toPx(),
                        center = Offset(s / 2f, s / 2f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ProColors.GlassBackdrop)
                        .border(0.75.dp, reticleColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .clickable { onToggleLock() }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Icon(
                        imageVector = if (aeAfLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = "AE/AF Lock",
                        tint = reticleColor,
                        modifier = Modifier.size(10.dp)
                    )
                    val evLabel = if (evCompensation != 0) {
                        " · ${ProSettingsFormatter.formatEv(evCompensation, evStep)}"
                    } else {
                        ""
                    }
                    Text(
                        text = (if (aeAfLocked) "AE/AF LOCK" else "AF") + evLabel,
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = reticleColor
                    )
                }
            }
        }
    }
}

/**
 * Interactive Before/After split compare divider.
 * Matches [GlslShaders.kt] semantics: Left of divider (`x <= splitPosition`) is CAMERA 2.0
 * enhanced output; Right of divider (`x > splitPosition`) is ORIGINAL camera feed.
 */
@Composable
fun SplitCompareOverlay(
    splitPosition: Float,
    onSplitPositionChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        val clamped = splitPosition.coerceIn(0.04f, 0.96f)
        val dividerX = widthPx * clamped
        val touchWidthPx = with(density) { 56.dp.toPx() }

        // Top side badges
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            SplitSideTag(label = "CAMERA 2.0", accent = ProColors.Amber)
            SplitSideTag(label = "ORIGINAL", accent = ProColors.TextSecondary)
        }

        // Crisp vertical split hairline
        Box(
            modifier = Modifier
                .offset { IntOffset((dividerX - 1f).roundToInt(), 0) }
                .width(2.dp)
                .fillMaxHeight()
                .background(ProColors.AmberBright.copy(alpha = 0.92f))
        )

        // Draggable touch strip & centered pill handle
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset((dividerX - touchWidthPx / 2f).roundToInt(), 0) }
                .width(56.dp)
                .fillMaxHeight()
                .pointerInput(widthPx) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val currentX = clamped * widthPx + dragAmount
                        onSplitPositionChange((currentX / widthPx).coerceIn(0.04f, 0.96f))
                    }
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(ProColors.GlassPanel)
                    .border(1.dp, ProColors.Amber, RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "◂",
                    style = ProTextStyles.BadgeLabel,
                    color = ProColors.Amber
                )
                Text(
                    text = "CMP",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.TextPrimary
                )
                Text(
                    text = "▸",
                    style = ProTextStyles.BadgeLabel,
                    color = ProColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SplitSideTag(label: String, accent: Color) {
    Text(
        text = label,
        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
        color = accent,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ProColors.GlassBackdrop)
            .border(0.75.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

/**
 * Cinema aspect guide letterbox/pillarbox overlay (`2.39:1` Anamorphic Scope or `1.85:1` Flat)
 * with translucent dark mattes and a crisp framing hairline.
 */
@Composable
fun CinemaGuideOverlay(
    cinemaGuide: CinemaGuide,
    deviceRotationDegrees: Int = 0,
    modifier: Modifier = Modifier
) {
    if (cinemaGuide == CinemaGuide.NONE || cinemaGuide.ratio <= 0f) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscapeHeld = deviceRotationDegrees == 90 || deviceRotationDegrees == 270
        val targetAspect = if (isLandscapeHeld) 1f / cinemaGuide.ratio else cinemaGuide.ratio

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val viewAspect = w / h
            val frameRect = if (viewAspect > targetAspect) {
                val frameW = h * targetAspect
                val left = (w - frameW) / 2f
                Rect(left, 0f, left + frameW, h)
            } else {
                val frameH = w / targetAspect
                val top = (h - frameH) / 2f
                Rect(0f, top, w, top + frameH)
            }

            val maskColor = Color(0xAD09090B)
            if (frameRect.top > 0.5f) {
                drawRect(maskColor, Offset.Zero, Size(w, frameRect.top))
                drawRect(maskColor, Offset(0f, frameRect.bottom), Size(w, h - frameRect.bottom))
            }
            if (frameRect.left > 0.5f) {
                drawRect(maskColor, Offset(0f, frameRect.top), Size(frameRect.left, frameRect.height))
                drawRect(
                    maskColor,
                    Offset(frameRect.right, frameRect.top),
                    Size(w - frameRect.right, frameRect.height)
                )
            }

            drawRect(
                color = ProColors.Amber.copy(alpha = 0.72f),
                topLeft = frameRect.topLeft,
                size = frameRect.size,
                style = Stroke(width = 1.25.dp.toPx())
            )
        }

        val badgeLabel = if (cinemaGuide == CinemaGuide.SCOPE_239) "2.39:1 SCOPE" else "1.85:1 CINEMA"
        Text(
            text = badgeLabel,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
            color = ProColors.AmberBright,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(ProColors.GlassBackdrop)
                .border(0.75.dp, ProColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
