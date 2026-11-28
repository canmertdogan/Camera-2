package com.camera20.pro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private enum class ColoristSection(val label: String) {
    LUTS("3D LUT"),
    CURVE("CURVE"),
    WHEELS("WHEELS"),
    RECIPES("RECIPES")
}

/**
 * Pro Colorist Studio panel offering 3D `.cube` LUT selection/import, an interactive
 * 5-band tone curve canvas, 3-way Lift/Gamma/Gain color wheels, and saved User Film Recipes.
 */
@Composable
fun ColoristPanel(
    adjustments: ImageAdjustments,
    availableLuts: List<CubeLutData>,
    activeLut: CubeLutData?,
    userRecipes: List<UserFilmRecipe>,
    onSelectLut: (CubeLutData?) -> Unit,
    onImportCubeLut: () -> Unit,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onSaveRecipe: (String) -> Unit,
    onApplyRecipe: (UserFilmRecipe) -> Unit,
    onDeleteRecipe: (String) -> Unit,
    modifier: Modifier = Modifier,
    compactMode: Boolean = false
) {
    var activeSection by remember { mutableStateOf(ColoristSection.LUTS) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Colorist sub-tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColoristSection.entries.forEach { section ->
                val selected = section == activeSection
                Text(
                    text = section.label,
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = if (selected) ProColors.Obsidian else ProColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) ProColors.Cyan else ProColors.SurfaceMuted)
                        .border(
                            0.75.dp,
                            if (selected) ProColors.Cyan else ProColors.Hairline,
                            RoundedCornerShape(7.dp)
                        )
                        .clickable { activeSection = section }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        when (activeSection) {
            ColoristSection.LUTS -> LutSelectorSection(
                availableLuts = availableLuts,
                activeLut = activeLut,
                lutIntensity = adjustments.customLutIntensity,
                onSelectLut = onSelectLut,
                onImportCubeLut = onImportCubeLut,
                onLutIntensityChange = { v ->
                    onUpdateAdjustments { it.copy(customLutIntensity = v) }
                }
            )
            ColoristSection.CURVE -> ToneCurveSection(
                adjustments = adjustments,
                compactMode = compactMode,
                onUpdateAdjustments = onUpdateAdjustments
            )
            ColoristSection.WHEELS -> ColorWheelsSection(
                adjustments = adjustments,
                compactMode = compactMode,
                onUpdateAdjustments = onUpdateAdjustments
            )
            ColoristSection.RECIPES -> UserRecipesSection(
                userRecipes = userRecipes,
                onSaveRecipe = onSaveRecipe,
                onApplyRecipe = onApplyRecipe,
                onDeleteRecipe = onDeleteRecipe
            )
        }
    }
}

@Composable
private fun LutSelectorSection(
    availableLuts: List<CubeLutData>,
    activeLut: CubeLutData?,
    lutIntensity: Float,
    onSelectLut: (CubeLutData?) -> Unit,
    onImportCubeLut: () -> Unit,
    onLutIntensityChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "lut_none") {
                val isNone = activeLut == null
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .height(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isNone) ProColors.AmberSoft else ProColors.Obsidian)
                        .border(
                            1.dp,
                            if (isNone) ProColors.Amber else ProColors.Hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectLut(null) }
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = "NONE",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 10.sp),
                        color = if (isNone) ProColors.AmberBright else ProColors.TextSecondary
                    )
                    Text(
                        text = "BYPASS",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 7.sp),
                        color = ProColors.TextMuted
                    )
                }
            }

            items(availableLuts, key = { it.id }) { lut ->
                val isSelected = activeLut?.id == lut.id
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .width(114.dp)
                        .height(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) ProColors.CyanSoft else ProColors.Obsidian)
                        .border(
                            if (isSelected) 1.25.dp else 0.75.dp,
                            if (isSelected) ProColors.Cyan else ProColors.Hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectLut(lut) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = lut.name,
                        style = ProTextStyles.TelemetryMono.copy(
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) ProColors.Cyan else ProColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${lut.size}³ 3D LUT",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = ProColors.TextMuted
                    )
                }
            }

            item(key = "import_cube_btn") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .height(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ProColors.AmberSoft)
                        .border(0.75.dp, ProColors.Amber.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable { onImportCubeLut() }
                        .padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileOpen,
                        contentDescription = "Import .cube LUT",
                        tint = ProColors.AmberBright,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "IMPORT .CUBE",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = ProColors.AmberBright
                    )
                }
            }
        }

        // LUT Strength slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "LUT STRENGTH",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                color = if (activeLut != null) ProColors.Cyan else ProColors.TextMuted
            )
            Slider(
                value = lutIntensity,
                onValueChange = onLutIntensityChange,
                enabled = activeLut != null,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = ProColors.Cyan,
                    activeTrackColor = ProColors.Cyan,
                    inactiveTrackColor = ProColors.HairlineStrong,
                    disabledThumbColor = ProColors.TextMuted,
                    disabledActiveTrackColor = ProColors.HairlineStrong
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
            )
            Text(
                text = "${(lutIntensity * 100f).roundToInt()}%",
                style = ProTextStyles.TelemetryMono.copy(fontSize = 10.sp),
                color = if (activeLut != null) ProColors.TextPrimary else ProColors.TextMuted,
                modifier = Modifier.width(36.dp)
            )
        }
    }
}

@Composable
private fun ToneCurveSection(
    adjustments: ImageAdjustments,
    compactMode: Boolean,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit
) {
    val bandLabels = remember { listOf("BLK", "SHD", "MID", "HLT", "WHT") }
    val bandXs = remember { floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1.0f) }
    val bandValues = floatArrayOf(
        adjustments.curveBlack,
        adjustments.curveShadow,
        adjustments.curveMid,
        adjustments.curveHighlight,
        adjustments.curveWhite
    )
    var activeBandIdx by remember { mutableIntStateOf(2) }
    val latestAdjustments by rememberUpdatedState(adjustments)
    val latestOnUpdate by rememberUpdatedState(onUpdateAdjustments)

    fun setBandValue(idx: Int, value: Float) {
        val clamped = value.coerceIn(-1f, 1f)
        latestOnUpdate { adj ->
            when (idx) {
                0 -> adj.copy(curveBlack = clamped)
                1 -> adj.copy(curveShadow = clamped)
                2 -> adj.copy(curveMid = clamped)
                3 -> adj.copy(curveHighlight = clamped)
                else -> adj.copy(curveWhite = clamped)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bandLabels.forEachIndexed { idx, label ->
                    val v = bandValues[idx]
                    val isSelected = idx == activeBandIdx
                    Text(
                        text = String.format(Locale.US, "%s %+.0f", label, v * 100f),
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = when {
                            isSelected -> ProColors.AmberBright
                            abs(v) > 0.01f -> ProColors.Cyan
                            else -> ProColors.TextMuted
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (isSelected) ProColors.AmberSoft else ProColors.Obsidian)
                            .clickable { activeBandIdx = idx }
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ProColors.SurfaceMuted)
                    .clickable {
                        onUpdateAdjustments {
                            it.copy(
                                curveBlack = 0f,
                                curveShadow = 0f,
                                curveMid = 0f,
                                curveHighlight = 0f,
                                curveWhite = 0f
                            )
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "Reset Curve",
                    tint = ProColors.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "FLAT",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextSecondary
                )
            }
        }

        val canvasHeight = if (compactMode) 112.dp else 136.dp
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeight)
                .clip(RoundedCornerShape(10.dp))
                .background(ProColors.Obsidian)
                .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val pad = 12.dp.toPx()
                        val plotW = (w - pad * 2f).coerceAtLeast(1f)
                        val plotH = (h - pad * 2f).coerceAtLeast(1f)
                        val nx = ((pos.x - pad) / plotW).coerceIn(0f, 1f)
                        val idx = bandXs.indices.minByOrNull { abs(bandXs[it] - nx) } ?: 2
                        activeBandIdx = idx
                        val ny = 1f - ((pos.y - pad) / plotH).coerceIn(0f, 1f)
                        val base = bandXs[idx]
                        val delta = ((ny - base) / 0.35f).coerceIn(-1f, 1f)
                        setBandValue(idx, delta)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val pad = 12.dp.toPx()
                            val plotW = (w - pad * 2f).coerceAtLeast(1f)
                            val nx = ((pos.x - pad) / plotW).coerceIn(0f, 1f)
                            activeBandIdx = bandXs.indices.minByOrNull { abs(bandXs[it] - nx) } ?: 2
                        }
                    ) { change, _ ->
                        change.consume()
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val pad = 12.dp.toPx()
                        val plotH = (h - pad * 2f).coerceAtLeast(1f)
                        val ny = 1f - ((change.position.y - pad) / plotH).coerceIn(0f, 1f)
                        val base = bandXs[activeBandIdx]
                        val delta = ((ny - base) / 0.35f).coerceIn(-1f, 1f)
                        setBandValue(activeBandIdx, delta)
                    }
                }
        ) {
            val pad = 12.dp.toPx()
            val plotW = (size.width - pad * 2f).coerceAtLeast(1f)
            val plotH = (size.height - pad * 2f).coerceAtLeast(1f)

            // 4x4 grid
            for (i in 0..4) {
                val frac = i / 4f
                val gx = pad + plotW * frac
                val gy = pad + plotH * frac
                drawLine(ProColors.Hairline, Offset(gx, pad), Offset(gx, pad + plotH), 1f)
                drawLine(ProColors.Hairline, Offset(pad, gy), Offset(pad + plotW, gy), 1f)
            }

            // Diagonal identity reference line
            drawLine(
                color = ProColors.HairlineStrong,
                start = Offset(pad, pad + plotH),
                end = Offset(pad + plotW, pad),
                strokeWidth = 1.2f
            )

            // Smooth Gaussian-blended tone curve matching shader/CPU math
            val curvePath = Path()
            val steps = 48
            for (i in 0..steps) {
                val x = i / steps.toFloat()
                val yOut = evalToneCurvePreview(x, latestAdjustments)
                val px = pad + x * plotW
                val py = pad + (1f - yOut) * plotH
                if (i == 0) curvePath.moveTo(px, py) else curvePath.lineTo(px, py)
            }
            drawPath(
                path = curvePath,
                color = ProColors.Amber,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )

            // 5 draggable band dots
            bandXs.forEachIndexed { idx, bx ->
                val by = evalToneCurvePreview(bx, latestAdjustments)
                val cx = pad + bx * plotW
                val cy = pad + (1f - by) * plotH
                val selected = idx == activeBandIdx
                drawCircle(
                    color = ProColors.Obsidian,
                    radius = if (selected) 7.dp.toPx() else 5.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = if (selected) ProColors.Cyan else ProColors.AmberBright,
                    radius = if (selected) 5.5.dp.toPx() else 4.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }
        }
    }
}

@Composable
private fun ColorWheelsSection(
    adjustments: ImageAdjustments,
    compactMode: Boolean,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "3-WAY COLOR WHEELS",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = ProColors.TextMuted
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ProColors.SurfaceMuted)
                    .clickable {
                        onUpdateAdjustments {
                            it.copy(
                                liftR = 0f, liftG = 0f, liftB = 0f,
                                gammaR = 0f, gammaG = 0f, gammaB = 0f,
                                gainR = 0f, gainG = 0f, gainB = 0f
                            )
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "Reset Color Wheels",
                    tint = ProColors.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "RESET ALL",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextSecondary
                )
            }
        }

        val wheelSize = if (compactMode) 82.dp else 94.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorWheelPad(
                title = "LIFT",
                r = adjustments.liftR,
                g = adjustments.liftG,
                b = adjustments.liftB,
                wheelSize = wheelSize,
                onRgbChange = { nr, ng, nb ->
                    onUpdateAdjustments { it.copy(liftR = nr, liftG = ng, liftB = nb) }
                }
            )
            ColorWheelPad(
                title = "GAMMA",
                r = adjustments.gammaR,
                g = adjustments.gammaG,
                b = adjustments.gammaB,
                wheelSize = wheelSize,
                onRgbChange = { nr, ng, nb ->
                    onUpdateAdjustments { it.copy(gammaR = nr, gammaG = ng, gammaB = nb) }
                }
            )
            ColorWheelPad(
                title = "GAIN",
                r = adjustments.gainR,
                g = adjustments.gainG,
                b = adjustments.gainB,
                wheelSize = wheelSize,
                onRgbChange = { nr, ng, nb ->
                    onUpdateAdjustments { it.copy(gainR = nr, gainG = ng, gainB = nb) }
                }
            )
        }
    }
}

@Composable
private fun ColorWheelPad(
    title: String,
    r: Float,
    g: Float,
    b: Float,
    wheelSize: androidx.compose.ui.unit.Dp,
    onRgbChange: (Float, Float, Float) -> Unit
) {
    val latestOnRgbChange by rememberUpdatedState(onRgbChange)
    val wheelColors = remember {
        listOf(
            Color(0xFFFF3B30), // 0° Red (3 o'clock)
            Color(0xFFFF2D95), // 300° Magenta (CW from 0°)
            Color(0xFF3B82F6), // 240° Blue
            Color(0xFF22D3EE), // 180° Cyan
            Color(0xFF10B981), // 120° Green
            Color(0xFFFACC15), // 60° Yellow
            Color(0xFFFF3B30)  // 0° Red
        )
    }

    val (dx, dy) = remember(r, g, b) { rgbOffsetToWheelUnit(r, g, b) }
    val isActive = hypot(dx, dy) > 0.02f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(
            modifier = Modifier
                .size(wheelSize)
                .clip(CircleShape)
                .border(
                    1.dp,
                    if (isActive) ProColors.Amber else ProColors.HairlineStrong,
                    CircleShape
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { latestOnRgbChange(0f, 0f, 0f) },
                        onTap = { pos ->
                            val radius = (minOf(size.width, size.height) / 2f).coerceAtLeast(1f)
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val rawDx = (pos.x - cx) / radius
                            val rawDy = -(pos.y - cy) / radius
                            val mag = hypot(rawDx, rawDy)
                            val scale = if (mag > 1f) 1f / mag else 1f
                            val (nr, ng, nb) = wheelUnitToRgbOffset(rawDx * scale, rawDy * scale)
                            latestOnRgbChange(nr, ng, nb)
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val radius = (minOf(size.width, size.height) / 2f).coerceAtLeast(1f)
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val rawDx = (change.position.x - cx) / radius
                        val rawDy = -(change.position.y - cy) / radius
                        val mag = hypot(rawDx, rawDy)
                        val scale = if (mag > 1f) 1f / mag else 1f
                        val (nr, ng, nb) = wheelUnitToRgbOffset(rawDx * scale, rawDy * scale)
                        latestOnRgbChange(nr, ng, nb)
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            drawCircle(
                brush = Brush.sweepGradient(colors = wheelColors, center = center),
                radius = radius,
                center = center,
                alpha = 0.72f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ProColors.Obsidian, ProColors.Obsidian.copy(alpha = 0.55f), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            // Center crosshair
            drawLine(
                color = Color(0x55FFFFFF),
                start = Offset(center.x - 6.dp.toPx(), center.y),
                end = Offset(center.x + 6.dp.toPx(), center.y),
                strokeWidth = 1f
            )
            drawLine(
                color = Color(0x55FFFFFF),
                start = Offset(center.x, center.y - 6.dp.toPx()),
                end = Offset(center.x, center.y + 6.dp.toPx()),
                strokeWidth = 1f
            )

            // Active color puck
            val puckRadius = radius * 0.84f
            val puckCenter = Offset(
                x = center.x + dx * puckRadius,
                y = center.y - dy * puckRadius
            )
            drawCircle(
                color = ProColors.Obsidian,
                radius = 6.dp.toPx(),
                center = puckCenter
            )
            drawCircle(
                color = if (isActive) ProColors.AmberBright else ProColors.TextPrimary,
                radius = 4.5.dp.toPx(),
                center = puckCenter
            )
        }

        Text(
            text = title,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
            color = if (isActive) ProColors.AmberBright else ProColors.TextSecondary,
            modifier = Modifier.clickable { onRgbChange(0f, 0f, 0f) }
        )
    }
}

@Composable
private fun UserRecipesSection(
    userRecipes: List<UserFilmRecipe>,
    onSaveRecipe: (String) -> Unit,
    onApplyRecipe: (UserFilmRecipe) -> Unit,
    onDeleteRecipe: (String) -> Unit
) {
    var recipeName by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ProColors.Obsidian)
                    .border(0.75.dp, ProColors.HairlineStrong, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp)
            ) {
                if (recipeName.isEmpty()) {
                    Text(
                        text = "Recipe name (e.g. Tokyo Dusk)",
                        style = ProTextStyles.TelemetryMono.copy(fontSize = 10.sp),
                        color = ProColors.TextMuted
                    )
                }
                BasicTextField(
                    value = recipeName,
                    onValueChange = { if (it.length <= 28) recipeName = it },
                    singleLine = true,
                    textStyle = ProTextStyles.TelemetryMono.copy(
                        fontSize = 11.sp,
                        color = ProColors.TextPrimary
                    ),
                    cursorBrush = SolidColor(ProColors.Amber),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ProColors.Amber)
                    .clickable {
                        onSaveRecipe(recipeName)
                        recipeName = ""
                    }
                    .padding(horizontal = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkAdd,
                    contentDescription = "Save Recipe",
                    tint = ProColors.Obsidian,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "SAVE",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = ProColors.Obsidian
                )
            }
        }

        if (userRecipes.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ProColors.Obsidian.copy(alpha = 0.7f))
                    .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = ProColors.TextMuted,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Save custom LUT + Curve + Wheel grades as reusable film recipes",
                    style = ProTextStyles.TelemetryMono.copy(fontSize = 10.sp),
                    color = ProColors.TextSecondary
                )
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(userRecipes, key = { it.id }) { recipe ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(ProColors.Obsidian)
                            .border(0.75.dp, ProColors.Amber.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                            .clickable { onApplyRecipe(recipe) }
                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                    ) {
                        Column {
                            Text(
                                text = recipe.name,
                                style = ProTextStyles.TelemetryMono.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = ProColors.AmberBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = recipe.basePresetId.replace('_', ' ').uppercase(),
                                style = ProTextStyles.BadgeLabel.copy(fontSize = 7.sp),
                                color = ProColors.TextMuted
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(ProColors.SurfaceMuted)
                                .clickable { onDeleteRecipe(recipe.id) }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Delete recipe ${recipe.name}",
                                tint = ProColors.TextSecondary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun evalToneCurvePreview(x: Float, adj: ImageAdjustments): Float {
    val invTwoSigmaSq = 1f / (2f * 0.14f * 0.14f)
    val d0 = x - 0f
    val d1 = x - 0.25f
    val d2 = x - 0.50f
    val d3 = x - 0.75f
    val d4 = x - 1f

    val w0 = exp(-d0 * d0 * invTwoSigmaSq)
    val w1 = exp(-d1 * d1 * invTwoSigmaSq)
    val w2 = exp(-d2 * d2 * invTwoSigmaSq)
    val w3 = exp(-d3 * d3 * invTwoSigmaSq)
    val w4 = exp(-d4 * d4 * invTwoSigmaSq)

    val wSum = max(w0 + w1 + w2 + w3 + w4, 1e-4f)
    val delta = (w0 * adj.curveBlack + w1 * adj.curveShadow + w2 * adj.curveMid +
        w3 * adj.curveHighlight + w4 * adj.curveWhite) / wSum
    return (x + delta * 0.35f).coerceIn(0f, 1f)
}

private fun wheelUnitToRgbOffset(dx: Float, dy: Float): Triple<Float, Float, Float> {
    val r = dx.coerceIn(-1f, 1f)
    val g = (-0.5f * dx + 0.8660254f * dy).coerceIn(-1f, 1f)
    val b = (-0.5f * dx - 0.8660254f * dy).coerceIn(-1f, 1f)
    return Triple(r, g, b)
}

private fun rgbOffsetToWheelUnit(r: Float, g: Float, b: Float): Pair<Float, Float> {
    val dx = (2f * r - g - b) / 3f
    val dy = (g - b) / 1.7320508f
    val mag = hypot(dx, dy)
    return if (mag > 1f) (dx / mag) to (dy / mag) else dx to dy
}
