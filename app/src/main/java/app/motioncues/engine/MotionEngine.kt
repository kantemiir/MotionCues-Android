package app.motioncues.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import app.motioncues.core.SpeedEstimator
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import app.motioncues.core.MotionProcessor
import app.motioncues.core.RecordFormat
import app.motioncues.settings.SettingsRepository
import java.util.concurrent.Executor

/**
 * Reads the accelerometer and gyroscope on a dedicated thread, feeds [processor] and tees raw
 * samples to [Recorder]. During playback the live samples are ignored and [Player] feeds the
 * processor instead.
 *
 * Battery (v0.4.1): 100 Hz with 20 ms batching instead of the fastest rate — the manoeuvres we
 * show live below 2 Hz (MotionClue samples at 100 Hz, DavidVentura at ~50 Hz). Android's
 * linear-acceleration and gravity sensors (a system fusion running on its own) are registered
 * only while a trip is recorded, for the CSV comparison, or when own gravity is switched off.
 */
object MotionEngine {
    /** 100 Hz. */
    private const val SAMPLING_US = 10_000
    /** Let the sensor hub batch up to 20 ms, so the CPU wakes ~50 times a second, not ~1000. */
    private const val BATCH_US = 20_000

    val processor = MotionProcessor()

    /** Vehicle speed while recording (GPS fixes plus dead reckoning); the dots do not use it since v0.4.0. */
    val speed = SpeedEstimator()

    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    private var sensorManager: SensorManager? = null

    /** false while a recording is being played back. */
    @Volatile private var live = true
    /** false while the screen is off (sensors pause unless a debug recording is running). */
    private var screenOn = true
    @Volatile private var forceFusion = false
    @Volatile private var fallbackTuning = app.motioncues.core.Tuning.DEFAULT.copy(ownGravity = false)
    private fun effectiveTuning() = if (forceFusion) fallbackTuning else SettingsRepository.tuning.value
    private var baseSensorsOn = false
    private var androidFusionOn = false

    /** Current screen rotation, kept by the overlay. Playback may set another one from the recording. */
    @Volatile var displayRotation: Int = 0
        private set

    /** Called by the overlay when the screen turns. During playback the recording's rotation wins. */
    fun onDisplayRotation(rotation: Int) {
        displayRotation = rotation
        if (live) processor.rotation = rotation
    }

    /** Runs tasks on the sensor thread, so the recorder has a single writer. */
    val executor: Executor = Executor { r -> handler?.post(r) ?: r.run() }

    fun post(block: () -> Unit) {
        val h = handler
        if (h != null) h.post(block) else block()
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (!live || handler?.looper !== android.os.Looper.myLooper()) return
            val v = e.values
            when (e.sensor.type) {
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    val t = effectiveTuning()
                    if (processor.tuning !== t) processor.tuning = t
                    processor.onLinear(v[0], v[1], v[2], e.timestamp)
                    if (!t.ownGravity) feedSpeed(e.timestamp)
                    Recorder.onSensor(RecordFormat.LINEAR, e.timestamp, v[0], v[1], v[2])
                    DebugStats.linearEvents++
                }
                Sensor.TYPE_GRAVITY -> {
                    processor.onGravity(v[0], v[1], v[2])
                    Recorder.onSensor(RecordFormat.GRAVITY, e.timestamp, v[0], v[1], v[2])
                    DebugStats.gravityEvents++
                }
                Sensor.TYPE_GYROSCOPE -> {
                    processor.onGyro(v[0], v[1], v[2], e.timestamp)
                    Recorder.onSensor(RecordFormat.GYRO, e.timestamp, v[0], v[1], v[2])
                    DebugStats.gyroEvents++
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    val t = effectiveTuning()
                    if (processor.tuning !== t) processor.tuning = t
                    processor.onAccel(v[0], v[1], v[2], e.timestamp)
                    if (t.ownGravity) feedSpeed(e.timestamp)
                    Recorder.onSensor(RecordFormat.ACCEL, e.timestamp, v[0], v[1], v[2])
                    DebugStats.accelEvents++
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** Sensor thread: dead-reckon the speed between GPS fixes with the processed acceleration. */
    private fun feedSpeed(tNanos: Long) {
        speed.onAccel(processor.lon, tNanos)
        speed.tick(tNanos)
    }

    /** GPS fix, sensor thread (GpsTracker delivers on [executor]). */
    fun onLocation(location: Location) {
        if (!live) return
        speed.onGps(
            if (location.hasSpeed()) location.speed else -1f,
            if (location.hasAccuracy()) location.accuracy else -1f,
            location.elapsedRealtimeNanos,
        )
        Recorder.onGps(location)
    }

    @Synchronized
    fun start(context: Context): Boolean {
        if (thread != null) return true
        val sm = context.getSystemService(SensorManager::class.java) ?: return false
        val t = HandlerThread("motion-sensors", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        val h = Handler(t.looper)
        handler = h
        processor.tuning = SettingsRepository.tuning.value
        processor.reset()
        speed.reset()
        DebugStats.resetCounters()
        live = false
        screenOn = true
        fun register(type: Int): Boolean {
            val sensor = sm.getDefaultSensor(type) ?: return false
            return runCatching { sm.registerListener(listener, sensor, SAMPLING_US, BATCH_US, h) }.getOrDefault(false)
        }
        // Without angular velocity, tilting the phone looks like prolonged acceleration.
        // Use the platform's paired sensors or fail visibly rather than show a false signal.
        val gyro = register(Sensor.TYPE_GYROSCOPE)
        val accel = register(Sensor.TYPE_ACCELEROMETER)
        forceFusion = !gyro || !accel
        androidFusionOn = false
        if (forceFusion || !processor.tuning.ownGravity) {
            androidFusionOn = register(Sensor.TYPE_GRAVITY) && register(Sensor.TYPE_LINEAR_ACCELERATION)
            if (!androidFusionOn) {
                AppLog.w("SENSOR", "нет совместимой пары датчиков")
                sm.unregisterListener(listener)
                handler = null
                live = true
                t.quitSafely()
                return false
            }
            fallbackTuning = processor.tuning.copy(ownGravity = false)
            processor.tuning = effectiveTuning()
        }
        baseSensorsOn = true
        sensorManager = sm
        thread = t
        live = true
        refreshSensors()
        return true
    }

    /**
     * Pauses the 100 Hz sensors when the screen turns off (unless a debug recording is active) to
     * save battery and avoid heating in a pocket. Any thread.
     */
    fun setScreenOn(on: Boolean) = post {
        if (screenOn == on) return@post
        screenOn = on
        applySensorState()
    }

    /**
     * Updates sensor registrations to match screen state, recording state and the own-gravity setting.
     * Android's linear-acceleration and gravity sensors are registered only while a trip is recorded
     * or when own gravity is switched off on the debug screen.
     */
    fun refreshSensors() = post { applySensorState() }

    @Synchronized
    private fun applySensorState() {
        if (handler?.looper !== android.os.Looper.myLooper()) return
        val sm = sensorManager ?: return
        val h = handler ?: return
        val recording = Recorder.state.value.recording
        val needBase = screenOn || recording
        if (needBase != baseSensorsOn) {
            for (type in intArrayOf(Sensor.TYPE_GYROSCOPE, Sensor.TYPE_ACCELEROMETER)) {
                val s = sm.getDefaultSensor(type) ?: continue
                if (needBase) sm.registerListener(listener, s, SAMPLING_US, BATCH_US, h) else sm.unregisterListener(listener, s)
            }
            baseSensorsOn = needBase
            if (needBase) {
                processor.resetAfterPause()
                AppLog.i("SENSOR", "датчики возобновлены")
            } else {
                AppLog.i("SENSOR", "датчики на паузе (экран выключен)")
            }
        }
        val needFusion = needBase && (recording || !effectiveTuning().ownGravity)
        if (needFusion != androidFusionOn) {
            for (type in intArrayOf(Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION)) {
                val s = sm.getDefaultSensor(type) ?: continue
                if (needFusion) sm.registerListener(listener, s, SAMPLING_US, BATCH_US, h) else sm.unregisterListener(listener, s)
            }
            androidFusionOn = needFusion
            AppLog.i("SENSOR", if (needFusion) "датчики Android (линейное ускорение, гравитация) включены" else "датчики Android выключены")
        }
    }

    @Synchronized
    fun stop() {
        sensorManager?.unregisterListener(listener)
        sensorManager = null
        baseSensorsOn = false
        androidFusionOn = false
        screenOn = true
        handler = null
        thread?.quitSafely()
        thread = null
        live = true
        processor.reset()
        speed.reset()
    }

    val isRunning: Boolean get() = thread != null

    /** Stops feeding live samples; the playback thread becomes the processor's only writer. */
    fun pauseLive() {
        live = false
        processor.doseLive = false
    }

    /** Back to live sensors with fresh filters. */
    fun resumeLive() = post {
        processor.reset()
        speed.reset()
        processor.rotation = displayRotation
        processor.doseLive = true
        live = true
    }
}
