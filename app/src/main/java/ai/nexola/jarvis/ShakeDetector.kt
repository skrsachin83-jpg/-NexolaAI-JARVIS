package ai.nexola.jarvis

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/** Two firm shakes within about 1.2 seconds call Jarvis, exactly like the wake word. */
class ShakeDetector(ctx: Context, private val onShake: () -> Unit) : SensorEventListener {

    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    /** Higher means you must shake harder. 2.6 g is a firm shake. */
    var thresholdG = 2.6f

    private var running = false
    private var count = 0
    private var firstAt = 0L
    private var lastAt = 0L
    private var cooldownUntil = 0L

    fun start() {
        if (running || accel == null) return
        sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
        running = true
    }

    fun stop() {
        if (!running) return
        sm.unregisterListener(this)
        running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
        if (g < thresholdG) return
        val now = SystemClock.elapsedRealtime()
        if (now < cooldownUntil) return
        if (now - lastAt < 200) return
        if (count == 0 || now - firstAt > 1200) {
            count = 0
            firstAt = now
        }
        count++
        lastAt = now
        if (count >= 2) {
            count = 0
            cooldownUntil = now + 2500
            onShake()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
