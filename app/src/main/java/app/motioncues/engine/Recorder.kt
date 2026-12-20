package app.motioncues.engine

import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.SystemClock
import app.motioncues.BuildInfo
import app.motioncues.core.RecordFormat
import app.motioncues.core.RecordWriter
import app.motioncues.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class RecorderState(
    val recording: Boolean = false,
    val name: String? = null,
    val startedElapsedNanos: Long = 0L,
    val gps: Boolean = false,
    val gpsFixes: Int = 0,
    val marks: Int = 0,
)

/**
 * Records raw sensors, GPS and marks into a .mcrec file. All writes happen on the sensor
 * thread (sensor callbacks, GPS callbacks and posted marks), so the writer has one owner.
 */
object Recorder {
    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    // Sensor-thread state.
    private var writer: RecordWriter? = null
    private var file: File? = null
    private var startWall = 0L
    private var startElapsed = 0L
    private var lastT = 0L
    private var lastRotation = -1
    private var gpsFixes = 0
    private var marks = 0

    @Volatile private var pendingStart = false

    /** Starts recording; turns the dots on first if needed. Main thread. */
    fun requestStart(context: Context) {
        if (_state.value.recording || Player.state.value.playing) return
        if (MotionEngine.isRunning) {
            begin(context)
        } else {
            pendingStart = true
            MotionControl.start(context, source = "запись") {
                pendingStart = false
                AppLog.w("REC", "не удалось включить точки для записи")
            }
        }
    }

    /** Called by the service once the sensors run. Main thread. */
    internal fun onEngineStarted(context: Context) {
        if (pendingStart) {
            pendingStart = false
            begin(context)
        }
    }

    private fun begin(context: Context) {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtimeNanos()
        val f = Recordings.newFile(context, wall)
        MotionEngine.post {
            try {
                writer = RecordWriter(FileOutputStream(f), elapsed, wall)
                file = f
                startWall = wall
                startElapsed = elapsed
                lastT = elapsed
                lastRotation = -1
                gpsFixes = 0
                marks = 0
            } catch (e: IOException) {
                AppLog.e("REC", "не удалось создать файл ${f.name}", e)
                _state.value = RecorderState()
            }
        }
        _state.value = RecorderState(recording = true, name = Recordings.displayName(wall), startedElapsedNanos = elapsed)
        MotionEngine.refreshSensors()
        AppLog.i("REC", "старт ${f.name}")
        refreshService(context)
    }

    /** Stops and closes the file. [refreshService] = false when called from the service's own shutdown. */
    fun stop(context: Context, refreshService: Boolean = true) {
        if (!_state.value.recording) return
        _state.value = RecorderState()
        GpsTracker.stop()
        MotionEngine.refreshSensors()
        val settings = SettingsRepository.dots.value.toString()
        val tuning = SettingsRepository.tuning.value.toString()
        MotionEngine.post {
            val w = writer ?: return@post
            val f = file
            writer = null
            file = null
            runCatching { w.close() }
            if (f != null) {
                val duration = (lastT - startElapsed) / 1e9
                runCatching {
                    Recordings.writeMeta(
                        f,
                        mapOf(
                            "startWallMillis" to startWall.toString(),
                            "startElapsedNanos" to startElapsed.toString(),
                            "durationSeconds" to duration.toString(),
                            "gpsFixes" to gpsFixes.toString(),
                            "marks" to marks.toString(),
                            "events" to w.events.toString(),
                            "app" to BuildInfo.VERSION_LABEL,
                            "device" to "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
                            "settings" to settings,
                            "tuning" to tuning,
                        ),
                    )
                }
                AppLog.i("REC", "стоп ${f.name}: ${"%.0f".format(duration)} с, ${w.events} событий, GPS $gpsFixes, меток $marks")
            }
        }
        if (refreshService) refreshService(context)
    }

    fun mark(code: Int) {
        if (!_state.value.recording) return
        val t = SystemClock.elapsedRealtimeNanos()
        MotionEngine.post {
            val w = writer ?: return@post
            runCatching { w.mark(t, code) }
            marks++
            _state.value = _state.value.copy(marks = marks)
        }
        AppLog.i("REC", "метка: ${RecordFormat.markName(code)}")
    }

    /** Sensor thread. */
    fun onSensor(type: Byte, t: Long, x: Float, y: Float, z: Float) {
        val w = writer ?: return
        try {
            val rot = MotionEngine.processor.rotation
            if (rot != lastRotation) {
                w.rotation(t, rot)
                lastRotation = rot
            }
            w.sensor(type, t, x, y, z)
            lastT = t
        } catch (e: IOException) {
            writer = null
            runCatching { w.close() }
            AppLog.e("REC", "запись прервана: не удалось записать файл (нет места?)", e)
        }
    }

    /** Sensor thread (GpsTracker delivers on MotionEngine.executor). */
    fun onGps(location: Location) {
        val w = writer ?: return
        try {
            w.gps(
                location.elapsedRealtimeNanos,
                location.latitude,
                location.longitude,
                if (location.hasAltitude()) location.altitude else 0.0,
                if (location.hasSpeed()) location.speed else -1f,
                if (location.hasBearing()) location.bearing else -1f,
                if (location.hasAccuracy()) location.accuracy else -1f,
            )
            gpsFixes++
            _state.value = _state.value.copy(gps = true, gpsFixes = gpsFixes)
        } catch (e: IOException) {
            AppLog.e("REC", "не удалось записать GPS", e)
        }
    }

    private fun refreshService(context: Context) {
        if (!MotionControl.running.value) return
        runCatching {
            context.startService(Intent(context, MotionService::class.java).setAction(MotionService.ACTION_REFRESH))
        }.onFailure { AppLog.e("REC", "не удалось обновить сервис", it) }
    }
}
