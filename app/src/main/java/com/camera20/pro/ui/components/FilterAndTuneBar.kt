package com.camera20.pro.ui.components

import java.util.Locale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.FilterCategory
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import kotlin.math.roundToInt

/**
 * Curated 14-preset film/cinema filter carousel paired with a `PRESETS | TUNE | COLORIST`
 * studio switcher for the 17-slider grading deck and the 3D LUT / Curve / Color Wheels panel.
 */
@Composable
fun FilterAndTuneBar(
    selectedPreset: FilterPreset,
    adjustments: ImageAdjustments,
    isTuneExpanded: Boolean,
    isColoristExpanded: Boolean = false,
    availableLuts: List<CubeLutData> = emptyList(),
    activeLut: CubeLutData? = null,
    userRecipes: List<UserFilmRecipe> = emptyList(),
    onToggleTuneExpanded: () -> Unit,
    onToggleColoristExpanded: () -> Unit = {},
    onSelectPreset: (FilterPreset) -> Unit,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onResetToPreset: () -> Unit,
    onSelectLut: (CubeLutData?) -> Unit = {},
    onImportCubeLut: () -> Unit = {},
    onSaveRecipe: (String) -> Unit = {},
    onApplyRecipe: (UserFilmRecipe) -> Unit = {},
    onDeleteRecipe: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    compactMode: Boolean = false
) {
    var selectedCategory by remember { mutableStateOf<FilterCategory?>(null) }
    val visiblePresets = remember(selectedCategory) {
        if (selectedCategory == null) {
            FilterCatalog.presets
        } else {
            FilterCatalog.presets.filter { it.category == selectedCategory }
        }
    }
    val isPresetsMode = !isTuneExpanded && !isColoristExpanded

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ProColors.GlassPanel)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(18.dp))
            .padding(vertical = 10.dp)
    ) {
        // Header: PRESETS | TUNE | COLORIST switcher + RESET
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DeckModeTabButton(
                    icon = Icons.Rounded.AutoFixHigh,
                    label = "PRESETS",
                    active = isPresetsMode,
                    accent = ProColors.Amber,
                    onClick = {
                        if (isTuneExpanded) onToggleTuneExpanded()
                        if (isColoristExpanded) onToggleColoristExpanded()
                    }
                )
                DeckModeTabButton(
                    icon = Icons.Rounded.Tune,
                    label = "TUNE",
                    active = isTuneExpanded,
                    accent = ProColors.Cyan,
                    onClick = onToggleTuneExpanded
                )
                DeckModeTabButton(
                    icon = Icons.Rounded.Palette,
                    label = "COLORIST",
                    active = isColoristExpanded,
                    accent = ProColors.AmberBright,
                    onClick = onToggleColoristExpanded
                )
            }

            ActionChipButton(
                icon = Icons.Rounded.RestartAlt,
                label = "Reset",
                active = false,
                onClick = onResetToPreset
            )
        }

        if (isPresetsMode) {
            Spacer(modifier = Modifier.height(8.dp))

            // Category filter pills
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    CategoryChip(
                        label = "ALL",
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null }
                    )
                }
                items(FilterCategory.entries) { cat ->
                    CategoryChip(
                        label = cat.label.uppercase(),
                        selected = selectedCategory == cat,
                        onClick = {
                            selectedCategory = if (selectedCategory == cat) null else cat
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Horizontal curated filter preset strip
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visiblePresets, key = { it.id }) { preset ->
                    FilterPresetCard(
                        preset = preset,
                        isSelected = preset.id == selectedPreset.id,
                        onClick = { onSelectPreset(preset) }
                    )
                }
            }

            // Quick Filter Intensity slider
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = Color(selectedPreset.accentHex),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "STRENGTH",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.TextSecondary
                )
                Slider(
                    value = adjustments.filterIntensity,
                    onValueChange = { v -> onUpdateAdjustments { it.copy(filterIntensity = v) } },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(selectedPreset.accentHex),
                        activeTrackColor = Color(selectedPreset.accentHex),
                        inactiveTrackColor = ProColors.HairlineStrong
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                )
                Text(
                    text = "${(adjustments.filterIntensity * 100).roundToInt()}%",
                    style = ProTextStyles.TelemetryMono,
                    color = ProColors.TextPrimary,
                    modifier = Modifier.width(38.dp)
                )
            }
        }

        // Expandable "Magic & Tune" 17-parameter grading deck
        AnimatedVisibility(
            visible = isTuneExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            val specs = remember { buildTuneSliderSpecs() }
            val maxListHeight = if (compactMode) 176.dp else 220.dp

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxListHeight)
                    .padding(top = 6.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(specs, key = { it.label }) { spec ->
                    val currentValue = spec.getter(adjustments)
                    val accent = if (spec.isMagic) ProColors.Cyan else ProColors.Amber
                    TuneSliderRow(
                        label = spec.label,
                        value = currentValue,
                        range = spec.range,
                        accent = accent,
                        isBipolar = spec.range.start < 0f,
                        onValueChange = { nextVal ->
                            onUpdateAdjustments { adj -> spec.setter(adj, nextVal) }
                        }
                    )
                }
            }
        }

        // Expandable Colorist Studio (3D LUTs, 5-Band Curve, 3-Way Color Wheels, Recipes)
        AnimatedVisibility(
            visible = isColoristExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            ColoristPanel(
                adjustments = adjustments,
                availableLuts = availableLuts,
                activeLut = activeLut,
                userRecipes = userRecipes,
                onSelectLut = onSelectLut,
                onImportCubeLut = onImportCubeLut,
                onUpdateAdjustments = onUpdateAdjustments,
                onSaveRecipe = onSaveRecipe,
                onApplyRecipe = onApplyRecipe,
                onDeleteRecipe = onDeleteRecipe,
                compactMode = compactMode,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun DeckModeTabButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val fg = if (active) accent else ProColors.TextSecondary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent.copy(alpha = 0.16f) else ProColors.SurfaceMuted)
            .border(
                0.75.dp,
                if (active) accent.copy(alpha = 0.7f) else ProColors.Hairline,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = label,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
            color = fg
        )
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
        color = if (selected) ProColors.Obsidian else ProColors.TextSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) ProColors.Amber else ProColors.SurfaceMuted)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun ActionChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val tint = if (active) ProColors.Cyan else ProColors.TextSecondary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) ProColors.CyanSoft else ProColors.SurfaceMuted)
            .border(
                0.75.dp,
                if (active) ProColors.Cyan else ProColors.Hairline,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label.uppercase(),
            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
            color = tint
        )
    }
}

@Composable
private fun FilterPresetCard(
    preset: FilterPreset,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val accent = Color(preset.accentHex)
    Column(
        modifier = Modifier
            .width(102.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) ProColors.SurfaceMuted else ProColors.Obsidian.copy(alpha = 0.78f))
            .border(
                width = if (isSelected) 1.5.dp else 0.75.dp,
                color = if (isSelected) accent else ProColors.Hairline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(accent, accent.copy(alpha = 0.25f))
                        )
                    )
                    .border(1.dp, accent.copy(alpha = 0.85f), CircleShape)
            )
            Text(
                text = preset.category.label.uppercase(),
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = if (isSelected) accent else ProColors.TextMuted
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = preset.name,
            style = ProTextStyles.TelemetryMono.copy(
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
            ),
            color = ProColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = preset.subtitle,
            style = ProTextStyles.BadgeLabel.copy(
                fontSize = 8.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.1.sp
            ),
            color = ProColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TuneSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    isBipolar: Boolean,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
            color = ProColors.TextSecondary,
            modifier = Modifier.width(74.dp)
        )
        Slider(
            value = value.coerceIn(range),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = ProColors.HairlineStrong
            ),
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
        )
        val formatted = if (isBipolar) {
            String.format(Locale.US, "%+.0f", value * 100f)
        } else {
            "${(value * 100f).roundToInt()}"
        }
        Text(
            text = formatted,
            style = ProTextStyles.TelemetryMono.copy(fontSize = 10.sp),
            color = if (isBipolar && value != 0f) accent else ProColors.TextPrimary,
            modifier = Modifier.width(34.dp)
        )
    }
}

private data class TuneSliderSpec(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val isMagic: Boolean = false,
    val getter: (ImageAdjustments) -> Float,
    val setter: (ImageAdjustments, Float) -> ImageAdjustments
)

private fun buildTuneSliderSpecs(): List<TuneSliderSpec> = listOf(
    TuneSliderSpec(
        label = "MAGIC AI+",
        range = 0f..1f,
        isMagic = true,
        getter = { it.magicEnhance },
        setter = { adj, v -> adj.copy(magicEnhance = v) }
    ),
    TuneSliderSpec(
        label = "CLARITY",
        range = -0.5f..1f,
        getter = { it.clarity },
        setter = { adj, v -> adj.copy(clarity = v) }
    ),
    TuneSliderSpec(
        label = "SHADOWS",
        range = -1f..1f,
        getter = { it.shadows },
        setter = { adj, v -> adj.copy(shadows = v) }
    ),
    TuneSliderSpec(
        label = "HIGHLIGHTS",
        range = -1f..1f,
        getter = { it.highlights },
        setter = { adj, v -> adj.copy(highlights = v) }
    ),
    TuneSliderSpec(
        label = "CONTRAST",
        range = -0.5f..0.8f,
        getter = { it.contrast },
        setter = { adj, v -> adj.copy(contrast = v) }
    ),
    TuneSliderSpec(
        label = "VIBRANCE",
        range = -0.5f..1f,
        getter = { it.vibrance },
        setter = { adj, v -> adj.copy(vibrance = v) }
    ),
    TuneSliderSpec(
        label = "SATURATION",
        range = -1f..1f,
        getter = { it.saturation },
        setter = { adj, v -> adj.copy(saturation = v) }
    ),
    TuneSliderSpec(
        label = "WARMTH",
        range = -0.6f..0.6f,
        getter = { it.warmth },
        setter = { adj, v -> adj.copy(warmth = v) }
    ),
    TuneSliderSpec(
        label = "TINT",
        range = -0.5f..0.5f,
        getter = { it.tint },
        setter = { adj, v -> adj.copy(tint = v) }
    ),
    TuneSliderSpec(
        label = "DENOISE",
        range = 0f..1f,
        getter = { it.denoise },
        setter = { adj, v -> adj.copy(denoise = v) }
    ),
    TuneSliderSpec(
        label = "SHARPEN",
        range = 0f..1f,
        getter = { it.sharpen },
        setter = { adj, v -> adj.copy(sharpen = v) }
    ),
    TuneSliderSpec(
        label = "DEHAZE",
        range = 0f..1f,
        getter = { it.dehaze },
        setter = { adj, v -> adj.copy(dehaze = v) }
    ),
    TuneSliderSpec(
        label = "GRAIN",
        range = 0f..0.6f,
        getter = { it.grain },
        setter = { adj, v -> adj.copy(grain = v) }
    ),
    TuneSliderSpec(
        label = "HALATION",
        range = 0f..0.8f,
        getter = { it.halation },
        setter = { adj, v -> adj.copy(halation = v) }
    ),
    TuneSliderSpec(
        label = "ANAMORPHIC",
        range = 0f..1f,
        getter = { it.anamorphicFlare },
        setter = { adj, v -> adj.copy(anamorphicFlare = v) }
    ),
    TuneSliderSpec(
        label = "BLACK PT",
        range = -0.25f..0.25f,
        getter = { it.blackPoint },
        setter = { adj, v -> adj.copy(blackPoint = v) }
    ),
    TuneSliderSpec(
        label = "VIGNETTE",
        range = 0f..0.8f,
        getter = { it.vignette },
        setter = { adj, v -> adj.copy(vignette = v) }
    )
)
