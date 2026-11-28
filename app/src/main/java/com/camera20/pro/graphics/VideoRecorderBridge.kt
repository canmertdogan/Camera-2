package com.camera20.pro.graphics

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.view.Surface
import java.io.File

/**
 * Hardware H.264/AAC [MediaRecorder] bridge exposing an input [Surface] driven directly by
 * [ProCameraGLRenderer]'s secondary EGL window surface so recorded video captures all real-time
 * GLSL filters, 3D LUTs, Log profile, and color wheels at full bitrate.
 */
class VideoRecorderBridge(private val context: Context) {

    private var mediaRecorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var inputSurface: Surface? = null
    private var isRecording: Boolean = false

    @Synchronized
    fun startRecording(
        width: Int,
        height: Int,
        fps: Int,
        recordAudio: Boolean,
        orientationDegrees: Int
    ): Result<Surface> = runCatching {
        if (isRecording || mediaRecorder != null) {
            releaseRecorder()
        }

        val safeWidth = width.coerceAtLeast(16)
        val safeHeight = height.coerceAtLeast(16)
        val safeFps = fps.coerceIn(15, 120)
        val normalizedOrientation = ((orientationDegrees % 360) + 360) % 360

        val tempMp4 = File.createTempFile("cam20_rec_", ".mp4", context.cacheDir)
        outputFile = tempMp4

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mediaRecorder = recorder

        try {
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)

            var audioAttached = false
            if (recordAudio) {
                audioAttached = try {
                    recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                    true
                } catch (_: SecurityException) {
                    false
                }
            }

            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setOutputFile(tempMp4.absolutePath)

            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            val is4K = safeWidth >= 3840 || safeHeight >= 3840
            val bitrate = if (is4K) BITRATE_4K_BPS else BITRATE_1080P_BPS
            recorder.setVideoEncodingBitRate(bitrate)
            recorder.setVideoFrameRate(safeFps)
            recorder.setVideoSize(safeWidth, safeHeight)

            if (audioAttached) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(AUDIO_BITRATE_BPS)
                recorder.setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
            }

            recorder.setOrientationHint(normalizedOrientation)
            recorder.prepare()

            val surface = recorder.surface
            inputSurface = surface
            recorder.start()
            isRecording = true
            surface
        } catch (t: Throwable) {
            releaseRecorder()
            if (tempMp4.exists()) {
                tempMp4.delete()
            }
            outputFile = null
            throw t
        }
    }

    @Synchronized
    fun stopRecording(): Result<File> = runCatching {
        val recorder = mediaRecorder ?: error("No active MediaRecorder session")
        val file = outputFile ?: error("No output file associated with recording")

        try {
            if (isRecording) {
                recorder.stop()
            }
        } finally {
            isRecording = false
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
            mediaRecorder = null
            inputSurface = null
            outputFile = null
        }

        check(file.exists() && file.length() > 0L) {
            "Recorded video file is missing or empty"
        }
        file
    }

    @Synchronized
    fun release() {
        val file = outputFile
        releaseRecorder()
        if (file != null && file.exists()) {
            file.delete()
        }
        outputFile = null
    }

    private fun releaseRecorder() {
        isRecording = false
        mediaRecorder?.let { rec ->
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        mediaRecorder = null
        inputSurface = null
    }

    companion object {
        private const val BITRATE_1080P_BPS = 35_000_000
        private const val BITRATE_4K_BPS = 70_000_000
        private const val AUDIO_BITRATE_BPS = 192_000
        private const val AUDIO_SAMPLE_RATE_HZ = 48_000
    }
}
