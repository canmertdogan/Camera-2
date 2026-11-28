package com.camera20.pro.ui.components

import java.util.Locale
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.CaptureTelemetry
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.WhiteBalancePreset
import com.camera20.pro.ui.state.ManualControlTab
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure stop-generation & index mapping helpers for [ProRotaryDial].
 */
object RotaryDialMath {

    data class DialStop(
        val label: String,
        val isMajor: Boolean
    )

    fun buildIsoStops(lens: LensInfo?): List<Int> {
        val range = lens?.isoRange ?: (50..6400)
        val filtered = ProSettingsFormatter.STANDARD_ISO_STOPS.filter { it in range }
        return if (filtered.isNotEmpty()) filtered else listOf(range.first, range.last)
    }

    fun buildShutterStops(lens: LensInfo?): List<Long> {
        val range = lens?.exposureTimeRangeNs ?: (125_000L..1_000_000_000L)
        val filtered = ProSettingsFormatter.STANDARD_SHUTTER_NS.filter { it in range }
        return if (filtered.isNotEmpty()) filtered else listOf(range.first, range.last)
    }

    fun buildFocusStops(): List<Float> =
        (0..40).map { it / 40f }

    fun buildKelvinStops(): List<Int> =
        (2200..9500 step 100).toList()

    fun buildEvStops(lens: LensInfo?): List<Int> {
        val range = lens?.exposureCompensationRange ?: (-6..6)
        return range.toList().ifEmpty { listOf(0) }
    }

    fun buildBokehStops(): List<Float> =
        (0..20).map { it / 20f }

    fun nearestIndexInt(stops: List<Int>, value: Int): Int {
        if (stops.isEmpty()) return 0
        var bestIdx = 0
        var bestDist = Int.MAX_VALUE
        for (i in stops.indices) {
            val d = abs(stops[i] - value)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun nearestIndexLong(stops: List<Long>, value: Long): Int {
        if (stops.isEmpty()) return 0
        var bestIdx = 0
        var bestDist = Long.MAX_VALUE
        for (i in stops.indices) {
            val d = abs(stops[i] - value)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun nearestIndexFloat(stops: List<Float>, value: Float): Int {
        if (stops.isEmpty()) return 0
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in stops.indices) {
            val d = abs(stops[i] - value)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun formatBokehAperture(strength: Float): String {
        val clamped = strength.coerceIn(0f, 1f)
        // Map 0.0 -> f/16.0, 1.0 -> f/1.4
        val fStop = 16.0f - clamped * 14.6f
        return String.format(Locale.US, "f/%.1f", fStop)
    }
}

/**
 * Tactile horizontal rotary dial for manual exposure, focus, white balance, EV, and bokeh.
 */
@Composable
fun ProRotaryDial(
    tab: ManualControlTab,
    settings: ProSettings,
    telemetry: CaptureTelemetry,
    selectedLens: LensInfo?,
    onUpdateSettings: ((ProSettings) -> ProSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val evStep = selectedLens?.exposureCompensationStep ?: (1f / 3f)

    val isoStops = remember(selectedLens?.cameraId) { RotaryDialMath.buildIsoStops(selectedLens) }
    val shutterStops = remember(selectedLens?.cameraId) { RotaryDialMath.buildShutterStops(selectedLens) }
    val focusStops = remember { RotaryDialMath.buildFocusStops() }
    val kelvinStops = remember { RotaryDialMath.buildKelvinStops() }
    val evStops = remember(selectedLens?.cameraId) { RotaryDialMath.buildEvStops(selectedLens) }
    val bokehStops = remember { RotaryDialMath.buildBokehStops() }

    val (dialStops, currentIndex, isAuto, readoutText, supportsAuto) = when (tab) {
        ManualControlTab.ISO -> {
            val activeIso = if (settings.isoAuto) telemetry.iso else settings.iso
            val idx = RotaryDialMath.nearestIndexInt(isoStops, activeIso)
            val stops = isoStops.mapIndexed { i, v ->
                RotaryDialMath.DialStop(label = v.toString(), isMajor = i % 3 == 0)
            }
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = settings.isoAuto,
                readout = ProSettingsFormatter.formatIso(activeIso, settings.isoAuto),
                supportsAuto = true
            )
        }
        ManualControlTab.SHUTTER -> {
            val activeExp = if (settings.shutterAuto) telemetry.exposureTimeNs else settings.exposureTimeNs
            val idx = RotaryDialMath.nearestIndexLong(shutterStops, activeExp)
            val stops = shutterStops.mapIndexed { i, v ->
                RotaryDialMath.DialStop(
                    label = ProSettingsFormatter.formatShutter(v),
                    isMajor = i % 3 == 0
                )
            }
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = settings.shutterAuto,
                readout = if (settings.shutterAuto) {
                    "AUTO (${ProSettingsFormatter.formatShutter(activeExp)})"
                } else {
                    ProSettingsFormatter.formatShutter(activeExp)
                },
                supportsAuto = true
            )
        }
        ManualControlTab.FOCUS -> {
            val idx = RotaryDialMath.nearestIndexFloat(focusStops, settings.focusDistanceNormalized)
            val stops = focusStops.mapIndexed { i, v ->
                val lbl = when (i) {
                    0 -> "∞"
                    focusStops.lastIndex -> "MACRO"
                    else -> String.format(Locale.US, "%.1f", v)
                }
                RotaryDialMath.DialStop(label = lbl, isMajor = i % 5 == 0)
            }
            val label = when {
                settings.focusAuto -> "AF-C"
                settings.focusDistanceNormalized <= 0.03f -> "MF · ∞"
                settings.focusDistanceNormalized >= 0.96f -> "MF · MACRO"
                else -> String.format(Locale.US, "MF · %.0f%%", settings.focusDistanceNormalized * 100f)
            }
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = settings.focusAuto,
                readout = label,
                supportsAuto = selectedLens?.supportsManualFocus ?: true
            )
        }
        ManualControlTab.WB -> {
            val idx = RotaryDialMath.nearestIndexInt(kelvinStops, settings.kelvin)
            val stops = kelvinStops.mapIndexed { i, k ->
                RotaryDialMath.DialStop(label = "${k}K", isMajor = k % 1000 == 0 || i == 0)
            }
            val isAwb = settings.whiteBalancePreset == WhiteBalancePreset.AUTO
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = isAwb,
                readout = ProSettingsFormatter.formatKelvin(settings.kelvin, isAwb),
                supportsAuto = true
            )
        }
        ManualControlTab.EV -> {
            val idx = RotaryDialMath.nearestIndexInt(evStops, settings.evCompensation)
            val stops = evStops.mapIndexed { i, step ->
                RotaryDialMath.DialStop(
                    label = ProSettingsFormatter.formatEv(step, evStep).removeSuffix(" EV"),
                    isMajor = step == 0 || i % 3 == 0
                )
            }
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = false,
                readout = ProSettingsFormatter.formatEv(settings.evCompensation, evStep),
                supportsAuto = false
            )
        }
        ManualControlTab.BOKEH -> {
            val idx = RotaryDialMath.nearestIndexFloat(bokehStops, settings.portraitBokehStrength)
            val stops = bokehStops.mapIndexed { i, v ->
                RotaryDialMath.DialStop(
                    label = RotaryDialMath.formatBokehAperture(v),
                    isMajor = i % 4 == 0
                )
            }
            DialSpec(
                stops = stops,
                currentIndex = idx,
                isAuto = false,
                readout = "${RotaryDialMath.formatBokehAperture(settings.portraitBokehStrength)} · ${(settings.portraitBokehStrength * 100).roundToInt()}%",
                supportsAuto = false
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ProColors.GlassPanel)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // Header row: Tab label, Auto pill, Active readout, Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = tab.name,
                    style = ProTextStyles.BadgeLabel,
                    color = ProColors.TextSecondary
                )
                if (supportsAuto) {
                    val autoColor = if (isAuto) ProColors.Cyan else ProColors.TextMuted
                    Text(
                        text = if (isAuto) "AUTO" else "MANUAL",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = autoColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isAuto) ProColors.CyanSoft else ProColors.SurfaceMuted)
                            .border(0.75.dp, autoColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                            .clickable {
                                when (tab) {
                                    ManualControlTab.ISO -> onUpdateSettings { it.copy(isoAuto = !it.isoAuto) }
                                    ManualControlTab.SHUTTER -> onUpdateSettings { it.copy(shutterAuto = !it.shutterAuto) }
                                    ManualControlTab.FOCUS -> onUpdateSettings { it.copy(focusAuto = !it.focusAuto) }
                                    ManualControlTab.WB -> onUpdateSettings {
                                        val nextPreset = if (it.whiteBalancePreset == WhiteBalancePreset.AUTO) {
                                            WhiteBalancePreset.CUSTOM
                                        } else {
                                            WhiteBalancePreset.AUTO
                                        }
                                        it.copy(whiteBalancePreset = nextPreset, kelvin = nextPreset.kelvin)
                                    }
                                    else -> Unit
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = readoutText,
                    style = ProTextStyles.TelemetryReadoutLarge,
                    color = if (isAuto) ProColors.Cyan else ProColors.Amber
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close manual dial",
                        tint = ProColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // White balance quick preset pills & Tint slider
        if (tab == ManualControlTab.WB) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WhiteBalancePreset.entries
                    .filter { it != WhiteBalancePreset.CUSTOM }
                    .forEach { preset ->
                        val active = settings.whiteBalancePreset == preset
                        val accent = if (active) ProColors.Amber else ProColors.TextSecondary
                        Text(
                            text = preset.label,
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                            color = accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (active) ProColors.AmberSoft else ProColors.SurfaceMuted)
                                .border(
                                    0.75.dp,
                                    if (active) ProColors.Amber else ProColors.Hairline,
                                    RoundedCornerShape(7.dp)
                                )
                                .clickable {
                                    onUpdateSettings {
                                        it.copy(
                                            whiteBalancePreset = preset,
                                            kelvin = preset.kelvin
                                        )
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Tactile tick ruler dial
        TactileTickRuler(
            stops = dialStops,
            selectedIndex = currentIndex,
            accentColor = if (isAuto) ProColors.Cyan else ProColors.Amber,
            onIndexChanged = { newIdx ->
                when (tab) {
                    ManualControlTab.ISO -> {
                        val valIso = isoStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings { it.copy(isoAuto = false, iso = valIso) }
                    }
                    ManualControlTab.SHUTTER -> {
                        val valExp = shutterStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings { it.copy(shutterAuto = false, exposureTimeNs = valExp) }
                    }
                    ManualControlTab.FOCUS -> {
                        val valFocus = focusStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings { it.copy(focusAuto = false, focusDistanceNormalized = valFocus) }
                    }
                    ManualControlTab.WB -> {
                        val valKelvin = kelvinStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings {
                            it.copy(
                                whiteBalancePreset = WhiteBalancePreset.CUSTOM,
                                kelvin = valKelvin
                            )
                        }
                    }
                    ManualControlTab.EV -> {
                        val valEv = evStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings { it.copy(evCompensation = valEv) }
                    }
                    ManualControlTab.BOKEH -> {
                        val valBokeh = bokehStops.getOrNull(newIdx) ?: return@TactileTickRuler
                        onUpdateSettings { it.copy(portraitBokehStrength = valBokeh) }
                    }
                }
            }
        )

        if (tab == ManualControlTab.WB) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "TINT",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.TextSecondary
                )
                Slider(
                    value = settings.wbTint,
                    onValueChange = { tintVal ->
                        onUpdateSettings { it.copy(wbTint = tintVal) }
                    },
                    valueRange = -50f..50f,
                    colors = SliderDefaults.colors(
                        thumbColor = ProColors.Amber,
                        activeTrackColor = ProColors.Amber,
                        inactiveTrackColor = ProColors.HairlineStrong
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                )
                Text(
                    text = String.format(Locale.US, "%+.0f", settings.wbTint),
                    style = ProTextStyles.TelemetryMono,
                    color = ProColors.TextPrimary,
                    modifier = Modifier.width(34.dp)
                )
            }
        }
    }
}

@Composable
private fun TactileTickRuler(
    stops: List<RotaryDialMath.DialStop>,
    selectedIndex: Int,
    accentColor: Color,
    onIndexChanged: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val textMeasurer: TextMeasurer = rememberTextMeasurer()
    val maxIdx = (stops.size - 1).coerceAtLeast(0)

    var scrollPosition by remember(stops.size) { mutableFloatStateOf(selectedIndex.toFloat()) }
    var lastHapticIdx by remember(stops.size) { mutableIntStateOf(selectedIndex) }
    var isDragging by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedIndex) {
        if (isDragging == 0f) {
            scrollPosition = selectedIndex.toFloat()
            lastHapticIdx = selectedIndex
        }
    }

    val latestOnIndexChanged by rememberUpdatedState(onIndexChanged)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ProColors.Obsidian.copy(alpha = 0.72f))
            .border(0.5.dp, ProColors.Hairline, RoundedCornerShape(10.dp))
            .pointerInput(stops.size) {
                val pxPerStep = 24.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = 1f },
                    onDragEnd = {
                        isDragging = 0f
                        scrollPosition = scrollPosition.roundToInt().coerceIn(0, maxIdx).toFloat()
                    },
                    onDragCancel = { isDragging = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val nextPos = (scrollPosition - dragAmount / pxPerStep)
                            .coerceIn(0f, maxIdx.toFloat())
                        scrollPosition = nextPos
                        val snapped = nextPos.roundToInt().coerceIn(0, maxIdx)
                        if (snapped != lastHapticIdx) {
                            lastHapticIdx = snapped
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnIndexChanged(snapped)
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w / 2f
            val stepPx = 24.dp.toPx()
            val baselineY = h - 8.dp.toPx()

            for (i in stops.indices) {
                val dx = (i - scrollPosition) * stepPx
                val x = centerX + dx
                if (x < -30f || x > w + 30f) continue

                val distNorm = (abs(dx) / (w * 0.5f)).coerceIn(0f, 1f)
                val alpha = (1f - distNorm * 0.75f).coerceIn(0.15f, 1f)
                val stop = stops[i]
                val isSelected = i == lastHapticIdx

                val tickH = if (stop.isMajor) 16.dp.toPx() else 9.dp.toPx()
                val tickColor = if (isSelected) {
                    accentColor
                } else if (stop.isMajor) {
                    ProColors.TextPrimary.copy(alpha = alpha)
                } else {
                    ProColors.TextMuted.copy(alpha = alpha)
                }

                drawLine(
                    color = tickColor,
                    start = Offset(x, baselineY),
                    end = Offset(x, baselineY - tickH),
                    strokeWidth = if (stop.isMajor) 1.8.dp.toPx() else 1.1.dp.toPx()
                )

                if (stop.isMajor) {
                    val layout = textMeasurer.measure(
                        text = stop.label,
                        style = ProTextStyles.BadgeLabel.copy(
                            fontSize = 8.sp,
                            color = if (isSelected) accentColor else ProColors.TextSecondary.copy(alpha = alpha)
                        )
                    )
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(
                            x = x - layout.size.width / 2f,
                            y = 6.dp.toPx()
                        )
                    )
                }
            }

            // Center fixed amber needle + top pointer triangle
            drawLine(
                color = accentColor,
                start = Offset(centerX, 0f),
                end = Offset(centerX, h),
                strokeWidth = 2.dp.toPx()
            )
            val triSize = 5.dp.toPx()
            val pointer = Path().apply {
                moveTo(centerX - triSize, 0f)
                lineTo(centerX + triSize, 0f)
                lineTo(centerX, triSize + 1.dp.toPx())
                close()
            }
            drawPath(pointer, color = accentColor)
        }

        // Edge vignette fade on the ruler
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ProColors.Obsidian.copy(alpha = 0.85f),
                        0.15f to Color.Transparent,
                        0.85f to Color.Transparent,
                        1.0f to ProColors.Obsidian.copy(alpha = 0.85f)
                    )
                )
        )
    }
}

private data class DialSpec(
    val stops: List<RotaryDialMath.DialStop>,
    val currentIndex: Int,
    val isAuto: Boolean,
    val readout: String,
    val supportsAuto: Boolean
)
