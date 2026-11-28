package com.camera20.pro.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.camera20.pro.domain.model.SensorLevelState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Monitors gravity/accelerometer sensors with low-pass smoothing to drive the viewfinder
 * spirit-leveler HUD and quantized device rotation (0, 90, 180, 270) for EXIF orientation.
 */
class SensorOrientationManager(context: Context) {

    private val sensorManager: SensorManager? =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val gravitySensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _levelState = MutableStateFlow(SensorLevelState())
    val levelState: StateFlow<SensorLevelState> = _levelState.asStateFlow()

    private val lock = Any()
    private var isStarted = false
    private var hasSample = false
    private val filteredGravity = FloatArray(3)
    private var lastDeviceRotation = 0

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.values.size < 3) return

            if (!hasSample) {
                filteredGravity[0] = event.values[0]
                filteredGravity[1] = event.values[1]
                filteredGravity[2] = event.values[2]
                hasSample = true
            } else {
                filteredGravity[0] += LOW_PASS_ALPHA * (event.values[0] - filteredGravity[0])
                filteredGravity[1] += LOW_PASS_ALPHA * (event.values[1] - filteredGravity[1])
                filteredGravity[2] += LOW_PASS_ALPHA * (event.values[2] - filteredGravity[2])
            }

            val gx = filteredGravity[0].toDouble()
            val gy = filteredGravity[1].toDouble()
            val gz = filteredGravity[2].toDouble()
            val xyMag = hypot(gx, gy)

            val pitchDegrees = Math.toDegrees(atan2(gz, xyMag)).toFloat()

            val rollDegrees = if (xyMag >= MIN_XY_MAG_FOR_ROLL) {
                Math.toDegrees(atan2(gx, gy)).toFloat()
            } else {
                _levelState.value.rollDegrees
            }

            val quantizedRotation = if (xyMag >= MIN_XY_MAG_FOR_ROTATION) {
                val angle360 = ((Math.toDegrees(atan2(gx, gy)).toFloat() % 360f) + 360f) % 360f
                quantizeWithHysteresis(angle360, lastDeviceRotation)
            } else {
                lastDeviceRotation
            }
            lastDeviceRotation = quantizedRotation

            _levelState.value = SensorLevelState(
                rollDegrees = rollDegrees,
                pitchDegrees = pitchDegrees,
                deviceRotationDegrees = quantizedRotation,
                isLevel = abs(rollDegrees) <= LEVEL_THRESHOLD_DEGREES
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        synchronized(lock) {
            if (isStarted) return
            val manager = sensorManager ?: return
            val sensor = gravitySensor ?: return
            hasSample = false
            isStarted = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!isStarted) return
            sensorManager?.unregisterListener(listener)
            isStarted = false
            hasSample = false
        }
    }

    private fun quantizeWithHysteresis(angle360: Float, current: Int): Int {
        val margin = HYSTERESIS_DEGREES
        return when (current) {
            0 -> if (angle360 < 45f + margin || angle360 > 315f - margin) 0 else snapNearest(angle360)
            90 -> if (angle360 in (45f - margin)..(135f + margin)) 90 else snapNearest(angle360)
            180 -> if (angle360 in (135f - margin)..(225f + margin)) 180 else snapNearest(angle360)
            270 -> if (angle360 in (225f - margin)..(315f + margin)) 270 else snapNearest(angle360)
            else -> snapNearest(angle360)
        }
    }

    private fun snapNearest(angle360: Float): Int = when {
        angle360 < 45f || angle360 >= 315f -> 0
        angle360 < 135f -> 90
        angle360 < 225f -> 180
        else -> 270
    }

    private companion object {
        const val LOW_PASS_ALPHA = 0.18f
        const val LEVEL_THRESHOLD_DEGREES = 1.2f
        const val HYSTERESIS_DEGREES = 6f
        const val MIN_XY_MAG_FOR_ROLL = 0.8
        const val MIN_XY_MAG_FOR_ROTATION = 1.8
    }
}
