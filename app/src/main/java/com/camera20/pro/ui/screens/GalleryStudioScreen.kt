package com.camera20.pro.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.StrictMode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.camera20.pro.domain.model.CapturedPhoto
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.ui.components.FilterAndTuneBar
import com.camera20.pro.ui.components.SplitCompareOverlay
import com.camera20.pro.ui.components.rememberPhotoThumbnail
import com.camera20.pro.ui.state.CameraUiState
import com.camera20.pro.ui.theme.ProColors
import com.camera20.pro.ui.theme.ProTextStyles
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GalleryStudioScreen(
    uiState: CameraUiState,
    onClose: () -> Unit,
    onSelectPhoto: (CapturedPhoto) -> Unit,
    onUpdateGrade: (FilterPreset, ImageAdjustments) -> Unit,
    onUndoEdit: () -> Unit,
    onRedoEdit: () -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onImportCubeLut: (Uri) -> Unit,
    onSaveRecipe: (String) -> Unit,
    onApplyRecipe: (UserFilmRecipe) -> Unit,
    onDeleteRecipe: (String) -> Unit,
    onSplitPosChange: (Float) -> Unit,
    onSaveCopy: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isTuneExpanded by remember { mutableStateOf(false) }
    var isColoristExpanded by remember { mutableStateOf(false) }
    val selected = uiState.selectedGalleryPhoto
    val isCompareActive = uiState.gallerySplitPos < 0.99f
    val activeGalleryLut = remember(uiState.availableLuts, uiState.galleryAdjustments.customLutId) {
        val lutId = uiState.galleryAdjustments.customLutId
        if (lutId.isNullOrBlank()) null else uiState.availableLuts.firstOrNull { it.id == lutId }
    }

    val cubePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCubeLut(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ProColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Darkroom Studio Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to camera",
                        tint = ProColors.TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = selected?.displayName ?: "DARKROOM STUDIO",
                            style = ProTextStyles.TelemetryMono.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = ProColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (selected?.isVideo == true) {
                            Text(
                                text = "VIDEO",
                                style = ProTextStyles.BadgeLabel.copy(fontSize = 8.sp),
                                color = ProColors.TextPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ProColors.Crimson)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (selected != null) {
                        val stamp = remember(selected.timestampMs) {
                            SimpleDateFormat("MMM d · HH:mm:ss", Locale.US)
                                .format(Date(selected.timestampMs))
                        }
                        Text(
                            text = "$stamp · ${selected.width}×${selected.height}",
                            style = ProTextStyles.BadgeLabel.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            color = ProColors.TextSecondary
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selected != null && !selected.isVideo) {
                    // Undo
                    val canUndo = uiState.galleryUndoStack.isNotEmpty()
                    ToolbarSquareIcon(
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo grade edit",
                        enabled = canUndo,
                        tint = if (canUndo) ProColors.TextPrimary else ProColors.TextMuted,
                        onClick = onUndoEdit
                    )

                    // Redo
                    val canRedo = uiState.galleryRedoStack.isNotEmpty()
                    ToolbarSquareIcon(
                        icon = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Redo grade edit",
                        enabled = canRedo,
                        tint = if (canRedo) ProColors.TextPrimary else ProColors.TextMuted,
                        onClick = onRedoEdit
                    )
                }

                // Delete
                ToolbarSquareIcon(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete item",
                    enabled = selected != null,
                    tint = if (selected != null) ProColors.Crimson else ProColors.TextMuted,
                    onClick = onRequestDelete
                )

                // Share Photo/Video
                ToolbarSquareIcon(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share media",
                    enabled = selected != null,
                    tint = if (selected != null) ProColors.TextPrimary else ProColors.TextMuted,
                    onClick = { selected?.let { shareCapturedMedia(context, it) } }
                )

                if (selected?.isVideo == true) {
                    // Play Video CTA
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ProColors.Amber)
                            .clickable { playCapturedVideo(context, selected) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play video",
                            tint = ProColors.Obsidian,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "PLAY",
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                            color = ProColors.Obsidian
                        )
                    }
                } else {
                    // Compare toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isCompareActive) ProColors.CyanSoft else ProColors.Elevated)
                            .border(
                                0.75.dp,
                                if (isCompareActive) ProColors.Cyan else ProColors.Hairline,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = uiState.gallerySourceBitmap != null) {
                                onSplitPosChange(if (isCompareActive) 1.0f else 0.5f)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compare,
                            contentDescription = "Compare before and after",
                            tint = if (isCompareActive) ProColors.Cyan else ProColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "SPLIT",
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                            color = if (isCompareActive) ProColors.Cyan else ProColors.TextSecondary
                        )
                    }

                    // Save Enhanced Copy CTA
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected != null && !uiState.isSavingGalleryEdit) ProColors.Amber else ProColors.SurfaceMuted
                            )
                            .clickable(enabled = selected != null && !uiState.isSavingGalleryEdit) {
                                onSaveCopy()
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        if (uiState.isSavingGalleryEdit) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = ProColors.Amber
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = "Save enhanced copy",
                                tint = ProColors.Obsidian,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (uiState.isSavingGalleryEdit) "SAVING" else "SAVE",
                            style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                            color = if (uiState.isSavingGalleryEdit) ProColors.Amber else ProColors.Obsidian
                        )
                    }
                }
            }
        }

        // EXIF telemetry pill + transient status banner
        if ((selected != null && selected.exifSummary.isNotBlank()) || !uiState.statusBanner.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selected != null && selected.exifSummary.isNotBlank()) {
                    Text(
                        text = selected.exifSummary,
                        style = ProTextStyles.TelemetryMono,
                        color = ProColors.AmberBright,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ProColors.Elevated)
                            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                AnimatedVisibility(
                    visible = !uiState.statusBanner.isNullOrBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Text(
                        text = uiState.statusBanner.orEmpty(),
                        style = ProTextStyles.BadgeLabel.copy(fontSize = 9.sp),
                        color = ProColors.Emerald,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ProColors.Elevated)
                            .border(0.75.dp, ProColors.Emerald.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .clickable { onDismissStatus() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // 2. Center Preview Canvas with Exact-Aspect Before/After Split Compare (or Video Poster)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val sourceBmp = uiState.gallerySourceBitmap
            val previewBmp = uiState.galleryPreviewBitmap ?: sourceBmp

            when {
                uiState.recentPhotos.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = ProColors.TextMuted,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "No Camera 2.0 media in DCIM/Camera 2.0 yet",
                            style = ProTextStyles.TelemetryMono,
                            color = ProColors.TextSecondary
                        )
                    }
                }
                selected?.isVideo == true && sourceBmp == null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(ProColors.Elevated)
                            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(14.dp))
                            .clickable { playCapturedVideo(context, selected) }
                            .padding(24.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(ProColors.AmberSoft)
                                .border(1.dp, ProColors.Amber, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play video",
                                tint = ProColors.AmberBright,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Text(
                            text = selected.displayName,
                            style = ProTextStyles.TelemetryMono,
                            color = ProColors.TextPrimary
                        )
                    }
                }
                sourceBmp == null || previewBmp == null -> {
                    CircularProgressIndicator(color = ProColors.Amber)
                }
                selected?.isVideo == true -> {
                    val ratio = (sourceBmp.width.toFloat() / sourceBmp.height.coerceAtLeast(1).toFloat())
                        .coerceIn(0.4f, 2.5f)
                    val posterImage = remember(sourceBmp) { sourceBmp.asImageBitmap() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ProColors.Elevated)
                            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(12.dp))
                            .clickable { playCapturedVideo(context, selected) }
                    ) {
                        Image(
                            bitmap = posterImage,
                            contentDescription = selected.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(ProColors.GlassBackdrop)
                                .border(1.5.dp, ProColors.Amber, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play video",
                                tint = ProColors.AmberBright,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
                else -> {
                    SplitPhotoStage(
                        originalBitmap = sourceBmp,
                        gradedBitmap = previewBmp,
                        splitPos = uiState.gallerySplitPos,
                        onSplitPosChange = onSplitPosChange
                    )
                }
            }
        }

        // 3. Recent Camera 2.0 Filmstrip
        if (uiState.recentPhotos.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(uiState.recentPhotos, key = { it.uriString }) { photo ->
                    FilmstripThumbnailItem(
                        photo = photo,
                        isSelected = photo.uriString == selected?.uriString,
                        onClick = { onSelectPhoto(photo) }
                    )
                }
            }
        }

        // 4. Non-Destructive Re-Grading Studio Deck (14 Presets + 17 Tune Sliders + Colorist Studio)
        if (selected != null && !selected.isVideo) {
            FilterAndTuneBar(
                selectedPreset = uiState.galleryPreset,
                adjustments = uiState.galleryAdjustments,
                isTuneExpanded = isTuneExpanded,
                isColoristExpanded = isColoristExpanded,
                availableLuts = uiState.availableLuts,
                activeLut = activeGalleryLut,
                userRecipes = uiState.userRecipes,
                onToggleTuneExpanded = {
                    isTuneExpanded = !isTuneExpanded
                    if (isTuneExpanded) isColoristExpanded = false
                },
                onToggleColoristExpanded = {
                    isColoristExpanded = !isColoristExpanded
                    if (isColoristExpanded) isTuneExpanded = false
                },
                onSelectPreset = { preset ->
                    onUpdateGrade(preset, preset.defaultAdjustments)
                },
                onUpdateAdjustments = { transform ->
                    onUpdateGrade(uiState.galleryPreset, transform(uiState.galleryAdjustments))
                },
                onResetToPreset = {
                    onUpdateGrade(uiState.galleryPreset, uiState.galleryPreset.defaultAdjustments)
                },
                onSelectLut = { lut ->
                    onUpdateGrade(
                        uiState.galleryPreset,
                        uiState.galleryAdjustments.copy(customLutId = lut?.id)
                    )
                },
                onImportCubeLut = { cubePickerLauncher.launch(arrayOf("*/*")) },
                onSaveRecipe = onSaveRecipe,
                onApplyRecipe = onApplyRecipe,
                onDeleteRecipe = onDeleteRecipe,
                compactMode = true,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }

    if (uiState.showDeleteConfirmDialog && selected != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = ProColors.Elevated,
            titleContentColor = ProColors.TextPrimary,
            textContentColor = ProColors.TextSecondary,
            title = {
                Text(
                    text = "Delete ${if (selected.isVideo) "Video" else "Photo"}?",
                    style = ProTextStyles.TelemetryReadoutLarge
                )
            },
            text = {
                Text(
                    text = "Permanently remove ${selected.displayName} from DCIM/Camera 2.0?",
                    style = ProTextStyles.TelemetryMono
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) {
                    Text(
                        text = "DELETE",
                        style = ProTextStyles.BadgeLabel,
                        color = ProColors.Crimson
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text(
                        text = "CANCEL",
                        style = ProTextStyles.BadgeLabel,
                        color = ProColors.TextSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun ToolbarSquareIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(31.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(ProColors.Elevated)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun SplitPhotoStage(
    originalBitmap: Bitmap,
    gradedBitmap: Bitmap,
    splitPos: Float,
    onSplitPosChange: (Float) -> Unit
) {
    val ratio = (originalBitmap.width.toFloat() / originalBitmap.height.coerceAtLeast(1).toFloat())
        .coerceIn(0.4f, 2.5f)
    val originalImage = remember(originalBitmap) { originalBitmap.asImageBitmap() }
    val gradedImage = remember(gradedBitmap) { gradedBitmap.asImageBitmap() }

    Box(
        modifier = Modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(12.dp))
            .background(ProColors.Elevated)
            .border(0.75.dp, ProColors.Hairline, RoundedCornerShape(12.dp))
    ) {
        // Right side: Original un-regraded source
        Image(
            bitmap = originalImage,
            contentDescription = "Original photo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Left side: Camera 2.0 graded output clipped to splitPos
        Image(
            bitmap = gradedImage,
            contentDescription = "Graded preview",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    val splitX = size.width * splitPos.coerceIn(0f, 1f)
                    clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                        this@drawWithContent.drawContent()
                    }
                }
        )

        if (splitPos < 0.99f) {
            SplitCompareOverlay(
                splitPosition = splitPos,
                onSplitPositionChange = onSplitPosChange
            )
        }
    }
}

@Composable
private fun FilmstripThumbnailItem(
    photo: CapturedPhoto,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val thumb = rememberPhotoThumbnail(photo.uriString, targetSizePx = 140)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ProColors.Elevated)
            .border(
                width = if (isSelected) 2.dp else 0.75.dp,
                color = if (isSelected) ProColors.Amber else ProColors.Hairline,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = photo.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth()
                    .background(ProColors.SurfaceMuted)
            )
        }

        if (photo.isVideo) {
            Text(
                text = "VIDEO",
                style = ProTextStyles.BadgeLabel.copy(fontSize = 6.5.sp),
                color = ProColors.TextPrimary,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(ProColors.Crimson.copy(alpha = 0.92f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

private fun shareCapturedMedia(context: Context, photo: CapturedPhoto) {
    val uri = Uri.parse(photo.uriString)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = if (photo.isVideo) "video/mp4" else "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, photo.displayName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    if (uri.scheme == "file") {
        val previousPolicy = StrictMode.getVmPolicy()
        try {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "Share ${photo.displayName}"))
            }
        } finally {
            StrictMode.setVmPolicy(previousPolicy)
        }
    } else {
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share ${photo.displayName}"))
        }
    }
}

private fun playCapturedVideo(context: Context, photo: CapturedPhoto) {
    val uri = Uri.parse(photo.uriString)
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (uri.scheme == "file") {
        val previousPolicy = StrictMode.getVmPolicy()
        try {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
            runCatching { context.startActivity(viewIntent) }
        } finally {
            StrictMode.setVmPolicy(previousPolicy)
        }
    } else {
        runCatching { context.startActivity(viewIntent) }
    }
}
