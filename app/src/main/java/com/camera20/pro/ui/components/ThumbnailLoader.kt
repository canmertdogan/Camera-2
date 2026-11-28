package com.camera20.pro.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads a downsampled [ImageBitmap] thumbnail for a MediaStore photo URI on [Dispatchers.IO].
 */
@Composable
fun rememberPhotoThumbnail(
    uriString: String?,
    targetSizePx: Int = 180
): ImageBitmap? {
    val context = LocalContext.current
    val state = produceState<ImageBitmap?>(initialValue = null, uriString, targetSizePx) {
        if (uriString.isNullOrBlank()) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            decodeThumbnailBitmap(context, uriString, targetSizePx)?.asImageBitmap()
        }
    }
    return state.value
}

private fun decodeThumbnailBitmap(
    context: Context,
    uriString: String,
    targetSizePx: Int
): Bitmap? = runCatching {
    val uri = Uri.parse(uriString)
    val resolver = context.contentResolver

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        return@runCatching resolver.loadThumbnail(uri, Size(targetSizePx, targetSizePx), null)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(resolver, uri)
        return@runCatching ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val maxDim = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
            val sample = (maxDim / targetSizePx).coerceAtLeast(1)
            decoder.setTargetSampleSize(sample)
        }
    }

    @Suppress("DEPRECATION")
    val id = uri.lastPathSegment?.toLongOrNull()
    if (id != null) {
        @Suppress("DEPRECATION")
        MediaStore.Images.Thumbnails.getThumbnail(
            resolver,
            id,
            MediaStore.Images.Thumbnails.MINI_KIND,
            null
        )
    } else {
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    }
}.getOrNull()
