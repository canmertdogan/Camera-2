package com.camera20.pro.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CinemaGuide
import com.camera20.pro.domain.model.CustomCameraBank
import com.camera20.pro.domain.model.FocusPeakingColor
import com.camera20.pro.domain.model.GridOverlay
import com.camera20.pro.domain.model.HardwareLevel
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.LongExposureStyle
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.VideoFps
import com.camera20.pro.domain.model.VideoResolution
import com.camera20.pro.ui.state.ProPresetStorage
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Expandable Flagship Pro Deck containing HUD overlays, OIS & Split AE/AF toggles,
 * Cinema Video controls, A->B Focus Pull, Super-Res MFSR, Intervalometer,
 * Long Exposure & AEB parameters, C1/C2/C3 memory banks, and Hardware Diagnostics entry.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProFlagshipDeck(
    settings: ProSettings,
    selectedLens: LensInfo?,
    customBanks: List<CustomCameraBank>,
    activeBankSlot: Int?,
    isIntervalRunning: Boolean = false,
    intervalShotsTaken: Int = 0,
    focusPullPointA: Float? = null,
    focusPullPointB: Float? = null,
    isFocusPulling: Boolean = false,
    onUpdateSettings: ((ProSettings) -> ProSettings) -> Unit,
    onToggleSplitAeAf: () -> Unit,
    onToggleIntervalometer: () -> Unit = {},
    onSetFocusPullPointA: () -> Unit = {},
    onSetFocusPullPointB: () -> Unit = {},
    onRunFocusPull: () -> Unit = {},
    onSaveBank: (Int) -> Unit,
    onRecallBank: (Int) -> Unit,
    onClearBank: (Int) -> Unit,
    onOpenHardwareInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val supportsRaw = selectedLens?.supportsRaw == true
    val supportsOis = selectedLens?.supportsOis == true
    val banks = customBanks.ifEmpty { ProPresetStorage.defaultBanks() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 264.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ProColors.GlassPanel)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 0: Quick Exposure & Sensor Monitoring (FlowRow prevents right-edge chip clipping)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (selectedLens?.supportsHighResMode == true) {
                val maxMpInt = selectedLens.maxMegapixels.roundToInt()
                DeckToggleChip(
                    label = "${maxMpInt}MP ULTRA",
                    active = settings.highRes108MpEnabled,
                    accent = ProColors.AmberBright,
                    onClick = { onUpdateSettings { it.copy(highRes108MpEnabled = !it.highRes108MpEnabled) } }
                )
            }
            DeckToggleChip(
                label = "PEAK",
                active = settings.focusPeakingEnabled,
                accent = Color(settings.focusPeakingColor.hexColor),
                onClick = { onUpdateSettings { it.copy(focusPeakingEnabled = !it.focusPeakingEnabled) } }
            )
            DeckToggleChip(
                label = "ZEBRA",
                active = settings.zebraEnabled,
                accent = ProColors.Crimson,
                onClick = { onUpdateSettings { it.copy(zebraEnabled = !it.zebraEnabled) } }
            )
            DeckToggleChip(
                label = "FALSE COLOR",
                active = settings.falseColorEnabled,
                accent = ProColors.Emerald,
                onClick = { onUpdateSettings { it.copy(falseColorEnabled = !it.falseColorEnabled) } }
            )
            DeckToggleChip(
                label = "RATIO ${settings.aspectRatio.label}",
                active = settings.aspectRatio != AspectRatioOption.RATIO_4_3,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = AspectRatioOption.entries[(s.aspectRatio.ordinal + 1) % AspectRatioOption.entries.size]
                        s.copy(aspectRatio = next)
                    }
                }
            )
            DeckToggleChip(
                label = if (settings.timerSeconds == 0) "TIMER OFF" else "TIMER ${settings.timerSeconds}S",
                active = settings.timerSeconds > 0,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = when (s.timerSeconds) {
                            0 -> 3
                            3 -> 10
                            else -> 0
                        }
                        s.copy(timerSeconds = next)
                    }
                }
            )
        }

        // Row 1: HUD, Super-Res MFSR, Cinema Guide, LOG & Hardware Pro Switches
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            DeckToggleChip(
                label = "GRID ${settings.gridOverlay.label.uppercase()}",
                active = settings.gridOverlay != GridOverlay.NONE,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = GridOverlay.entries[(s.gridOverlay.ordinal + 1) % GridOverlay.entries.size]
                        s.copy(gridOverlay = next)
                    }
                }
            )
            DeckToggleChip(
                label = "2-AXIS LEVEL",
                active = settings.levelerEnabled,
                accent = ProColors.Emerald,
                onClick = { onUpdateSettings { it.copy(levelerEnabled = !it.levelerEnabled) } }
            )
            DeckToggleChip(
                label = "HISTO",
                active = settings.histogramEnabled,
                accent = ProColors.Cyan,
                onClick = { onUpdateSettings { it.copy(histogramEnabled = !it.histogramEnabled) } }
            )
            DeckToggleChip(
                label = "SUPER-RES",
                active = settings.superResZoomEnabled,
                accent = ProColors.Cyan,
                onClick = { onUpdateSettings { it.copy(superResZoomEnabled = !it.superResZoomEnabled) } }
            )
            DeckToggleChip(
                label = "LOG",
                active = settings.logProfileEnabled,
                accent = ProColors.AmberBright,
                onClick = { onUpdateSettings { it.copy(logProfileEnabled = !it.logProfileEnabled) } }
            )
            DeckToggleChip(
                label = "GUIDE ${settings.cinemaGuide.label.uppercase()}",
                active = settings.cinemaGuide != CinemaGuide.NONE,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = CinemaGuide.entries[(s.cinemaGuide.ordinal + 1) % CinemaGuide.entries.size]
                        s.copy(cinemaGuide = next)
                    }
                }
            )
            if (supportsRaw) {
                DeckToggleChip(
                    label = "DNG RAW",
                    active = settings.rawSaveEnabled,
                    accent = ProColors.Amber,
                    onClick = { onUpdateSettings { it.copy(rawSaveEnabled = !it.rawSaveEnabled) } }
                )
            }
            DeckToggleChip(
                label = if (supportsOis) "OIS" else "EIS",
                active = settings.stabilizationEnabled,
                accent = ProColors.Emerald,
                onClick = { onUpdateSettings { it.copy(stabilizationEnabled = !it.stabilizationEnabled) } }
            )
            DeckToggleChip(
                label = "SPLIT AE/AF",
                active = settings.splitAeAfEnabled,
                accent = ProColors.AmberBright,
                onClick = onToggleSplitAeAf
            )
            DeckToggleChip(
                label = "PEAK ${settings.focusPeakingColor.label.uppercase()}",
                active = settings.focusPeakingEnabled,
                accent = Color(settings.focusPeakingColor.hexColor),
                onClick = {
                    onUpdateSettings { s ->
                        val next = FocusPeakingColor.entries[
                            (s.focusPeakingColor.ordinal + 1) % FocusPeakingColor.entries.size
                        ]
                        s.copy(focusPeakingColor = next)
                    }
                }
            )
            DeckToggleChip(
                label = "VOL SHUTTER",
                active = settings.volumeShutterEnabled,
                accent = ProColors.Cyan,
                onClick = { onUpdateSettings { it.copy(volumeShutterEnabled = !it.volumeShutterEnabled) } }
            )
            DeckToggleChip(
                label = "SELFIE FLASH",
                active = settings.screenFlashSelfieEnabled,
                accent = ProColors.AmberBright,
                onClick = { onUpdateSettings { it.copy(screenFlashSelfieEnabled = !it.screenFlashSelfieEnabled) } }
            )

            // Sensor & Optical Diagnostics Trigger
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ProColors.CyanSoft)
                    .border(0.75.dp, ProColors.Cyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .clickable { onOpenHardwareInfo() }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = "Hardware Diagnostics",
                    tint = ProColors.Cyan,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "HW INFO",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.Cyan
                )
            }
        }

        // Row 2: Contextual Cinema Video / Long Exposure / AEB Controls
        when (settings.captureMode) {
            CaptureMode.VIDEO -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CINE",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = ProColors.TextMuted
                    )
                    VideoFps.entries.forEach { fps ->
                        DeckToggleChip(
                            label = fps.label.uppercase(),
                            active = settings.videoFps == fps,
                            accent = ProColors.Amber,
                            onClick = { onUpdateSettings { it.copy(videoFps = fps) } }
                        )
                    }
                    VideoResolution.entries.forEach { res ->
                        DeckToggleChip(
                            label = res.label.uppercase(),
                            active = settings.videoResolution == res,
                            accent = ProColors.Cyan,
                            onClick = { onUpdateSettings { it.copy(videoResolution = res) } }
                        )
                    }
                    DeckToggleChip(
                        label = "180° RULE",
                        active = settings.shutter180RuleEnabled,
                        accent = ProColors.AmberBright,
                        onClick = {
                            onUpdateSettings { it.copy(shutter180RuleEnabled = !it.shutter180RuleEnabled) }
                        }
                    )
                    DeckToggleChip(
                        label = if (settings.recordAudioEnabled) "MIC ON" else "MIC OFF",
                        active = settings.recordAudioEnabled,
                        accent = ProColors.Emerald,
                        onClick = {
                            onUpdateSettings { it.copy(recordAudioEnabled = !it.recordAudioEnabled) }
                        }
                    )
                }
            }
            CaptureMode.LONG_EXP -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "STYLE",
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                            color = ProColors.TextMuted
                        )
                        LongExposureStyle.entries.forEach { style ->
                            DeckToggleChip(
                                label = style.label.uppercase(),
                                active = settings.longExposureStyle == style,
                                accent = ProColors.Cyan,
                                onClick = { onUpdateSettings { it.copy(longExposureStyle = style) } }
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FRAMES",
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                            color = ProColors.TextMuted
                        )
                        StepperMiniButton(
                            label = "−",
                            enabled = settings.longExposureFrames > 4,
                            onClick = {
                                onUpdateSettings {
                                    it.copy(longExposureFrames = (it.longExposureFrames - 1).coerceIn(4, 10))
                                }
                            }
                        )
                        Text(
                            text = "${settings.longExposureFrames.coerceIn(4, 10)}F",
                            style = ProTextStyles.TelemetryMono.copy(fontSize = 11.sp),
                            color = ProColors.AmberBright
                        )
                        StepperMiniButton(
                            label = "+",
                            enabled = settings.longExposureFrames < 10,
                            onClick = {
                                onUpdateSettings {
                                    it.copy(longExposureFrames = (it.longExposureFrames + 1).coerceIn(4, 10))
                                }
                            }
                        )
                    }
                }
            }
            CaptureMode.AEB -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AEB 3-FRAME BRACKET STEP",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = ProColors.TextMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3).forEach { step ->
                            DeckToggleChip(
                                label = "±$step EV",
                                active = settings.aebEvStep == step,
                                accent = ProColors.Emerald,
                                onClick = { onUpdateSettings { it.copy(aebEvStep = step) } }
                            )
                        }
                    }
                }
            }
            else -> Unit
        }

        // Row 2b: A -> B Focus Pull Controls (Cinema Video & Pro modes)
        if (settings.captureMode == CaptureMode.VIDEO || settings.captureMode == CaptureMode.PRO) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FOCUS PULL",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextMuted
                )
                val aLabel = focusPullPointA?.let { "A:${(it * 100).roundToInt()}%" } ?: "SET A"
                val bLabel = focusPullPointB?.let { "B:${(it * 100).roundToInt()}%" } ?: "SET B"
                DeckToggleChip(
                    label = aLabel,
                    active = focusPullPointA != null,
                    accent = ProColors.Cyan,
                    onClick = onSetFocusPullPointA
                )
                DeckToggleChip(
                    label = bLabel,
                    active = focusPullPointB != null,
                    accent = ProColors.Cyan,
                    onClick = onSetFocusPullPointB
                )
                val canPull = focusPullPointA != null && focusPullPointB != null
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            when {
                                isFocusPulling -> ProColors.Crimson.copy(alpha = 0.22f)
                                canPull -> ProColors.AmberSoft
                                else -> ProColors.SurfaceMuted
                            }
                        )
                        .border(
                            0.75.dp,
                            when {
                                isFocusPulling -> ProColors.Crimson
                                canPull -> ProColors.Amber
                                else -> ProColors.Hairline
                            },
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onRunFocusPull() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = if (isFocusPulling) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = "Run Focus Pull",
                        tint = when {
                            isFocusPulling -> ProColors.Crimson
                            canPull -> ProColors.AmberBright
                            else -> ProColors.TextMuted
                        },
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (isFocusPulling) "STOP PULL" else "PULL A→B",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = when {
                            isFocusPulling -> ProColors.Crimson
                            canPull -> ProColors.AmberBright
                            else -> ProColors.TextMuted
                        }
                    )
                }
            }
        }

        // Row 2c: Intervalometer Controls (Photo Modes)
        if (settings.captureMode != CaptureMode.VIDEO) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "INTVL",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextMuted
                )
                listOf(0, 2, 5, 10, 30).forEach { sec ->
                    DeckToggleChip(
                        label = if (sec == 0) "OFF" else "${sec}S",
                        active = settings.intervalSeconds == sec,
                        accent = ProColors.Amber,
                        onClick = { onUpdateSettings { it.copy(intervalSeconds = sec) } }
                    )
                }
                Text(
                    text = "SHOTS",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextMuted
                )
                listOf(5, 10, 20, 0).forEach { maxShots ->
                    DeckToggleChip(
                        label = if (maxShots == 0) "∞" else "$maxShots",
                        active = settings.intervalMaxShots == maxShots,
                        accent = ProColors.Cyan,
                        onClick = { onUpdateSettings { it.copy(intervalMaxShots = maxShots) } }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isIntervalRunning) ProColors.Crimson.copy(alpha = 0.22f) else ProColors.Emerald.copy(alpha = 0.16f))
                        .border(
                            0.75.dp,
                            if (isIntervalRunning) ProColors.Crimson else ProColors.Emerald,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onToggleIntervalometer() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = if (isIntervalRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (isIntervalRunning) "Stop Intervalometer" else "Start Intervalometer",
                        tint = if (isIntervalRunning) ProColors.Crimson else ProColors.Emerald,
                        modifier = Modifier.size(12.dp)
                    )
                    val targetTxt = if (settings.intervalMaxShots <= 0) "∞" else "${settings.intervalMaxShots}"
                    Text(
                        text = if (isIntervalRunning) "STOP ($intervalShotsTaken/$targetTxt)" else "START",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = if (isIntervalRunning) ProColors.Crimson else ProColors.Emerald
                    )
                }
            }
        }

        // Row 3: C1 / C2 / C3 Custom Camera Memory Banks
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            banks.forEach { bank ->
                MemoryBankSlotPill(
                    bank = bank,
                    isActive = activeBankSlot == bank.slotIndex,
                    onRecall = { onRecallBank(bank.slotIndex) },
                    onSave = { onSaveBank(bank.slotIndex) },
                    onClear = { onClearBank(bank.slotIndex) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoryBankSlotPill(
    bank: CustomCameraBank,
    isActive: Boolean,
    onRecall: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        isActive -> ProColors.Amber
        bank.isSaved -> ProColors.HairlineStrong
        else -> ProColors.Hairline
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) ProColors.AmberSoft else ProColors.Elevated)
            .border(0.75.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .combinedClickable(
                    onClick = onRecall,
                    onLongClick = { if (bank.isSaved) onClear() }
                )
                .padding(vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (bank.isSaved) ProColors.Amber else ProColors.HairlineStrong)
            )
            Column {
                Text(
                    text = bank.name,
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 10.sp),
                    color = if (isActive) ProColors.AmberBright else ProColors.TextPrimary
                )
                Text(
                    text = if (bank.isSaved) bank.settings.captureMode.badge else "EMPTY",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 7.sp),
                    color = if (bank.isSaved) ProColors.Cyan else ProColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ProColors.SurfaceMuted)
                .clickable { onSave() }
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkAdd,
                contentDescription = "Save to ${bank.name}",
                tint = ProColors.Amber,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun StepperMiniButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(ProColors.SurfaceMuted)
            .border(0.75.dp, ProColors.HairlineStrong, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text = label,
            style = ProTextStyles.TelemetryMono.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = if (enabled) ProColors.TextPrimary else ProColors.TextMuted
        )
    }
}

@Composable
private fun DeckToggleChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val fg = if (active) accent else ProColors.TextSecondary
    Text(
        text = label,
        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(
                0.75.dp,
                if (active) accent.copy(alpha = 0.55f) else ProColors.Hairline,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp)
    )
}

/**
 * Modal bottom sheet presenting full Camera2 sensor & optical hardware diagnostics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HardwareInfoModalSheet(
    selectedLens: LensInfo?,
    allLenses: List<LensInfo>,
    stabilizationEnabled: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ProColors.Elevated,
        contentColor = ProColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SENSOR & OPTICAL DIAGNOSTICS",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 11.sp, letterSpacing = 1.sp),
                        color = ProColors.Amber
                    )
                    Text(
                        text = selectedLens?.let {
                            "${it.displayLabel} · Camera ID ${it.cameraId}" +
                                if (it.isFrontFacing) " (Front)" else " (Rear)"
                        } ?: "No active sensor",
                        style = ProTextStyles.TelemetryReadoutLarge,
                        color = ProColors.TextPrimary
                    )
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(ProColors.SurfaceMuted)
                        .clickable { onDismiss() }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close hardware diagnostics",
                        tint = ProColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (selectedLens != null) {
                val levelColor = when (selectedLens.hardwareLevel) {
                    HardwareLevel.LEVEL_3, HardwareLevel.FULL -> ProColors.Emerald
                    HardwareLevel.LIMITED -> ProColors.Amber
                    HardwareLevel.LEGACY, HardwareLevel.EXTERNAL -> ProColors.Crimson
                }
                val mp = (selectedLens.activeArrayWidth.toLong() * selectedLens.activeArrayHeight.toLong()) / 1_000_000f
                val maxCapture = selectedLens.captureSizes.firstOrNull()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DiagnosticBadge("HAL ${selectedLens.hardwareLevel.name}", levelColor)
                    DiagnosticBadge(
                        if (selectedLens.supportsRaw) "12-BIT RAW DNG" else "NO RAW",
                        if (selectedLens.supportsRaw) ProColors.Amber else ProColors.TextMuted
                    )
                    DiagnosticBadge(
                        if (selectedLens.supportsOis) {
                            if (stabilizationEnabled) "OIS ACTIVE" else "OIS READY"
                        } else {
                            "NO OIS"
                        },
                        if (selectedLens.supportsOis && stabilizationEnabled) ProColors.Emerald else ProColors.TextSecondary
                    )
                    selectedLens.deviceTuningTag?.takeIf { it.isNotBlank() }?.let { tag ->
                        DiagnosticBadge(tag.uppercase(), ProColors.Cyan)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DiagnosticTile(
                            title = "ACTIVE ARRAY",
                            value = String.format(Locale.US, "%.1f MP", mp),
                            detail = "${selectedLens.activeArrayWidth} × ${selectedLens.activeArrayHeight}",
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticTile(
                            title = "OPTICS",
                            value = "${selectedLens.equivalent35mm}mm eq",
                            detail = String.format(
                                Locale.US,
                                "%.2fmm · f/%.1f",
                                selectedLens.focalLengthMm,
                                selectedLens.aperture
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DiagnosticTile(
                            title = "ISO BOUNDS",
                            value = "${selectedLens.isoRange.first} – ${selectedLens.isoRange.last}",
                            detail = if (selectedLens.supportsManualSensor) "Manual Sensor OK" else "AE Managed",
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticTile(
                            title = "SHUTTER BOUNDS",
                            value = "${ProSettingsFormatter.formatShutter(selectedLens.exposureTimeRangeNs.first)} – " +
                                ProSettingsFormatter.formatShutter(selectedLens.exposureTimeRangeNs.last),
                            detail = "EV ${selectedLens.exposureCompensationRange.first}..+${selectedLens.exposureCompensationRange.last}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DiagnosticTile(
                            title = "FOCUS & ZOOM",
                            value = String.format(Locale.US, "%.1fx MAX ZOOM", selectedLens.maxZoom),
                            detail = if (selectedLens.supportsManualFocus) {
                                String.format(Locale.US, "MF %.1f Diopters", selectedLens.minFocusDistanceDiopters)
                            } else {
                                "Fixed Focus"
                            },
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticTile(
                            title = "MAX CAPTURE",
                            value = maxCapture?.let { "${it.width} × ${it.height}" } ?: "N/A",
                            detail = "Orientation ${selectedLens.sensorOrientation}°",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (allLenses.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "DISCOVERED CAMERAS (${allLenses.size})",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.TextMuted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allLenses.forEach { lens ->
                        val isCurrent = lens.cameraId == selectedLens?.cameraId
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isCurrent) ProColors.AmberSoft else ProColors.SurfaceMuted)
                                .border(
                                    0.75.dp,
                                    if (isCurrent) ProColors.Amber else ProColors.Hairline,
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${lens.displayLabel} (${lens.equivalent35mm}mm)",
                                style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                                color = if (isCurrent) ProColors.AmberBright else ProColors.TextPrimary
                            )
                            Text(
                                text = "ID ${lens.cameraId} · ${lens.hardwareLevel.name}",
                                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                                color = ProColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticBadge(label: String, accent: Color) {
    Text(
        text = label,
        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
        color = accent,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(0.75.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun DiagnosticTile(
    title: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ProColors.Obsidian)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
            color = ProColors.TextMuted
        )
        Text(
            text = value,
            style = ProTextStyles.TelemetryMono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = ProColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = detail,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
            color = ProColors.Cyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
