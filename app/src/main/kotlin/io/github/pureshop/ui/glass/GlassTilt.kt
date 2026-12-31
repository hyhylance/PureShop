package io.github.pureshop.ui.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import kotlin.math.atan2

/**
 * Gravity-projected light direction for liquid-glass specular rim highlights.
 * Only registered while the bar is visible on screen.
 */
class GlassTilt(
    ctx: Context,
    private val rotationProvider: RotationProvider,
    private val listener: AngleListener,
) : SensorEventListener {

    fun interface RotationProvider {
        fun getRotation(): Int
    }

    fun interface AngleListener {
        fun onAngle(angle: Float)
    }

    private val manager: SensorManager?
    private val sensor: Sensor?
    private val matrix = FloatArray(9)

    private var registered = false
    private var failed = false
    private var initialized = false
    private var smoothX = 0f
    private var smoothY = 0f
    private var angle = REST_ANGLE

    init {
        val app = ctx.applicationContext ?: ctx
        manager = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        sensor = manager?.let {
            it.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: it.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        }
    }

    fun setActive(active: Boolean) {
        if (!active) {
            if (registered && manager != null) {
                try {
                    manager.unregisterListener(this)
                } catch (_: Throwable) {
                }
            }
            registered = false
            initialized = false
        } else if (!registered && !failed && sensor != null && manager != null) {
            try {
                registered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
                if (!registered) failed = true
            } catch (_: Throwable) {
                failed = true
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val values = event?.values
        if (!registered || values == null) return
        SensorManager.getRotationMatrixFromVector(matrix, values)
        val x = -matrix[6]
        val y = -matrix[7]
        val sx: Float
        val sy: Float
        when (rotationProvider.getRotation()) {
            Surface.ROTATION_90 -> {
                sx = y
                sy = -x
            }
            Surface.ROTATION_180 -> {
                sx = -x
                sy = -y
            }
            Surface.ROTATION_270 -> {
                sx = -y
                sy = x
            }
            else -> {
                sx = x
                sy = y
            }
        }
        if (!initialized) {
            smoothX = sx
            smoothY = sy
            initialized = true
        } else {
            smoothX += (sx - smoothX) * 0.15f
            smoothY += (sy - smoothY) * 0.15f
        }
        val next = quantizedAngle(smoothX, smoothY)
        if (next != angle) {
            angle = next
            listener.onAngle(next)
        }
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}

    companion object {
        const val REST_ANGLE: Float = (-Math.PI / 2.0).toFloat()
        private const val ANGLE_STEP: Float = (3.0 * Math.PI / 180.0).toFloat()

        private fun quantizedAngle(x: Float, y: Float): Float {
            if (!x.isFinite() || !y.isFinite() || x * x + y * y <= 0.01f) return REST_ANGLE
            return Math.round(atan2(y.toDouble(), x.toDouble()) / ANGLE_STEP) * ANGLE_STEP
        }
    }
}
