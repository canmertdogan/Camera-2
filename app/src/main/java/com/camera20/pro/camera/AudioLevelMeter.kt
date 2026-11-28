package com.camera20.pro.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Real-time microphone VU meter powered by [AudioRecord] for Cinema Video mode.
 * Safely degrades to silent (`0f` peak / `-60f` dB) when `RECORD_AUDIO` permission is
 * absent or audio hardware is busy.
 */
class AudioLevelMeter(private val context: Context) {

    private val _normalizedPeak = MutableStateFlow(0f)
    val normalizedPeak: StateFlow<Float> = _normalizedPeak.asStateFlow()

    private val _dbLevel = MutableStateFlow(AudioMeterMath.MIN_DB)
    val dbLevel: StateFlow<Float> = _dbLevel.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private var meterJob: Job? = null
    private var activeRecorder: AudioRecord? = null
    private var generation: Long = 0L

    fun start() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context.applicationContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            resetSilentState()
            return
        }

        val currentGen: Long
        synchronized(lock) {
            if (_isRunning.value && meterJob?.isActive == true) {
                return
            }
            stopLocked(resetOutput = false)
            currentGen = ++generation
            _isRunning.value = true

            meterJob = scope.launch {
                runMeterLoop(currentGen)
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            generation++
            stopLocked(resetOutput = true)
        }
    }

    private fun stopLocked(resetOutput: Boolean) {
        meterJob?.cancel()
        meterJob = null

        val recorder = activeRecorder
        activeRecorder = null
        safeReleaseRecorder(recorder)

        _isRunning.value = false
        if (resetOutput) {
            _normalizedPeak.value = 0f
            _dbLevel.value = AudioMeterMath.MIN_DB
        }
    }

    private fun resetSilentState() {
        _isRunning.value = false
        _normalizedPeak.value = 0f
        _dbLevel.value = AudioMeterMath.MIN_DB
    }

    @SuppressLint("MissingPermission")
    private fun runMeterLoop(expectedGen: Long) {
        val created = createAudioRecord()
        if (created == null) {
            synchronized(lock) {
                if (generation == expectedGen) {
                    resetSilentState()
                }
            }
            return
        }

        val (recorder, bufferSizeBytes) = created
        synchronized(lock) {
            if (generation != expectedGen) {
                safeReleaseRecorder(recorder)
                return
            }
            activeRecorder = recorder
        }

        val shortBuffer = ShortArray((bufferSizeBytes / 2).coerceAtLeast(512))
        var smoothedDb = AudioMeterMath.MIN_DB

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("AudioRecord failed to enter recording state")
            }

            while (scope.isActive) {
                val activeGen = synchronized(lock) { generation }
                if (activeGen != expectedGen) break

                val readCount = recorder.read(shortBuffer, 0, shortBuffer.size)
                if (readCount < 0) {
                    break
                }
                if (readCount == 0) {
                    continue
                }

                val (nextDb, nextPeak) = AudioMeterMath.computeSmoothedDbAndPeak(
                    samples = shortBuffer,
                    count = readCount,
                    previousDb = smoothedDb
                )
                smoothedDb = nextDb

                if (synchronized(lock) { generation == expectedGen }) {
                    _dbLevel.value = nextDb
                    _normalizedPeak.value = nextPeak
                }
            }
        } catch (_: SecurityException) {
            // Permission revoked mid-stream
        } catch (_: IllegalStateException) {
            // Audio hardware busy or stopped concurrently
        } catch (_: IllegalArgumentException) {
        } catch (_: RuntimeException) {
        } finally {
            synchronized(lock) {
                if (activeRecorder === recorder) {
                    activeRecorder = null
                }
                safeReleaseRecorder(recorder)
                if (generation == expectedGen) {
                    resetSilentState()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(): Pair<AudioRecord, Int>? {
        for (sampleRate in SAMPLE_RATES_HZ) {
            val minBytes = try {
                AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            } catch (_: RuntimeException) {
                AudioRecord.ERROR_BAD_VALUE
            }
            if (minBytes <= 0) continue

            val bufferBytes = (minBytes * 2).coerceAtLeast(MIN_BUFFER_BYTES)
            val recorder = try {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
            } catch (_: SecurityException) {
                return null
            } catch (_: UnsupportedOperationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: RuntimeException) {
                null
            }

            if (recorder != null) {
                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                    return recorder to bufferBytes
                }
                safeReleaseRecorder(recorder)
            }
        }
        return null
    }

    private fun safeReleaseRecorder(recorder: AudioRecord?) {
        if (recorder == null) return
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: IllegalStateException) {
        } catch (_: RuntimeException) {
        }
        try {
            recorder.release()
        } catch (_: RuntimeException) {
        }
    }

    private companion object {
        val SAMPLE_RATES_HZ = intArrayOf(44_100, 16_000)
        const val MIN_BUFFER_BYTES = 2048
    }
}

/**
 * Pure PCM-16 RMS/Peak dB and VU normalization math for unit testing and audio metering.
 */
internal object AudioMeterMath {
    const val MIN_DB = -60f
    const val MAX_DB = 0f
    private const val ATTACK_ALPHA = 0.50f
    private const val DECAY_ALPHA = 0.18f
    private const val PCM_FULL_SCALE = 32768.0

    fun computeSmoothedDbAndPeak(
        samples: ShortArray,
        count: Int,
        previousDb: Float
    ): Pair<Float, Float> {
        val safeCount = count.coerceAtMost(samples.size)
        if (safeCount <= 0) {
            return smoothDb(MIN_DB, previousDb)
        }

        var sumSq = 0.0
        var peakAbs = 0
        for (i in 0 until safeCount) {
            val s = samples[i].toInt()
            val absVal = if (s == Short.MIN_VALUE.toInt()) 32768 else abs(s)
            if (absVal > peakAbs) {
                peakAbs = absVal
            }
            val d = s.toDouble()
            sumSq += d * d
        }

        val rmsNorm = (sqrt(sumSq / safeCount) / PCM_FULL_SCALE).toFloat().coerceIn(0f, 1f)
        val peakNorm = (peakAbs / PCM_FULL_SCALE).toFloat().coerceIn(0f, 1f)
        val combinedLevel = max(rmsNorm * 1.414f, peakNorm * 0.85f).coerceIn(0f, 1f)

        val rawDb = if (combinedLevel <= 1e-3f) {
            MIN_DB
        } else {
            (20f * log10(combinedLevel)).coerceIn(MIN_DB, MAX_DB)
        }

        return smoothDb(rawDb, previousDb)
    }

    private fun smoothDb(targetDb: Float, previousDb: Float): Pair<Float, Float> {
        val clampedPrev = previousDb.coerceIn(MIN_DB, MAX_DB)
        val alpha = if (targetDb > clampedPrev) ATTACK_ALPHA else DECAY_ALPHA
        val smoothedDb = (clampedPrev + (targetDb - clampedPrev) * alpha).coerceIn(MIN_DB, MAX_DB)
        val normalizedPeak = ((smoothedDb - MIN_DB) / (MAX_DB - MIN_DB)).coerceIn(0f, 1f)
        return smoothedDb to normalizedPeak
    }
}
