package com.camera20.pro.graphics

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.camera20.pro.domain.model.CaptureRequestSpec
import com.camera20.pro.domain.model.CapturedFrameBundle
import com.camera20.pro.domain.model.CapturedPhoto
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.ProSettingsFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Persists processed JPEG photos (96% quality + complete EXIF metadata) and optional RAW DNG
 * captures to `DCIM/Camera 2.0` via [MediaStore], and reads back recent gallery entries &
 * downsampled review bitmaps.
 */
class MediaStoreSaver(private val context: Context) {

    suspend fun saveProcessedPhoto(
        bitmap: Bitmap,
        dngBytes: ByteArray?,
        bundle: CapturedFrameBundle,
        spec: CaptureRequestSpec
    ): Result<CapturedPhoto> = withContext(Dispatchers.IO) {
        runCatching {
            val timestampMs = System.currentTimeMillis()
            val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timestampMs))
            val baseName = "CAM20_$fileStamp"
            val jpegName = "$baseName.jpg"

            val exifSummary = buildExifSummary(bundle)
            val tempJpeg = File.createTempFile("cam20_", ".jpg", context.cacheDir)
            try {
                FileOutputStream(tempJpeg).use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                        "JPEG compression failed"
                    }
                }
                writeExifMetadata(
                    file = tempJpeg,
                    timestampMs = timestampMs,
                    bundle = bundle,
                    spec = spec,
                    exifSummary = exifSummary
                )

                val jpegUri = runCatching {
                    insertImageAndCopyBytes(
                        displayName = jpegName,
                        mimeType = MIME_JPEG,
                        timestampMs = timestampMs,
                        width = bitmap.width,
                        height = bitmap.height,
                        sourceFile = tempJpeg
                    )
                }.getOrElse {
                    saveToInternalFallback(jpegName, tempJpeg)
                }

                if (dngBytes != null && dngBytes.isNotEmpty()) {
                    runCatching {
                        saveRawDngBytes(
                            displayName = "$baseName.dng",
                            timestampMs = timestampMs,
                            dngBytes = dngBytes
                        )
                    }
                }

                CapturedPhoto(
                    uriString = jpegUri.toString(),
                    displayName = jpegName,
                    timestampMs = timestampMs,
                    width = bitmap.width,
                    height = bitmap.height,
                    presetId = spec.preset.id,
                    exifSummary = exifSummary
                )
            } finally {
                if (tempJpeg.exists()) {
                    tempJpeg.delete()
                }
            }
        }
    }

    suspend fun saveRecordedVideo(
        videoFile: File,
        presetId: String,
        fps: Int,
        resolutionLabel: String,
        durationMs: Long
    ): Result<CapturedPhoto> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoFile.exists() && videoFile.length() > 0L) {
                "Video file missing or empty: ${videoFile.absolutePath}"
            }
            val timestampMs = System.currentTimeMillis()
            val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timestampMs))
            val videoName = "CAM20_VID_$fileStamp.mp4"

            val (metaW, metaH, metaDurMs) = readVideoMetadata(videoFile.absolutePath)
            val resolvedDurationMs = if (durationMs > 0L) durationMs else metaDurMs
            val fallbackDims = parseResolutionDimensions(resolutionLabel)
            val width = if (metaW > 0) metaW else fallbackDims.first
            val height = if (metaH > 0) metaH else fallbackDims.second

            val savedUri = runCatching {
                insertVideoAndCopyBytes(
                    displayName = videoName,
                    timestampMs = timestampMs,
                    width = width,
                    height = height,
                    durationMs = resolvedDurationMs,
                    sourceFile = videoFile
                )
            }.getOrElse {
                saveToInternalFallback(videoName, videoFile)
            }

            if (videoFile.exists()) {
                videoFile.delete()
            }

            val durationText = formatDurationSummary(resolvedDurationMs)
            val summary = "$resolutionLabel | ${fps}fps | $durationText"
            CapturedPhoto(
                uriString = savedUri.toString(),
                displayName = videoName,
                timestampMs = timestampMs,
                width = width,
                height = height,
                presetId = presetId,
                exifSummary = summary,
                isVideo = true,
                durationMs = resolvedDurationMs
            )
        }
    }

    suspend fun deletePhoto(uriString: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                val path = uri.path ?: error("Invalid file URI: $uriString")
                val file = File(path)
                if (file.exists()) {
                    check(file.delete()) { "Failed to delete file: $path" }
                }
            } else {
                val deleted = context.contentResolver.delete(uri, null, null)
                check(deleted > 0) { "MediaStore delete affected 0 rows for $uriString" }
            }
        }
    }

    suspend fun loadRecentPhotos(limit: Int = 60): List<CapturedPhoto> = withContext(Dispatchers.IO) {
        val results = mutableListOf<CapturedPhoto>()
        queryRecentImages(limit, results)
        queryRecentVideos(limit, results)

        if (results.size < limit) {
            loadInternalFallbackPhotos(limit - results.size, results)
        }
        results.sortedByDescending { it.timestampMs }.take(limit)
    }

    private fun queryRecentImages(limit: Int, results: MutableList<CapturedPhoto>) {
        runCatching {
            val resolver = context.contentResolver
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.MIME_TYPE
            )

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.MIME_TYPE} = ?"
            } else {
                @Suppress("DEPRECATION")
                "${MediaStore.Images.Media.DATA} LIKE ? AND ${MediaStore.Images.Media.MIME_TYPE} = ?"
            }
            val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("%$ALBUM_DIR_NAME%", MIME_JPEG)
            } else {
                arrayOf("%/$RELATIVE_ALBUM_PATH/%", MIME_JPEG)
            }

            val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC"

            var count = 0
            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

                while (cursor.moveToNext() && count < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val displayName = cursor.getString(nameCol) ?: "CAM20_$id.jpg"
                    val dateTaken = cursor.getLong(takenCol)
                    val dateAddedSec = cursor.getLong(addedCol)
                    val timestampMs = if (dateTaken > 0L) dateTaken else dateAddedSec * 1000L
                    val width = cursor.getInt(widthCol)
                    val height = cursor.getInt(heightCol)

                    val (presetId, exifSummary) = readExifSummaryFromUri(uri)
                    results += CapturedPhoto(
                        uriString = uri.toString(),
                        displayName = displayName,
                        timestampMs = timestampMs,
                        width = width,
                        height = height,
                        presetId = presetId,
                        exifSummary = exifSummary,
                        isVideo = false,
                        durationMs = 0L
                    )
                    count++
                }
            }
        }
    }

    private fun queryRecentVideos(limit: Int, results: MutableList<CapturedPhoto>) {
        runCatching {
            val resolver = context.contentResolver
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val defaultPreset = FilterCatalog.presets.first().id

            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DATE_TAKEN,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DURATION
            )

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.MIME_TYPE} = ?"
            } else {
                @Suppress("DEPRECATION")
                "${MediaStore.Video.Media.DATA} LIKE ? AND ${MediaStore.Video.Media.MIME_TYPE} = ?"
            }
            val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("%$ALBUM_DIR_NAME%", MIME_MP4)
            } else {
                arrayOf("%/$RELATIVE_ALBUM_PATH/%", MIME_MP4)
            }

            val sortOrder = "${MediaStore.Video.Media.DATE_TAKEN} DESC, ${MediaStore.Video.Media.DATE_ADDED} DESC"

            var count = 0
            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (cursor.moveToNext() && count < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val displayName = cursor.getString(nameCol) ?: "CAM20_VID_$id.mp4"
                    val dateTaken = cursor.getLong(takenCol)
                    val dateAddedSec = cursor.getLong(addedCol)
                    val timestampMs = if (dateTaken > 0L) dateTaken else dateAddedSec * 1000L
                    val width = cursor.getInt(widthCol)
                    val height = cursor.getInt(heightCol)
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val resLabel = if (max(width, height) >= 3840) "4K" else "1080p"

                    results += CapturedPhoto(
                        uriString = uri.toString(),
                        displayName = displayName,
                        timestampMs = timestampMs,
                        width = width,
                        height = height,
                        presetId = defaultPreset,
                        exifSummary = "$resLabel | ${formatDurationSummary(durationMs)}",
                        isVideo = true,
                        durationMs = durationMs
                    )
                    count++
                }
            }
        }
    }

    suspend fun loadBitmapFromUri(uriString: String, maxEdgePx: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(uriString)
                val resolver = context.contentResolver

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@runCatching null

                val orientation = resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL

                val oriented = applyExifOrientation(decoded, orientation)
                if (oriented !== decoded && !decoded.isRecycled) {
                    decoded.recycle()
                }

                val longest = max(oriented.width, oriented.height)
                if (longest > maxEdgePx && maxEdgePx > 0) {
                    val scale = maxEdgePx.toFloat() / longest.toFloat()
                    val dstW = (oriented.width * scale).roundToInt().coerceAtLeast(1)
                    val dstH = (oriented.height * scale).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(oriented, dstW, dstH, true)
                    if (scaled !== oriented && !oriented.isRecycled) {
                        oriented.recycle()
                    }
                    scaled
                } else {
                    oriented
                }
            }.getOrNull()
        }

    private fun writeExifMetadata(
        file: File,
        timestampMs: Long,
        bundle: CapturedFrameBundle,
        spec: CaptureRequestSpec,
        exifSummary: String
    ) {
        val exif = ExifInterface(file.absolutePath)
        val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(timestampMs))

        @Suppress("DEPRECATION")
        exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, bundle.iso.toString())
        exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, bundle.iso.toString())

        val exposureSeconds = (bundle.exposureTimeNs.coerceAtLeast(1L)) / 1_000_000_000.0
        exif.setAttribute(
            ExifInterface.TAG_EXPOSURE_TIME,
            String.format(Locale.US, "%.8f", exposureSeconds)
        )
        exif.setAttribute(
            ExifInterface.TAG_F_NUMBER,
            String.format(Locale.US, "%.2f", bundle.aperture)
        )
        val focalNum = (bundle.focalLengthMm * 100f).roundToInt().coerceAtLeast(1)
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$focalNum/100")

        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Camera 2.0 (${spec.preset.name})")
        exif.setAttribute(
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            "preset=${spec.preset.id};mode=${spec.mode.label};$exifSummary"
        )
        exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
        exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
        exif.setAttribute(ExifInterface.TAG_DATETIME, exifDate)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.saveAttributes()
    }

    private fun insertImageAndCopyBytes(
        displayName: String,
        mimeType: String,
        timestampMs: Long,
        width: Int,
        height: Int,
        sourceFile: File
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.DATE_TAKEN, timestampMs)
            put(MediaStore.Images.Media.DATE_ADDED, timestampMs / 1000L)
            put(MediaStore.Images.Media.WIDTH, width)
            put(MediaStore.Images.Media.HEIGHT, height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_ALBUM_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                val dir = legacyAlbumDir()
                put(MediaStore.Images.Media.DATA, File(dir, displayName).absolutePath)
            }
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null for $displayName")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open output stream for $uri")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publish = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publish, null, null)
            }
            return uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun saveRawDngBytes(
        displayName: String,
        timestampMs: Long,
        dngBytes: ByteArray
    ) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_DNG)
            put(MediaStore.MediaColumns.DATE_ADDED, timestampMs / 1000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_ALBUM_PATH)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val dir = legacyAlbumDir()
                @Suppress("DEPRECATION")
                put(MediaStore.MediaColumns.DATA, File(dir, displayName).absolutePath)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: return
        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(dngBytes)
                out.flush()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
            }
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun readExifSummaryFromUri(uri: Uri): Pair<String, String> {
        val defaultPreset = FilterCatalog.presets.first().id
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val desc = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION).orEmpty()
                val presetId = desc.split(';')
                    .firstOrNull { it.startsWith("preset=") }
                    ?.substringAfter("preset=")
                    ?.takeIf { it.isNotBlank() }
                    ?: defaultPreset

                val summaryPart = desc.split(';')
                    .lastOrNull()
                    ?.takeIf { it.contains("ISO") || it.contains("mm") }
                if (summaryPart != null) {
                    return@use presetId to summaryPart
                }

                @Suppress("DEPRECATION")
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                val exp = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
                val fNum = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
                val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)

                val parts = buildList {
                    if (exp > 0.0) add(ProSettingsFormatter.formatShutter((exp * 1_000_000_000.0).toLong()))
                    if (fNum > 0.0) add(String.format(Locale.US, "f/%.1f", fNum))
                    if (!iso.isNullOrBlank()) add("ISO $iso")
                    if (focal > 0.0) add("${focal.roundToInt()}mm")
                }
                presetId to parts.joinToString(" | ")
            }
        }.getOrNull() ?: (defaultPreset to "")
    }

    private fun buildExifSummary(bundle: CapturedFrameBundle): String {
        val shutter = ProSettingsFormatter.formatShutter(bundle.exposureTimeNs)
        val aperture = String.format(Locale.US, "f/%.1f", bundle.aperture)
        val focal = "${bundle.focalLengthMm.roundToInt()}mm"
        return "$shutter | $aperture | ISO ${bundle.iso} | $focal"
    }

    private fun insertVideoAndCopyBytes(
        displayName: String,
        timestampMs: Long,
        width: Int,
        height: Int,
        durationMs: Long,
        sourceFile: File
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_MP4)
            put(MediaStore.Video.Media.DATE_TAKEN, timestampMs)
            put(MediaStore.Video.Media.DATE_ADDED, timestampMs / 1000L)
            if (width > 0) put(MediaStore.Video.Media.WIDTH, width)
            if (height > 0) put(MediaStore.Video.Media.HEIGHT, height)
            if (durationMs > 0L) put(MediaStore.Video.Media.DURATION, durationMs)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_ALBUM_PATH)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                val dir = legacyAlbumDir()
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(dir, displayName).absolutePath)
            }
        }

        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore video insert returned null for $displayName")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open output stream for $uri")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publish = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publish, null, null)
            }
            return uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun readVideoMetadata(path: String): Triple<Int, Int, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            Triple(w, h, dur)
        } catch (_: Throwable) {
            Triple(0, 0, 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun parseResolutionDimensions(resolutionLabel: String): Pair<Int, Int> =
        if (resolutionLabel.contains("4K", ignoreCase = true) || resolutionLabel.contains("2160")) {
            3840 to 2160
        } else {
            1920 to 1080
        }

    private fun formatDurationSummary(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private fun saveToInternalFallback(displayName: String, sourceFile: File): Uri {
        val dir = File(context.filesDir, "camera20_gallery").apply {
            if (!exists()) mkdirs()
        }
        val dest = File(dir, displayName)
        sourceFile.copyTo(dest, overwrite = true)
        return Uri.fromFile(dest)
    }

    private fun loadInternalFallbackPhotos(
        remainingLimit: Int,
        out: MutableList<CapturedPhoto>
    ) {
        if (remainingLimit <= 0) return
        val dir = File(context.filesDir, "camera20_gallery")
        if (!dir.exists() || !dir.isDirectory) return
        val defaultPreset = FilterCatalog.presets.first().id
        val files = dir.listFiles { f ->
            f.isFile && (f.name.endsWith(".jpg", ignoreCase = true) || f.name.endsWith(".mp4", ignoreCase = true))
        }?.sortedByDescending { it.lastModified() } ?: return

        for (file in files.take(remainingLimit)) {
            val uri = Uri.fromFile(file)
            if (file.name.endsWith(".mp4", ignoreCase = true)) {
                val (w, h, dur) = readVideoMetadata(file.absolutePath)
                val resLabel = if (max(w, h) >= 3840) "4K" else "1080p"
                out += CapturedPhoto(
                    uriString = uri.toString(),
                    displayName = file.name,
                    timestampMs = file.lastModified(),
                    width = w,
                    height = h,
                    presetId = defaultPreset,
                    exifSummary = "$resLabel | ${formatDurationSummary(dur)}",
                    isVideo = true,
                    durationMs = dur
                )
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val (presetId, exifSummary) = readExifSummaryFromUri(uri)
                out += CapturedPhoto(
                    uriString = uri.toString(),
                    displayName = file.name,
                    timestampMs = file.lastModified(),
                    width = bounds.outWidth.coerceAtLeast(0),
                    height = bounds.outHeight.coerceAtLeast(0),
                    presetId = presetId,
                    exifSummary = exifSummary,
                    isVideo = false,
                    durationMs = 0L
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyAlbumDir(): File {
        val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        return File(dcim, ALBUM_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    private fun computeInSampleSize(srcWidth: Int, srcHeight: Int, maxEdgePx: Int): Int {
        var inSampleSize = 1
        if (maxEdgePx <= 0) return 1
        var longest = max(srcWidth, srcHeight)
        while (longest / 2 >= maxEdgePx) {
            inSampleSize *= 2
            longest /= 2
        }
        return inSampleSize
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    companion object {
        private const val ALBUM_DIR_NAME = "Camera 2.0"
        private const val RELATIVE_ALBUM_PATH = "DCIM/$ALBUM_DIR_NAME"
        private const val JPEG_QUALITY = 96
        private const val MIME_JPEG = "image/jpeg"
        private const val MIME_MP4 = "video/mp4"
        private const val MIME_DNG = "image/x-adobe-dng"
    }
}
