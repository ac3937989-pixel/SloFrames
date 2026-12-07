package com.cinegrade.camera.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.cos

data class StabilizationOffset(
    val shiftX: Float = 0f,
    val shiftY: Float = 0f,
    val rollRad: Float = 0f,
    val zoomScale: Float = 1f
)

/**
 * Software Gyroscope + Accelerometer Electronic Image Stabilization (EIS).
 * High-pass filters camera angular velocity so intentional panning is preserved
 * while hand tremor and walking shake are canceled in real time.
 */
class AntiShakeStabilizer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) reset()
        }

    @Volatile
    var currentShakeRadPerSec: Float = 0f
        private set

    @Volatile
    var lastGyroX: Float = 0f
        private set

    @Volatile
    var lastGyroY: Float = 0f
        private set

    private var lastTimestampNs = 0L
    private var integratedPitch = 0f
    private var integratedYaw = 0f
    private var integratedRoll = 0f

    // Low-pass follower tracks intentional slow panning
    private var slowPitch = 0f
    private var slowYaw = 0f
    private var slowRoll = 0f

    // Smoothed output compensation
    @Volatile
    private var currentOffset = StabilizationOffset()

    private val lock = Any()

    fun start() {
        reset()
        gyroSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (gyroSensor == null) {
            accelSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        reset()
    }

    fun reset() {
        synchronized(lock) {
            lastTimestampNs = 0L
            integratedPitch = 0f
            integratedYaw = 0f
            integratedRoll = 0f
            slowPitch = 0f
            slowYaw = 0f
            slowRoll = 0f
            currentShakeRadPerSec = 0f
            lastGyroX = 0f
            lastGyroY = 0f
            currentOffset = StabilizationOffset(zoomScale = if (enabled) OVERSCAN_ZOOM else 1f)
        }
    }

    fun getCurrentOffset(): StabilizationOffset {
        if (!enabled) return StabilizationOffset(zoomScale = 1f)
        return currentOffset
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!enabled) return

        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            val wx = event.values[0] // pitch rate (rad/s)
            val wy = event.values[1] // yaw rate (rad/s)
            val wz = event.values[2] // roll rate (rad/s)

            currentShakeRadPerSec = hypot(wx.toDouble(), wy.toDouble()).toFloat()
            lastGyroX = wx
            lastGyroY = wy

            val ts = event.timestamp
            if (lastTimestampNs == 0L) {
                lastTimestampNs = ts
                return
            }
            val dt = ((ts - lastTimestampNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastTimestampNs = ts

            synchronized(lock) {
                integratedPitch += wx * dt
                integratedYaw += wy * dt
                integratedRoll += wz * dt

                // Follow slow intentional panning, isolate rapid shake
                val followAlpha = (dt * 4.2f).coerceIn(0.02f, 0.28f)
                slowPitch += (integratedPitch - slowPitch) * followAlpha
                slowYaw += (integratedYaw - slowYaw) * followAlpha
                slowRoll += (integratedRoll - slowRoll) * followAlpha

                val shakePitch = integratedPitch - slowPitch
                val shakeYaw = integratedYaw - slowYaw
                val shakeRoll = integratedRoll - slowRoll

                // Map angular shake (rad) into normalized screen compensation within overscan margin
                val rawShiftX = (-shakeYaw * SHAKE_GAIN).coerceIn(-MAX_SHIFT, MAX_SHIFT)
                val rawShiftY = (shakePitch * SHAKE_GAIN).coerceIn(-MAX_SHIFT, MAX_SHIFT)
                val rawRoll = (-shakeRoll * 0.7f).coerceIn(-MAX_ROLL_RAD, MAX_ROLL_RAD)

                currentOffset = StabilizationOffset(
                    shiftX = rawShiftX,
                    shiftY = rawShiftY,
                    rollRad = rawRoll,
                    zoomScale = OVERSCAN_ZOOM
                )
            }
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER && gyroSensor == null) {
            // Fallback for devices without a gyroscope: high-pass accelerometer micro-shift
            val ax = event.values[0]
            val ay = event.values[1]
            synchronized(lock) {
                if (lastTimestampNs == 0L) {
                    lastTimestampNs = event.timestamp.takeIf { it != 0L } ?: 1L
                    slowYaw = ax
                    slowPitch = ay
                    currentShakeRadPerSec = 0f
                    currentOffset = StabilizationOffset(zoomScale = OVERSCAN_ZOOM)
                    return
                }
                slowYaw += (ax - slowYaw) * 0.12f
                slowPitch += (ay - slowPitch) * 0.12f
                val dx = ((ax - slowYaw) * 0.015f).coerceIn(-MAX_SHIFT, MAX_SHIFT)
                val dy = ((ay - slowPitch) * 0.015f).coerceIn(-MAX_SHIFT, MAX_SHIFT)
                currentShakeRadPerSec = hypot((ax - slowYaw).toDouble(), (ay - slowPitch).toDouble()).toFloat() * 0.2f
                currentOffset = StabilizationOffset(
                    shiftX = -dx,
                    shiftY = dy,
                    rollRad = 0f,
                    zoomScale = OVERSCAN_ZOOM
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val OVERSCAN_ZOOM = 1.18f
        private const val SHAKE_GAIN = 1.25f
        private const val MAX_SHIFT = 0.075f
        private const val MAX_ROLL_RAD = 0.042f

        /**
         * Pure helper for testing stabilization clamping and rotation math.
         */
        fun clampAndTransformPoint(x: Float, y: Float, offset: StabilizationOffset): Pair<Float, Float> {
            val cosR = cos(offset.rollRad)
            val sinR = sin(offset.rollRad)
            val rx = x * cosR - y * sinR
            val ry = x * sinR + y * cosR
            return Pair(
                (rx * offset.zoomScale) + offset.shiftX,
                (ry * offset.zoomScale) + offset.shiftY
            )
        }
    }
}
