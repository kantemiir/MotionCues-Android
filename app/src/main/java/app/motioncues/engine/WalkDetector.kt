package app.motioncues.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import app.motioncues.core.WalkWindow
import app.motioncues.core.TripEvent
import android.os.SystemClock

/**
 * Ends an auto-started trip as soon as the user walks away. Google's «left the vehicle» event comes
 * minutes late or not at all (Kantemir, 2026-11-21: «после того как выйду она очень долго не
 * отключается»); the step detector reports steps within about two seconds (Android docs). 12
 * steps within 15 seconds count as walking — a few steps inside a bus do not. Also catches a false
 * start while walking. Needs ACTIVITY_RECOGNITION, which auto start asks for anyway.
 */
object WalkDetector : SensorEventListener {
    private var window = WalkWindow(0L)
    private var manager: SensorManager? = null
    private var app: Context? = null

    /** Main thread. Listens only on auto-started trips. */
    fun start(context: Context, auto: Boolean) {
        stop()
        if (!auto || !VehicleDetector.hasPermission(context)) return
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) ?: run {
            AppLog.w("AUTO", "датчика шагов нет — выход из машины только по сигналу Google")
            return
        }
        window = WalkWindow(SystemClock.elapsedRealtimeNanos())
        app = context.applicationContext
        if (runCatching { sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL) }.getOrDefault(false)) {
            manager = sm
        } else {
            app = null
            AppLog.w("AUTO", "датчик шагов недоступен")
        }
    }

    fun stop() {
        manager?.unregisterListener(this)
        manager = null
        app = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val a = app ?: return
        if (window.add(event.timestamp, SystemClock.elapsedRealtimeNanos())) {
            VehicleDetector.receive(a, listOf(TripEvent(event.timestamp, false, "шаги")))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
