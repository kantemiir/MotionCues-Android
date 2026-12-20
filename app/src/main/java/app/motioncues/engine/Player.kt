package app.motioncues.engine

import android.content.Context
import android.os.SystemClock
import app.motioncues.core.RecordEvent
import app.motioncues.core.RecordFormat
import app.motioncues.core.RecordReader
import app.motioncues.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlayerState(
    val playing: Boolean = false,
    val name: String? = null,
    val positionSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val speed: Int = 1,
    val error: String? = null,
)

/**
 * Replays a recording through the same processing as live driving, in real time or faster,
 * so the dots and charts move on the desk as they did in the car.
 */
object Player {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    @Volatile private var thread: Thread? = null
    private var pending: Pair<RecordingInfo, Int>? = null

    val isPlaying: Boolean get() = thread != null

    /** Main thread. Turns the dots on first if needed. */
    fun play(context: Context, info: RecordingInfo, speed: Int) {
        if (Recorder.state.value.recording) {
            _state.value = PlayerState(error = "Сначала остановите запись")
            return
        }
        stop()
        if (MotionEngine.isRunning) {
            begin(info, speed)
        } else {
            pending = info to speed
            MotionControl.start(context, source = "воспроизведение") {
                pending = null
                _state.value = PlayerState(error = "Не удалось включить точки")
            }
        }
    }

    internal fun onEngineStarted() {
        val p = pending ?: return
        pending = null
        begin(p.first, p.second)
    }

    private fun begin(info: RecordingInfo, speed: Int) {
        MotionEngine.pauseLive()
        _state.value = PlayerState(playing = true, name = info.name, durationSeconds = info.durationSeconds, speed = speed)
        AppLog.i("PLAY", "старт ${info.file.name} ×$speed")
        val t = Thread({ run(info, speed) }, "playback")
        thread = t
        t.start()
    }

    private fun run(info: RecordingInfo, speed: Int) {
        val me = Thread.currentThread()
        var error: String? = null
        try {
            RecordReader(info.file.inputStream()).use { reader ->
                val e = RecordEvent()
                val p = MotionEngine.processor
                val carSpeed = MotionEngine.speed
                p.reset()
                carSpeed.reset()
                var first = Long.MIN_VALUE
                var lastUi = 0L
                val wallStart = SystemClock.elapsedRealtimeNanos()
                while (thread === me && reader.next(e)) {
                    if (first == Long.MIN_VALUE) first = e.t
                    val due = wallStart + (e.t - first) / speed
                    val wait = due - SystemClock.elapsedRealtimeNanos()
                    if (wait > 1_000_000L) Thread.sleep(wait / 1_000_000L, (wait % 1_000_000L).toInt())
                    when (e.type) {
                        RecordFormat.LINEAR -> {
                            val tuning = SettingsRepository.tuning.value
                            if (p.tuning !== tuning) p.tuning = tuning
                            p.onLinear(e.x, e.y, e.z, e.t)
                            if (!tuning.ownGravity) { carSpeed.onAccel(p.lon, e.t); carSpeed.tick(e.t) }
                            DebugStats.linearEvents++
                        }
                        RecordFormat.GRAVITY -> { p.onGravity(e.x, e.y, e.z); DebugStats.gravityEvents++ }
                        RecordFormat.GYRO -> { p.onGyro(e.x, e.y, e.z, e.t); DebugStats.gyroEvents++ }
                        RecordFormat.ACCEL -> {
                            val tuning = SettingsRepository.tuning.value
                            if (p.tuning !== tuning) p.tuning = tuning
                            p.onAccel(e.x, e.y, e.z, e.t)
                            if (tuning.ownGravity) { carSpeed.onAccel(p.lon, e.t); carSpeed.tick(e.t) }
                            DebugStats.accelEvents++
                        }
                        RecordFormat.GPS -> carSpeed.onGps(e.speed, e.accuracy, e.t)
                        RecordFormat.ROTATION -> p.rotation = e.int
                    }
                    if (e.t - lastUi > 200_000_000L) {
                        lastUi = e.t
                        val pos = (e.t - first) / 1e9
                        _state.update { it.copy(positionSeconds = pos) }
                    }
                }
            }
        } catch (_: InterruptedException) {
            // stopped by the user
        } catch (e: Exception) {
            error = "Не удалось воспроизвести: ${e.message}"
            AppLog.e("PLAY", "ошибка воспроизведения ${info.file.name}", e)
        }
        if (thread === me) {
            thread = null
            MotionEngine.resumeLive()
            _state.update { it.copy(playing = false, error = error) }
            AppLog.i("PLAY", "конец ${info.file.name}")
        }
    }

    fun stop() {
        val t = thread ?: return
        thread = null
        t.interrupt()
        MotionEngine.resumeLive()
        _state.update { it.copy(playing = false) }
        AppLog.i("PLAY", "остановлено")
    }
}
