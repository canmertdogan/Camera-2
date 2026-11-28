package com.camera20.pro.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.FlashMode
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LensInfo
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.ProSettingsFormatter
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.domain.model.WhiteBalancePreset
import com.camera20.pro.graphics.ProCameraGLSurfaceView
import com.camera20.pro.ui.components.CinemaGuideOverlay
import com.camera20.pro.ui.components.FilterAndTuneBar
import com.camera20.pro.ui.components.FocusReticleOverlay
import com.camera20.pro.ui.components.HardwareInfoModalSheet
import com.camera20.pro.ui.components.HistogramView
import com.camera20.pro.ui.components.HorizonLevelOverlay
import com.camera20.pro.ui.components.ProFlagshipDeck
import com.camera20.pro.ui.components.ProRotaryDial
import com.camera20.pro.ui.components.RotaryDialMath
import com.camera20.pro.ui.components.SplitCompareOverlay
import com.camera20.pro.ui.components.SplitMeteringReticleOverlay
import com.camera20.pro.ui.components.ViewfinderGridOverlay
import com.camera20.pro.ui.components.rememberPhotoThumbnail
import com.camera20.pro.ui.state.CameraUiState
import com.camera20.pro.ui.state.ManualControlTab
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    uiState: CameraUiState,
    onSurfaceReady: (ProCameraGLSurfaceView) -> Unit,
    onHistogramUpdated: (HistogramData) -> Unit,
    onSelectLens: (LensInfo) -> Unit,
    onSelectMode: (CaptureMode) -> Unit,
    onUpdateSettings: ((ProSettings) -> ProSettings) -> Unit,
    onSelectPreset: (FilterPreset) -> Unit,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onResetAdjustments: () -> Unit,
    onSelectManualTab: (ManualControlTab?) -> Unit,
    onToggleFilterDrawer: () -> Unit,
    onToggleTuneSheet: () -> Unit,
    onToggleColoristDrawer: () -> Unit,
    onSelectCustomLut: (CubeLutData?) -> Unit,
    onImportCubeLut: (Uri) -> Unit,
    onSaveRecipe: (String) -> Unit,
    onApplyRecipe: (UserFilmRecipe) -> Unit,
    onDeleteRecipe: (String) -> Unit,
    onToggleProOptions: () -> Unit,
    onCycleHistogramMode: () -> Unit,
    onToggleSplitAeAf: () -> Unit,
    onMoveSplitMetering: (Float, Float, Boolean) -> Unit,
    onToggleIntervalometer: () -> Unit,
    onSetFocusPullPointA: () -> Unit,
    onSetFocusPullPointB: () -> Unit,
    onRunFocusPull: () -> Unit,
    onSaveBank: (Int) -> Unit,
    onRecallBank: (Int) -> Unit,
    onClearBank: (Int) -> Unit,
    onToggleHardwareInfo: () -> Unit,
    onTapViewfinder: (Float, Float) -> Unit,
    onToggleAeAfLock: () -> Unit,
    onSetZoom: (Float) -> Unit,
    onToggleSplitCompare: () -> Unit,
    onSetSplitComparePosition: (Float) -> Unit,
    onCapture: () -> Unit,
    onFlipCamera: () -> Unit,
    onOpenGallery: () -> Unit,
    onDismissStatus: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestZoom by rememberUpdatedState(uiState.settings.zoomRatio)
    val maxZoom by rememberUpdatedState(uiState.selectedLens?.maxZoom ?: 8.0f)
    val latestOnTap by rememberUpdatedState(onTapViewfinder)
    val latestOnZoom by rememberUpdatedState(onSetZoom)
    val latestMode by rememberUpdatedState(uiState.settings.captureMode)
    val latestIsRecording by rememberUpdatedState(uiState.isRecordingVideo)
    val latestSplitActive by rememberUpdatedState(uiState.isSplitCompareActive)
    val latestOnSelectMode by rememberUpdatedState(onSelectMode)
    val haptic = LocalHapticFeedback.current
    var swipeAccum by remember { mutableFloatStateOf(0f) }

    val cubePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCubeLut(uri)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ProColors.Obsidian)
    ) {
        // 1. Live OpenGL ES 3.0 Viewfinder Surface + Pinch-to-Zoom & Tap-to-Focus
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        latestOnTap(offset.x / w, offset.y / h)
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            val next = (latestZoom * zoom).coerceIn(1.0f, maxZoom.coerceAtLeast(1.0f))
                            latestOnZoom(next)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeAccum = 0f },
                        onDragEnd = { swipeAccum = 0f },
                        onDragCancel = { swipeAccum = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            if (latestSplitActive || latestIsRecording) return@detectHorizontalDragGestures
                            swipeAccum += dragAmount
                            if (kotlin.math.abs(swipeAccum) > 130f) {
                                val modes = CaptureMode.entries
                                val curIdx = modes.indexOf(latestMode).coerceAtLeast(0)
                                val step = if (swipeAccum < 0f) 1 else -1
                                val nextIdx = (curIdx + step).coerceIn(0, modes.lastIndex)
                                if (nextIdx != curIdx) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelectMode(modes[nextIdx])
                                }
                                swipeAccum = 0f
                            }
                        }
                    )
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    ProCameraGLSurfaceView(ctx, onHistogramUpdated).also { view ->
                        onSurfaceReady(view)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            ViewfinderGridOverlay(
                gridOverlay = uiState.settings.gridOverlay,
                aspectRatio = uiState.settings.aspectRatio
            )

            CinemaGuideOverlay(
                cinemaGuide = uiState.settings.cinemaGuide,
                deviceRotationDegrees = uiState.levelState.deviceRotationDegrees
            )

            HorizonLevelOverlay(
                levelState = uiState.levelState,
                enabled = uiState.settings.levelerEnabled
            )

            FocusReticleOverlay(
                focusPoint = uiState.focusPoint,
                aeAfLocked = uiState.settings.aeAfLocked,
                evCompensation = uiState.settings.evCompensation,
                evStep = uiState.selectedLens?.exposureCompensationStep ?: (1f / 3f),
                onToggleLock = onToggleAeAfLock
            )

            SplitMeteringReticleOverlay(
                meteringPoint = uiState.meteringPoint,
                enabled = uiState.settings.splitAeAfEnabled,
                onMoveMetering = onMoveSplitMetering
            )

            if (uiState.isSplitCompareActive) {
                SplitCompareOverlay(
                    splitPosition = uiState.splitComparePosition,
                    onSplitPositionChange = onSetSplitComparePosition
                )
            }
        }

        // Shutter flash pulse
        val flashAlpha by animateFloatAsState(
            targetValue = if (uiState.captureFlashPulse) 0.55f else 0f,
            animationSpec = tween(durationMillis = 140),
            label = "shutterFlash"
        )
        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha))
            )
        }

        // Countdown overlay
        AnimatedVisibility(
            visible = uiState.countdownRemaining > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(ProColors.GlassBackdrop)
                    .border(1.5.dp, ProColors.Amber, CircleShape)
            ) {
                Text(
                    text = uiState.countdownRemaining.toString(),
                    style = ProTextStyles.TelemetryReadoutLarge.copy(fontSize = 48.sp),
                    color = ProColors.Amber
                )
            }
        }

        // 2. Top Telemetry & Quick Controls Chrome
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopQuickControlBar(
                settings = uiState.settings,
                selectedLens = uiState.selectedLens,
                hasFlash = uiState.selectedLens?.hasFlash == true,
                isSplitCompareActive = uiState.isSplitCompareActive,
                isProOptionsOpen = uiState.isProOptionsOpen,
                activeBankSlot = uiState.activeBankSlot,
                onUpdateSettings = onUpdateSettings,
                onToggleSplitCompare = onToggleSplitCompare,
                onToggleProOptions = onToggleProOptions
            )

            AnimatedVisibility(
                visible = uiState.isProOptionsOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                ProFlagshipDeck(
                    settings = uiState.settings,
                    selectedLens = uiState.selectedLens,
                    customBanks = uiState.customBanks,
                    activeBankSlot = uiState.activeBankSlot,
                    isIntervalRunning = uiState.isIntervalRunning,
                    intervalShotsTaken = uiState.intervalShotsTaken,
                    focusPullPointA = uiState.focusPullPointA,
                    focusPullPointB = uiState.focusPullPointB,
                    isFocusPulling = uiState.isFocusPulling,
                    onUpdateSettings = onUpdateSettings,
                    onToggleSplitAeAf = onToggleSplitAeAf,
                    onToggleIntervalometer = onToggleIntervalometer,
                    onSetFocusPullPointA = onSetFocusPullPointA,
                    onSetFocusPullPointB = onSetFocusPullPointB,
                    onRunFocusPull = onRunFocusPull,
                    onSaveBank = onSaveBank,
                    onRecallBank = onRecallBank,
                    onClearBank = onClearBank,
                    onOpenHardwareInfo = onToggleHardwareInfo
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ExposureTelemetryPill(
                    uiState = uiState
                )

                if (uiState.settings.histogramEnabled) {
                    HistogramView(
                        histogram = uiState.histogram,
                        mode = uiState.settings.histogramViewMode,
                        onCycleMode = onCycleHistogramMode
                    )
                }
            }

            // Cinema Video Tally & Audio VU Meter Bar
            if (uiState.settings.captureMode == CaptureMode.VIDEO) {
                CinemaAudioAndTallyRow(
                    isRecording = uiState.isRecordingVideo,
                    recordingDurationMs = uiState.recordingDurationMs,
                    recordAudioEnabled = uiState.settings.recordAudioEnabled,
                    hasAudioPermission = uiState.hasAudioPermission,
                    normalizedPeak = uiState.audioNormalizedPeak,
                    dbLevel = uiState.audioDbLevel,
                    videoSpecLabel = "${uiState.settings.videoResolution.label} · ${uiState.settings.videoFps.label}",
                    onToggleMic = {
                        onUpdateSettings { it.copy(recordAudioEnabled = !it.recordAudioEnabled) }
                    }
                )
            }

            // Intervalometer Progress Badge
            if (uiState.isIntervalRunning) {
                val maxLabel = if (uiState.settings.intervalMaxShots <= 0) "∞" else "${uiState.settings.intervalMaxShots}"
                val countdownTxt = if (uiState.intervalNextCountdownSec > 0) {
                    " · ${uiState.intervalNextCountdownSec}s"
                } else {
                    " · SHOOT"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ProColors.GlassPanel)
                        .border(0.75.dp, ProColors.Emerald.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable { onToggleIntervalometer() }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ProColors.Emerald)
                    )
                    Text(
                        text = "INT ${uiState.intervalShotsTaken}/$maxLabel$countdownTxt",
                        style = ProTextStyles.TelemetryMono.copy(fontWeight = FontWeight.Bold),
                        color = ProColors.Emerald
                    )
                    Text(
                        text = "TAP TO STOP",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = ProColors.TextSecondary
                    )
                }
            }

            // Transient status or error banner
            val bannerText = uiState.errorMessage ?: uiState.statusBanner
            val isError = uiState.errorMessage != null
            AnimatedVisibility(
                visible = !bannerText.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = bannerText.orEmpty(),
                    style = ProTextStyles.TelemetryMono,
                    color = if (isError) ProColors.Crimson else ProColors.AmberBright,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ProColors.GlassPanel)
                        .border(
                            0.75.dp,
                            if (isError) ProColors.Crimson.copy(alpha = 0.6f) else ProColors.Amber.copy(alpha = 0.5f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { if (isError) onDismissError() else onDismissStatus() }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // 3. Bottom Pro Control Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    color = ProColors.Obsidian.copy(alpha = 0.72f)
                )
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Expandable Filter / Tune / Colorist Drawer
            AnimatedVisibility(
                visible = uiState.isFilterDrawerOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                FilterAndTuneBar(
                    selectedPreset = uiState.selectedPreset,
                    adjustments = uiState.adjustments,
                    isTuneExpanded = uiState.isTuneSheetOpen,
                    isColoristExpanded = uiState.isColoristDrawerOpen,
                    availableLuts = uiState.availableLuts,
                    activeLut = uiState.activeLut,
                    userRecipes = uiState.userRecipes,
                    onToggleTuneExpanded = onToggleTuneSheet,
                    onToggleColoristExpanded = onToggleColoristDrawer,
                    onSelectPreset = onSelectPreset,
                    onUpdateAdjustments = onUpdateAdjustments,
                    onResetToPreset = onResetAdjustments,
                    onSelectLut = onSelectCustomLut,
                    onImportCubeLut = { cubePickerLauncher.launch(arrayOf("*/*")) },
                    onSaveRecipe = onSaveRecipe,
                    onApplyRecipe = onApplyRecipe,
                    onDeleteRecipe = onDeleteRecipe,
                    compactMode = true
                )
            }

            // Expandable Tactile Manual Rotary Dial
            AnimatedVisibility(
                visible = uiState.activeManualControl != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val activeTab = uiState.activeManualControl
                if (activeTab != null) {
                    ProRotaryDial(
                        tab = activeTab,
                        settings = uiState.settings,
                        telemetry = uiState.telemetry,
                        selectedLens = uiState.selectedLens,
                        onUpdateSettings = onUpdateSettings,
                        onClose = { onSelectManualTab(null) }
                    )
                }
            }

            // Lens Selector + 2x Lossless + Zoom Pill + Auto Reset + AE/AF Lock Row
            LensAndZoomBar(
                lenses = uiState.lenses,
                selectedLens = uiState.selectedLens,
                settings = uiState.settings,
                superResActive = uiState.settings.superResZoomEnabled &&
                    uiState.settings.zoomRatio >= 1.8f &&
                    uiState.settings.captureMode == CaptureMode.AUTO_PLUS,
                onSelectLens = onSelectLens,
                onSetZoom = onSetZoom,
                onResetAuto = {
                    onUpdateSettings { s ->
                        s.copy(
                            isoAuto = true,
                            shutterAuto = true,
                            focusAuto = true,
                            evCompensation = 0,
                            aeAfLocked = false
                        )
                    }
                },
                onToggleAeAfLock = onToggleAeAfLock
            )

            // Manual Parameter Chips + Filter Toggle
            ManualChipsAndFilterRow(
                uiState = uiState,
                onSelectManualTab = onSelectManualTab,
                onToggleFilterDrawer = onToggleFilterDrawer
            )

            // Capture Mode Switcher
            CaptureModeStrip(
                activeMode = uiState.settings.captureMode,
                isRecordingVideo = uiState.isRecordingVideo,
                onSelectMode = onSelectMode
            )

            // Shutter Row: Latest Photo Thumbnail | Mechanical Pro Shutter | Flip Camera
            ShutterDeckRow(
                uiState = uiState,
                onCapture = onCapture,
                onFlipCamera = onFlipCamera,
                onOpenGallery = onOpenGallery
            )
        }

        // Front-camera low-light soft screen fill flash overlay
        if (uiState.isScreenFlashOverlayVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFF8EE))
            )
        }

        if (uiState.isHardwareInfoOpen) {
            HardwareInfoModalSheet(
                selectedLens = uiState.selectedLens,
                allLenses = uiState.lenses,
                stabilizationEnabled = uiState.settings.stabilizationEnabled,
                onDismiss = onToggleHardwareInfo
            )
        }
    }
}

@Composable
private fun CinemaAudioAndTallyRow(
    isRecording: Boolean,
    recordingDurationMs: Long,
    recordAudioEnabled: Boolean,
    hasAudioPermission: Boolean,
    normalizedPeak: Float,
    dbLevel: Float,
    videoSpecLabel: String,
    onToggleMic: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recPulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recDotAlpha"
    )

    val totalSec = (recordingDurationMs / 1000L).coerceAtLeast(0L)
    val recTimeText = String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // REC Tally Pill or Cinema Standby Spec
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (isRecording) ProColors.Crimson.copy(alpha = 0.22f) else ProColors.GlassBackdrop)
                .border(
                    0.75.dp,
                    if (isRecording) ProColors.Crimson else ProColors.Hairline,
                    RoundedCornerShape(9.dp)
                )
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            if (isRecording) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ProColors.Crimson.copy(alpha = dotAlpha))
                )
                Text(
                    text = "REC $recTimeText",
                    style = ProTextStyles.TelemetryMono.copy(fontWeight = FontWeight.Bold),
                    color = ProColors.Crimson
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = ProColors.AmberBright,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = videoSpecLabel,
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.AmberBright
                )
            }
        }

        // Live Audio VU Meter Bar
        val micActive = recordAudioEnabled && hasAudioPermission
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(ProColors.GlassBackdrop)
                .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(9.dp))
                .clickable { onToggleMic() }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = if (micActive) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = "Microphone status",
                tint = if (micActive) ProColors.Emerald else ProColors.TextMuted,
                modifier = Modifier.size(13.dp)
            )
            if (micActive) {
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ProColors.SurfaceMuted)
                ) {
                    val fillFrac = normalizedPeak.coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction = fillFrac)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(ProColors.Emerald, ProColors.Amber, ProColors.Crimson)
                                )
                            )
                    )
                }
                Text(
                    text = String.format(Locale.US, "%+.0fdB", dbLevel),
                    style = ProTextStyles.TelemetryMono.copy(fontSize = 9.sp),
                    color = if (dbLevel > -6f) ProColors.Crimson else ProColors.TextSecondary
                )
            } else {
                Text(
                    text = if (!recordAudioEnabled) "MIC OFF" else "NO MIC PERM",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                    color = ProColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun TopQuickControlBar(
    settings: ProSettings,
    selectedLens: LensInfo?,
    hasFlash: Boolean,
    isSplitCompareActive: Boolean,
    isProOptionsOpen: Boolean,
    activeBankSlot: Int?,
    onUpdateSettings: ((ProSettings) -> ProSettings) -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleProOptions: () -> Unit
) {
    val hasActiveProTool = settings.focusPeakingEnabled ||
        settings.zebraEnabled ||
        settings.falseColorEnabled ||
        settings.splitAeAfEnabled ||
        settings.intervalSeconds > 0 ||
        activeBankSlot != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ProColors.GlassBackdrop)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasFlash) {
            val flashIcon = when (settings.flashMode) {
                FlashMode.OFF -> Icons.Rounded.FlashOff
                FlashMode.AUTO -> Icons.Rounded.FlashAuto
                FlashMode.ON -> Icons.Rounded.FlashOn
                FlashMode.TORCH -> Icons.Rounded.FlashlightOn
            }
            QuickIconChip(
                icon = flashIcon,
                label = settings.flashMode.label.uppercase(),
                active = settings.flashMode != FlashMode.OFF,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = FlashMode.entries[(s.flashMode.ordinal + 1) % FlashMode.entries.size]
                        s.copy(flashMode = next)
                    }
                }
            )
        } else {
            QuickIconChip(
                icon = Icons.Rounded.Timer,
                label = if (settings.timerSeconds == 0) "TMR" else "${settings.timerSeconds}S",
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

        QuickIconChip(
            icon = Icons.Rounded.AutoAwesome,
            label = "AI+",
            active = settings.magicEnhanceEnabled,
            accent = ProColors.Cyan,
            onClick = { onUpdateSettings { it.copy(magicEnhanceEnabled = !it.magicEnhanceEnabled) } }
        )

        if (selectedLens?.supportsHighResMode == true) {
            val mpLabel = "${selectedLens.maxMegapixels.roundToInt()}MP"
            QuickTextChip(
                label = mpLabel,
                active = settings.highRes108MpEnabled,
                accent = ProColors.AmberBright,
                onClick = { onUpdateSettings { it.copy(highRes108MpEnabled = !it.highRes108MpEnabled) } }
            )
        } else {
            QuickTextChip(
                label = settings.aspectRatio.label,
                active = settings.aspectRatio != AspectRatioOption.RATIO_4_3,
                accent = ProColors.Amber,
                onClick = {
                    onUpdateSettings { s ->
                        val next = AspectRatioOption.entries[(s.aspectRatio.ordinal + 1) % AspectRatioOption.entries.size]
                        s.copy(aspectRatio = next)
                    }
                }
            )
        }

        QuickIconChip(
            icon = Icons.Rounded.Compare,
            label = "SPLIT",
            active = isSplitCompareActive,
            accent = ProColors.Amber,
            onClick = onToggleSplitCompare
        )

        val toolsLabel = activeBankSlot?.let { "C$it" } ?: "TOOLS"
        QuickIconChip(
            icon = Icons.Rounded.GridOn,
            label = toolsLabel,
            active = isProOptionsOpen || hasActiveProTool,
            accent = if (hasActiveProTool && !isProOptionsOpen) ProColors.Amber else ProColors.Cyan,
            onClick = onToggleProOptions
        )
    }
}

@Composable
private fun QuickIconChip(
    icon: ImageVector,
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
            .background(if (active) accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(
                0.75.dp,
                if (active) accent.copy(alpha = 0.55f) else ProColors.Hairline,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
            color = fg
        )
    }
}

@Composable
private fun QuickTextChip(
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

@Composable
private fun ExposureTelemetryPill(
    uiState: CameraUiState
) {
    val t = uiState.telemetry
    val s = uiState.settings
    val shutter = ProSettingsFormatter.formatShutter(if (s.shutterAuto) t.exposureTimeNs else s.exposureTimeNs)
    val iso = if (s.isoAuto) t.iso else s.iso
    val eqMm = uiState.selectedLens?.equivalent35mm ?: t.focalLengthMm.roundToInt()
    val aperture = String.format(Locale.US, "f/%.1f", t.aperture)

    val oisActive = (uiState.selectedLens?.supportsOis == true && s.stabilizationEnabled) || t.isStabilized

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ProColors.GlassBackdrop)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = "$shutter · ISO $iso · $aperture · ${eqMm}mm",
            style = ProTextStyles.TelemetryMono,
            color = ProColors.TextPrimary
        )
        if (s.highRes108MpEnabled && uiState.selectedLens?.supportsHighResMode == true) {
            Text(
                text = "${uiState.selectedLens.maxMegapixels.roundToInt()}MP",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = ProColors.AmberBright,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ProColors.AmberSoft)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        if (oisActive) {
            Text(
                text = "OIS",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                color = ProColors.Emerald,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ProColors.Emerald.copy(alpha = 0.16f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        Text(
            text = t.focusState,
            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
            color = if (s.aeAfLocked) ProColors.Amber else ProColors.Cyan
        )
    }
}

@Composable
private fun LensAndZoomBar(
    lenses: List<LensInfo>,
    selectedLens: LensInfo?,
    settings: ProSettings,
    superResActive: Boolean,
    onSelectLens: (LensInfo) -> Unit,
    onSetZoom: (Float) -> Unit,
    onResetAuto: () -> Unit,
    onToggleAeAfLock: () -> Unit
) {
    val zoomRatio = settings.zoomRatio
    val aeAfLocked = settings.aeAfLocked
    val hasManualOverrides = !settings.isoAuto ||
        !settings.shutterAuto ||
        !settings.focusAuto ||
        settings.evCompensation != 0 ||
        aeAfLocked

    val showInSensor2x = selectedLens?.supportsInSensor2xZoom == true &&
        lenses.none { it.displayLabel == "2x" }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Lens selector pills + virtual 2x lossless crop pill on high-res sensors (e.g. 108MP HM2)
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(ProColors.Elevated)
                .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(14.dp))
                .padding(3.dp)
        ) {
            lenses.forEach { lens ->
                val isWideWith2xActive = lens.displayLabel == "1x" &&
                    lens.cameraId == selectedLens?.cameraId &&
                    showInSensor2x &&
                    zoomRatio >= 1.8f
                val isSelected = lens.cameraId == selectedLens?.cameraId && !isWideWith2xActive
                Text(
                    text = lens.displayLabel,
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 10.sp),
                    color = if (isSelected) ProColors.Obsidian else ProColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (isSelected) ProColors.Amber else Color.Transparent)
                        .clickable {
                            if (lens.cameraId == selectedLens?.cameraId) {
                                onSetZoom(1.0f)
                            } else {
                                onSelectLens(lens)
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
                if (lens.displayLabel == "1x" && showInSensor2x) {
                    val is2xActive = lens.cameraId == selectedLens?.cameraId && zoomRatio >= 1.8f
                    Text(
                        text = "2x",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 10.sp),
                        color = if (is2xActive) ProColors.Obsidian else ProColors.TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (is2xActive) ProColors.Amber else Color.Transparent)
                            .clickable {
                                if (lens.cameraId != selectedLens?.cameraId) {
                                    onSelectLens(lens)
                                }
                                onSetZoom(if (is2xActive) 1.0f else 2.0f)
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (zoomRatio > 1.04f && !(showInSensor2x && zoomRatio in 1.95f..2.05f)) {
                val zoomLabel = if (superResActive) {
                    String.format(Locale.US, "%.1fx SR", zoomRatio)
                } else {
                    String.format(Locale.US, "%.1fx", zoomRatio)
                }
                val zoomColor = if (superResActive) ProColors.Cyan else ProColors.Amber
                Text(
                    text = zoomLabel,
                    style = ProTextStyles.TelemetryMono,
                    color = zoomColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(zoomColor.copy(alpha = 0.18f))
                        .border(0.75.dp, zoomColor, RoundedCornerShape(10.dp))
                        .clickable { onSetZoom(1.0f) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (hasManualOverrides) {
                Text(
                    text = "AUTO",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = ProColors.Cyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ProColors.CyanSoft)
                        .border(0.75.dp, ProColors.Cyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .clickable { onResetAuto() }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (aeAfLocked) ProColors.AmberSoft else ProColors.Elevated)
                    .border(
                        0.75.dp,
                        if (aeAfLocked) ProColors.Amber else ProColors.Hairline,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { onToggleAeAfLock() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = if (aeAfLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = "AE/AF Lock",
                    tint = if (aeAfLocked) ProColors.Amber else ProColors.TextSecondary,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = if (aeAfLocked) "LOCK" else "AE/AF",
                    style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                    color = if (aeAfLocked) ProColors.Amber else ProColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun ManualChipsAndFilterRow(
    uiState: CameraUiState,
    onSelectManualTab: (ManualControlTab?) -> Unit,
    onToggleFilterDrawer: () -> Unit
) {
    val s = uiState.settings
    val t = uiState.telemetry
    val evStep = uiState.selectedLens?.exposureCompensationStep ?: (1f / 3f)

    val tabs = buildList {
        add(ManualControlTab.ISO)
        add(ManualControlTab.SHUTTER)
        add(ManualControlTab.FOCUS)
        add(ManualControlTab.WB)
        add(ManualControlTab.EV)
        if (s.captureMode == CaptureMode.PORTRAIT) {
            add(ManualControlTab.BOKEH)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            tabs.forEach { tab ->
                val isSelected = uiState.activeManualControl == tab
                val isManualOverride = when (tab) {
                    ManualControlTab.ISO -> !s.isoAuto
                    ManualControlTab.SHUTTER -> !s.shutterAuto
                    ManualControlTab.FOCUS -> !s.focusAuto
                    ManualControlTab.WB -> s.whiteBalancePreset != WhiteBalancePreset.AUTO
                    ManualControlTab.EV -> s.evCompensation != 0
                    ManualControlTab.BOKEH -> true
                }
                val valueLabel = when (tab) {
                    ManualControlTab.ISO -> if (s.isoAuto) "${t.iso}" else "${s.iso}"
                    ManualControlTab.SHUTTER -> ProSettingsFormatter.formatShutter(
                        if (s.shutterAuto) t.exposureTimeNs else s.exposureTimeNs
                    )
                    ManualControlTab.FOCUS -> if (s.focusAuto) "AF" else "MF"
                    ManualControlTab.WB -> if (s.whiteBalancePreset == WhiteBalancePreset.AUTO) "AWB" else "${s.kelvin}K"
                    ManualControlTab.EV -> ProSettingsFormatter.formatEv(s.evCompensation, evStep).removeSuffix(" EV")
                    ManualControlTab.BOKEH -> RotaryDialMath.formatBokehAperture(s.portraitBokehStrength)
                }

                val accent = when {
                    isSelected -> ProColors.Amber
                    isManualOverride -> ProColors.AmberBright
                    else -> ProColors.TextSecondary
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isSelected) ProColors.AmberSoft else ProColors.Elevated)
                        .border(
                            0.75.dp,
                            if (isSelected) ProColors.Amber else ProColors.Hairline,
                            RoundedCornerShape(9.dp)
                        )
                        .clickable { onSelectManualTab(tab) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = tab.label,
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                        color = if (isSelected) ProColors.Amber else ProColors.TextMuted
                    )
                    Text(
                        text = valueLabel,
                        style = ProTextStyles.TelemetryMono.copy(fontSize = 10.sp),
                        color = accent
                    )
                }
            }
        }

        // Filter, Tune & Colorist Drawer button
        val presetAccent = Color(uiState.selectedPreset.accentHex)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (uiState.isFilterDrawerOpen) ProColors.AmberSoft else ProColors.Elevated)
                .border(
                    0.75.dp,
                    if (uiState.isFilterDrawerOpen) ProColors.Amber else presetAccent.copy(alpha = 0.6f),
                    RoundedCornerShape(10.dp)
                )
                .clickable { onToggleFilterDrawer() }
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.FilterVintage,
                contentDescription = "Filters and Colorist",
                tint = presetAccent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = uiState.activeLut?.name?.uppercase() ?: uiState.selectedPreset.name.uppercase(),
                style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                color = ProColors.TextPrimary
            )
        }
    }
}

@Composable
private fun CaptureModeStrip(
    activeMode: CaptureMode,
    isRecordingVideo: Boolean,
    onSelectMode: (CaptureMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CaptureMode.entries.forEach { mode ->
            val selected = mode == activeMode
            val accent = when (mode) {
                CaptureMode.VIDEO -> if (isRecordingVideo) ProColors.Crimson else ProColors.AmberBright
                CaptureMode.AUTO_PLUS, CaptureMode.LONG_EXP -> ProColors.Cyan
                CaptureMode.AEB -> ProColors.Emerald
                CaptureMode.RAW -> ProColors.AmberBright
                else -> ProColors.Amber
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = mode.label,
                    style = ProTextStyles.BadgeLabel.copy(
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (selected) accent else ProColors.TextSecondary
                )
                if (selected) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterDeckRow(
    uiState: CameraUiState,
    onCapture: () -> Unit,
    onFlipCamera: () -> Unit,
    onOpenGallery: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val latestThumbnail = rememberPhotoThumbnail(uiState.latestPhoto?.uriString, targetSizePx = 140)
    val canFlip = uiState.lenses.any { it.isFrontFacing } &&
        uiState.lenses.any { !it.isFrontFacing } &&
        !uiState.isRecordingVideo

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Latest Photo/Video Thumbnail -> Darkroom Gallery Studio
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ProColors.Elevated)
                .border(1.dp, ProColors.HairlineStrong, RoundedCornerShape(12.dp))
                .clickable(enabled = !uiState.isRecordingVideo) { onOpenGallery() }
        ) {
            if (latestThumbnail != null) {
                Image(
                    bitmap = latestThumbnail,
                    contentDescription = "Latest media",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (uiState.latestPhoto?.isVideo == true) {
                    Text(
                        text = "VID",
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 7.sp),
                        color = ProColors.TextPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ProColors.Crimson.copy(alpha = 0.9f))
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Open gallery studio",
                    tint = ProColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Mechanical Pro Shutter / Video Record-Stop Button
        ProShutterButton(
            isCapturing = uiState.isCapturing,
            isCountdownActive = uiState.countdownRemaining > 0,
            isRecordingVideo = uiState.isRecordingVideo,
            isIntervalRunning = uiState.isIntervalRunning,
            mode = uiState.settings.captureMode,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onCapture()
            }
        )

        // Flip Camera button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(ProColors.Elevated)
                .border(1.dp, ProColors.HairlineStrong, CircleShape)
                .clickable(enabled = canFlip) { onFlipCamera() }
        ) {
            Icon(
                imageVector = Icons.Rounded.Cameraswitch,
                contentDescription = "Flip camera",
                tint = if (canFlip) ProColors.TextPrimary else ProColors.TextMuted,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun ProShutterButton(
    isCapturing: Boolean,
    isCountdownActive: Boolean,
    isRecordingVideo: Boolean,
    isIntervalRunning: Boolean,
    mode: CaptureMode,
    onClick: () -> Unit
) {
    val ringColor = when {
        isRecordingVideo || mode == CaptureMode.VIDEO -> ProColors.Crimson
        isIntervalRunning -> ProColors.Emerald
        mode == CaptureMode.AUTO_PLUS || mode == CaptureMode.LONG_EXP -> ProColors.Cyan
        mode == CaptureMode.AEB -> ProColors.Emerald
        mode == CaptureMode.NIGHT -> ProColors.AmberBright
        mode == CaptureMode.RAW -> ProColors.Amber
        else -> ProColors.TextPrimary
    }

    val infiniteTransition = rememberInfiniteTransition(label = "shutterSpinner")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )

    val innerScale by animateFloatAsState(
        targetValue = if (isCapturing) 0.78f else 1.0f,
        animationSpec = tween(durationMillis = 120),
        label = "innerScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .clickable { onClick() }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 3.dp.toPx()
            val radius = (size.minDimension - strokeW) / 2f
            drawCircle(
                color = ringColor.copy(alpha = if (isCapturing) 0.25f else 0.9f),
                radius = radius,
                style = Stroke(width = strokeW)
            )

            if (isCapturing || isCountdownActive) {
                drawArc(
                    color = ProColors.Amber,
                    startAngle = spinAngle,
                    sweepAngle = 115f,
                    useCenter = false,
                    style = Stroke(width = strokeW + 1.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            if (isRecordingVideo || isIntervalRunning) {
                val squareSize = (radius - 6.dp.toPx()) * 0.95f
                val corner = 6.dp.toPx()
                drawRoundRect(
                    color = if (isRecordingVideo) ProColors.Crimson else ProColors.Emerald,
                    topLeft = Offset(
                        x = center.x - squareSize / 2f,
                        y = center.y - squareSize / 2f
                    ),
                    size = Size(squareSize, squareSize),
                    cornerRadius = CornerRadius(corner, corner)
                )
            } else {
                val discRadius = (radius - 6.dp.toPx()) * innerScale
                val discColor = when {
                    mode == CaptureMode.VIDEO -> ProColors.Crimson
                    isCountdownActive -> ProColors.Crimson
                    else -> ProColors.TextPrimary
                }
                drawCircle(
                    color = discColor,
                    radius = discRadius
                )
            }
        }
    }
}
