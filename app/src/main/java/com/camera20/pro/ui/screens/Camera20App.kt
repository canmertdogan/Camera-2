package com.camera20.pro.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.ui.state.CameraViewModel
import com.camera20.pro.ui.theme.Camera20Theme
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles

@Composable
fun Camera20App(
    viewModel: CameraViewModel = viewModel()
) {
    Camera20Theme {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val uiState by viewModel.uiState.collectAsState()

        val requiredPermissions = remember { buildRequiredPermissions() }
        var hasPromptedOnce by remember { mutableStateOf(false) }
        var hasPromptedAudioInVideo by remember { mutableStateOf(false) }

        val permissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            val cameraGranted = results[Manifest.permission.CAMERA]
                ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED)
            val audioGranted = results[Manifest.permission.RECORD_AUDIO]
                ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED)
            viewModel.onPermissionResult(cameraGranted)
            viewModel.onAudioPermissionResult(audioGranted)
        }

        val audioPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            viewModel.onAudioPermissionResult(granted)
        }

        LaunchedEffect(Unit) {
            val cameraGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            val audioGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (cameraGranted) {
                viewModel.onPermissionResult(true)
                viewModel.onAudioPermissionResult(audioGranted)
            } else if (!hasPromptedOnce) {
                hasPromptedOnce = true
                permissionLauncher.launch(requiredPermissions)
            }
        }

        LaunchedEffect(uiState.settings.captureMode, uiState.hasCameraPermission) {
            if (uiState.hasCameraPermission &&
                uiState.settings.captureMode == CaptureMode.VIDEO &&
                uiState.settings.recordAudioEnabled
            ) {
                val audioGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (audioGranted) {
                    viewModel.onAudioPermissionResult(true)
                } else if (!hasPromptedAudioInVideo) {
                    hasPromptedAudioInVideo = true
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleResume()
                    Lifecycle.Event.ON_PAUSE -> viewModel.onLifecyclePause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        BackHandler(enabled = uiState.showGalleryStudio) {
            viewModel.closeGallery()
        }

        val hostView = LocalView.current
        val latestVolumeShutterActive by rememberUpdatedState(
            uiState.hasCameraPermission && !uiState.showGalleryStudio && uiState.settings.volumeShutterEnabled
        )
        DisposableEffect(hostView) {
            val keyListener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
                if (!latestVolumeShutterActive) return@OnUnhandledKeyEventListenerCompat false
                val isVolumeKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
                if (!isVolumeKey) return@OnUnhandledKeyEventListenerCompat false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    viewModel.onVolumeKeyShutter()
                }
                true
            }
            ViewCompat.addOnUnhandledKeyEventListener(hostView, keyListener)
            onDispose {
                ViewCompat.removeOnUnhandledKeyEventListener(hostView, keyListener)
            }
        }

        if (!uiState.hasCameraPermission) {
            PermissionRationaleScreen(
                onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                onOpenSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                }
            )
            return@Camera20Theme
        }

        AnimatedContent(
            targetState = uiState.showGalleryStudio,
            transitionSpec = {
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
            },
            label = "cameraGalleryTransition"
        ) { showStudio ->
            if (showStudio) {
                GalleryStudioScreen(
                    uiState = uiState,
                    onClose = { viewModel.closeGallery() },
                    onSelectPhoto = { photo -> viewModel.selectGalleryPhoto(photo) },
                    onUpdateGrade = { preset, adjustments ->
                        viewModel.updateGalleryGrade(preset, adjustments)
                    },
                    onUndoEdit = { viewModel.undoGalleryEdit() },
                    onRedoEdit = { viewModel.redoGalleryEdit() },
                    onRequestDelete = { viewModel.requestDeleteGalleryPhoto() },
                    onConfirmDelete = { viewModel.confirmDeleteGalleryPhoto() },
                    onDismissDelete = { viewModel.dismissDeleteGalleryPhoto() },
                    onImportCubeLut = { uri -> viewModel.importCubeLut(uri) },
                    onSaveRecipe = { name -> viewModel.saveCurrentAsRecipe(name, fromGallery = true) },
                    onApplyRecipe = { recipe -> viewModel.applyRecipe(recipe) },
                    onDeleteRecipe = { id -> viewModel.deleteRecipe(id) },
                    onSplitPosChange = { pos -> viewModel.setGallerySplitPos(pos) },
                    onSaveCopy = { viewModel.saveGalleryEditCopy() },
                    onDismissStatus = { viewModel.dismissStatusBanner() }
                )
            } else {
                CameraScreen(
                    uiState = uiState,
                    onSurfaceReady = { surfaceView -> viewModel.attachSurface(surfaceView) },
                    onHistogramUpdated = { histogram -> viewModel.onHistogramUpdated(histogram) },
                    onSelectLens = { lens -> viewModel.selectLens(lens) },
                    onSelectMode = { mode -> viewModel.selectMode(mode) },
                    onUpdateSettings = { transform -> viewModel.updateSettings(transform) },
                    onSelectPreset = { preset -> viewModel.selectPreset(preset) },
                    onUpdateAdjustments = { transform -> viewModel.updateAdjustments(transform) },
                    onResetAdjustments = { viewModel.resetAdjustmentsToPreset() },
                    onSelectManualTab = { tab -> viewModel.selectManualControlTab(tab) },
                    onToggleFilterDrawer = { viewModel.toggleFilterDrawer() },
                    onToggleTuneSheet = { viewModel.toggleTuneSheet() },
                    onToggleColoristDrawer = { viewModel.toggleColoristDrawer() },
                    onSelectCustomLut = { lut -> viewModel.selectCustomLut(lut) },
                    onImportCubeLut = { uri -> viewModel.importCubeLut(uri) },
                    onSaveRecipe = { name -> viewModel.saveCurrentAsRecipe(name, fromGallery = false) },
                    onApplyRecipe = { recipe -> viewModel.applyRecipe(recipe) },
                    onDeleteRecipe = { id -> viewModel.deleteRecipe(id) },
                    onToggleProOptions = { viewModel.toggleProOptions() },
                    onCycleHistogramMode = { viewModel.cycleHistogramMode() },
                    onToggleSplitAeAf = { viewModel.toggleSplitAeAf() },
                    onMoveSplitMetering = { nx, ny, lockAe -> viewModel.onMoveSplitMetering(nx, ny, lockAe) },
                    onToggleIntervalometer = { viewModel.startOrStopIntervalometer() },
                    onSetFocusPullPointA = { viewModel.setFocusPullPointA() },
                    onSetFocusPullPointB = { viewModel.setFocusPullPointB() },
                    onRunFocusPull = { viewModel.runFocusPull() },
                    onSaveBank = { slot -> viewModel.saveCustomBank(slot) },
                    onRecallBank = { slot -> viewModel.recallCustomBank(slot) },
                    onClearBank = { slot -> viewModel.clearCustomBank(slot) },
                    onToggleHardwareInfo = { viewModel.toggleHardwareInfoSheet() },
                    onTapViewfinder = { nx, ny -> viewModel.onTapViewfinder(nx, ny) },
                    onToggleAeAfLock = { viewModel.toggleAeAfLock() },
                    onSetZoom = { zoom -> viewModel.setZoom(zoom) },
                    onToggleSplitCompare = { viewModel.toggleSplitCompare() },
                    onSetSplitComparePosition = { pos -> viewModel.setSplitComparePosition(pos) },
                    onCapture = { viewModel.capture() },
                    onFlipCamera = { viewModel.flipCamera() },
                    onOpenGallery = { viewModel.openGallery() },
                    onDismissStatus = { viewModel.dismissStatusBanner() },
                    onDismissError = { viewModel.dismissError() }
                )
            }
        }
    }
}

@Composable
private fun PermissionRationaleScreen(
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ProColors.Obsidian)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(ProColors.Elevated)
                .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(22.dp))
                .padding(24.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(ProColors.AmberSoft)
                    .border(1.dp, ProColors.Amber, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = ProColors.Amber,
                    modifier = Modifier.size(30.dp)
                )
            }

            Text(
                text = "CAMERA 2.0",
                style = ProTextStyles.TelemetryReadoutLarge.copy(
                    fontSize = 20.sp,
                    letterSpacing = 2.sp
                ),
                color = ProColors.TextPrimary
            )

            Text(
                text = "Camera, microphone, and media permissions are required to drive the live OpenGL ES 3.0 viewfinder, capture multi-frame HDR/Cinema Video, and save to DCIM/Camera 2.0.",
                style = ProTextStyles.TelemetryMono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = ProColors.TextSecondary,
                textAlign = TextAlign.Center
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("CAMERA2 PRO", "3D .CUBE LUT", "CINEMA 4K").forEach { tag ->
                    Text(
                        text = tag,
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = ProColors.Cyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ProColors.CyanSoft)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onRequestPermissions,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ProColors.Amber,
                    contentColor = ProColors.Obsidian
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "ENABLE CAMERA ACCESS",
                    style = ProTextStyles.BadgeLabel.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenSettings() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = ProColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Open System Settings",
                    style = ProTextStyles.TelemetryMono,
                    color = ProColors.TextSecondary
                )
            }
        }
    }
}

private fun buildRequiredPermissions(): Array<String> = buildList {
    add(Manifest.permission.CAMERA)
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.READ_MEDIA_IMAGES)
        add(Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}.toTypedArray()
