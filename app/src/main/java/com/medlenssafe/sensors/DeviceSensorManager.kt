package com.medlenssafe.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.medlenssafe.model.SensorQuality
import com.medlenssafe.model.SensorSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

class DeviceSensorManager(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val _state = MutableStateFlow(SensorSnapshot())
    val state: StateFlow<SensorSnapshot> = _state

    private val gravity = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var smoothedMotion = 0f
    private var lastLux: Float? = null
    private var lastTilt: Float? = null

    fun start() {
        lightSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        rotationVector?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }

        if (lightSensor == null) {
            publishLightUnavailable()
        }
        if (accelerometer == null) {
            publishStabilityUnavailable()
        }
        if (rotationVector == null) {
            publishAlignmentUnavailable()
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> updateLight(event.values[0])
            Sensor.TYPE_ACCELEROMETER -> updateStability(event.values)
            Sensor.TYPE_ROTATION_VECTOR -> updateAlignment(event.values)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun updateLight(lux: Float) {
        lastLux = lux
        val (status, label) = when {
            lux < 80f -> SensorQuality.WARNING to "Pouca luz"
            lux < 250f -> SensorQuality.WARNING to "Luz aceitável"
            else -> SensorQuality.GOOD to "Boa luz"
        }
        _state.value = _state.value.copy(
            lux = lux,
            lightStatus = status,
            lightLabel = "$label (${lux.toInt()} lux)",
        )
    }

    private fun updateStability(values: FloatArray) {
        val alpha = 0.8f
        gravity[0] = alpha * gravity[0] + (1 - alpha) * values[0]
        gravity[1] = alpha * gravity[1] + (1 - alpha) * values[1]
        gravity[2] = alpha * gravity[2] + (1 - alpha) * values[2]

        val linearX = values[0] - gravity[0]
        val linearY = values[1] - gravity[1]
        val linearZ = values[2] - gravity[2]
        val magnitude = sqrt(linearX * linearX + linearY * linearY + linearZ * linearZ)

        smoothedMotion = 0.85f * smoothedMotion + 0.15f * magnitude
        val stabilityScore = (1f - (smoothedMotion / 2.2f)).coerceIn(0f, 1f)

        val (status, label) = when {
            stabilityScore >= 0.75f -> SensorQuality.GOOD to "Mão estável"
            stabilityScore >= 0.5f -> SensorQuality.WARNING to "Alguma vibração"
            else -> SensorQuality.WARNING to "Mão instável"
        }

        _state.value = _state.value.copy(
            stabilityScore = stabilityScore,
            stabilityStatus = status,
            stabilityLabel = "$label (${(stabilityScore * 100).toInt()}%)",
        )
    }

    private fun updateAlignment(values: FloatArray) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        SensorManager.getOrientation(rotationMatrix, orientation)

        val pitch = abs(Math.toDegrees(orientation[1].toDouble()).toFloat())
        val roll = abs(Math.toDegrees(orientation[2].toDouble()).toFloat())
        val tilt = max(pitch, roll)
        lastTilt = tilt

        val (status, label) = when {
            tilt <= 12f -> SensorQuality.GOOD to "Alinhamento bom"
            tilt <= 20f -> SensorQuality.WARNING to "Alinhar melhor"
            else -> SensorQuality.WARNING to "Inclinação elevada"
        }

        _state.value = _state.value.copy(
            tiltDegrees = tilt,
            alignmentStatus = status,
            alignmentLabel = "$label (${tilt.toInt()}°)",
        )
    }

    private fun publishLightUnavailable() {
        _state.value = _state.value.copy(
            lux = lastLux,
            lightStatus = SensorQuality.UNAVAILABLE,
            lightLabel = "Sensor de luz indisponível",
        )
    }

    private fun publishStabilityUnavailable() {
        _state.value = _state.value.copy(
            stabilityScore = 0f,
            stabilityStatus = SensorQuality.UNAVAILABLE,
            stabilityLabel = "Acelerómetro indisponível",
        )
    }

    private fun publishAlignmentUnavailable() {
        _state.value = _state.value.copy(
            tiltDegrees = lastTilt,
            alignmentStatus = SensorQuality.UNAVAILABLE,
            alignmentLabel = "Rotation vector indisponível",
        )
    }
}
