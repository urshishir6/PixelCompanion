package com.pixel.companion.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Detects rapid tablet shaking using accelerometer and optional gyroscope sensors.
 * Safely reports availability when an older or low-cost tablet lacks motion sensors.
 */
class ShakeDetector(
    context: Context,
    private val onShake: () -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    val hasMotionSensors: Boolean
        get() = accelerometer != null || gyroscope != null

    val sensorDescription: String
        get() = buildString {
            append("Accelerometer: ${if (accelerometer != null) "Available" else "Missing"}")
            append(" | Gyroscope: ${if (gyroscope != null) "Available" else "Missing"}")
        }

    private var sensitivity: Float = 0.6f // 0.2 (strict) .. 1.0 (sensitive)
    private val spikeTimestamps = ArrayDeque<Long>()
    private var lastTriggerMillis = 0L
    private var lastAccelMag = SensorManager.GRAVITY_EARTH

    fun setSensitivity(value: Float) {
        sensitivity = value.coerceIn(0.2f, 1.0f)
    }

    fun start() {
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        val now = System.currentTimeMillis()

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                val deltaFromGravity = kotlin.math.abs(mag - SensorManager.GRAVITY_EARTH)
                val deltaFromLast = kotlin.math.abs(mag - lastAccelMag)
                lastAccelMag = mag

                // Threshold scales inversely with sensitivity: ~6.5..14 m/s^2 spike
                val threshold = 14.5f - (sensitivity * 8.0f)
                if (deltaFromGravity > threshold && deltaFromLast > threshold * 0.6f) {
                    recordSpike(now)
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                val rx = event.values[0]
                val ry = event.values[1]
                val rz = event.values[2]
                val angVel = sqrt(rx * rx + ry * ry + rz * rz)
                val gyroThreshold = 7.5f - (sensitivity * 3.5f)
                if (angVel > gyroThreshold) {
                    recordSpike(now)
                }
            }
        }
    }

    private fun recordSpike(now: Long) {
        spikeTimestamps.addLast(now)
        while (spikeTimestamps.isNotEmpty() && now - spikeTimestamps.first() > 950L) {
            spikeTimestamps.removeFirst()
        }
        // Require at least 3 rapid motion spikes within 950ms and 3s cooldown
        if (spikeTimestamps.size >= 3 && now - lastTriggerMillis > 3_000L) {
            lastTriggerMillis = now
            spikeTimestamps.clear()
            onShake()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
