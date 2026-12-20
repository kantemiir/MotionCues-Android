package app.motioncues.engine

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import app.motioncues.R
import app.motioncues.core.BreathPacer
import app.motioncues.core.LiftDetector
import app.motioncues.core.Module
import app.motioncues.core.PauseScheduler
import app.motioncues.settings.SettingsRepository
import app.motioncues.ui.AudioTaskActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the overlay draws for the helpers and the lab; written on the main thread, read by the frame loop. */
object ModuleOverlay {
    /** A short message at the top edge until [messageUntilNanos] (elapsedRealtimeNanos). */
    @Volatile var message: String? = null
    @Volatile var messageUntilNanos = 0L
    /** A pause runs until this time: a countdown and «смотрите на дорогу». */
    @Volatile var pauseUntilNanos = 0L
    /** Breathing on the screen edge: session start (0 = off) and the pace. */
    @Volatile var breathStartNanos = 0L
    @Volatile var breathPerMin = BreathPacer.ON_PER_MIN

    fun active(now: Long): Boolean =
        message != null && now < messageUntilNanos || now < pauseUntilNanos || breathStartNanos != 0L

    fun clear() {
        message = null
        messageUntilNanos = 0L
        pauseUntilNanos = 0L
        breathStartNanos = 0L
    }
}

data class ModuleStatus(
    val breathing: Boolean = false,
    val events: Int = 0,
    val modules: Set<Module> = emptySet(),
)

/**
 * Runs the helpers during a trip (see [Module]), once a second on the main thread. Switches on the
 * helpers screen take effect immediately via [syncSettings].
 */
object ModuleEngine {
    private const val TAG = "MODULES"
    private const val TICK_MS = 1000L
    private const val MESSAGE_MS = 4000L

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var modules: Set<Module> = emptySet()
    private var lift: LiftDetector? = null
    private var pauses: PauseScheduler? = null
    private var events = 0
    private var breathEndMs = 0L
    private var pauseEndMs = 0L

    private val _status = MutableStateFlow(ModuleStatus())
    val status: StateFlow<ModuleStatus> = _status.asStateFlow()

    fun start(context: Context) {
        stop()
        val a = context.applicationContext
        app = a
        modules = SettingsRepository.dots.value.modules
        events = 0
        lift = if (Module.LIFT in modules) LiftDetector(placebo = false) else null
        pauses = if (Module.PAUSES in modules) PauseScheduler() else null
        if (Module.TONE in modules) TripNotifications.offerTone(a)
        scheduleTick()
        publish()
    }

    /** Applies helper switches (and breathing vibration mode) mid-trip without restarting the dots. Main thread. */
    fun syncSettings(context: Context) {
        val a = app ?: return
        val dots = SettingsRepository.dots.value
        val prev = modules
        val next = dots.modules
        modules = next

        if (Module.LIFT in next && lift == null) lift = LiftDetector(placebo = false)
        if (Module.LIFT !in next) lift = null

        if (Module.PAUSES in next && pauses == null) pauses = PauseScheduler()
        if (Module.PAUSES !in next) {
            pauses = null
            pauseEndMs = 0L
            ModuleOverlay.pauseUntilNanos = 0L
        }

        if (Module.BREATHING !in next) {
            stopBreathing()
        } else if (breathEndMs != 0L) {
            val wantVib = dots.breathVibration
            val hasGlow = ModuleOverlay.breathStartNanos != 0L
            if (wantVib && hasGlow) {
                ModuleOverlay.breathStartNanos = 0L
                Haptics.breathe(a, BreathPacer.ON_PER_MIN)
            } else if (!wantVib && !hasGlow) {
                Haptics.stop(a)
                ModuleOverlay.breathPerMin = BreathPacer.ON_PER_MIN
                ModuleOverlay.breathStartNanos = SystemClock.elapsedRealtimeNanos()
            }
        }

        if (Module.TONE in next && Module.TONE !in prev) TripNotifications.offerTone(a)
        if (Module.TONE !in next && Module.TONE in prev) {
            TripNotifications.cancelTone(a)
            TonePlayer.stop(a)
        }

        if (Module.AUDIO_TASK !in next && AudioTask.state.value.running) AudioTask.finish()

        if (next != prev) {
            AppLog.i(TAG, if (next.isEmpty()) "помощники выключены" else "помощники: ${next.joinToString { it.name }}")
        }
        scheduleTick()
        OverlayController.wakeView()
        publish()
    }

    private fun scheduleTick() {
        main.removeCallbacks(tick)
        if (lift != null || pauses != null || Module.BREATHING in modules) main.postDelayed(tick, TICK_MS)
    }

    /** Ends the helpers of the trip. Main thread. */
    fun stop() {
        main.removeCallbacks(tick)
        val a = app
        stopBreathing()
        ModuleOverlay.clear()
        if (a != null) {
            TripNotifications.cancelTone(a)
            TonePlayer.stop(a)
        }
        if (AudioTask.state.value.running) AudioTask.finish()
        lift = null
        pauses = null
        app = null
        modules = emptySet()
        publish()
    }

    private val tick = object : Runnable {
        override fun run() {
            val a = app ?: return
            step(a)
            main.postDelayed(this, TICK_MS)
        }
    }

    /** Busy with something on screen: a reminder would get in the way. */
    fun busy(): Boolean =
        SystemClock.elapsedRealtime() < pauseEndMs || ModuleOverlay.breathStartNanos != 0L

    private fun step(a: Context) {
        val nowMs = SystemClock.elapsedRealtime()
        val screenOn = a.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val busy = busy()

        val l = lift
        if (l != null) {
            val g = FloatArray(3).also { MotionEngine.processor.gravityVector(it) }
            val elevation = LiftDetector.elevationDeg(g[0].toDouble(), g[1].toDouble(), g[2].toDouble())
            if (l.step(1.0, screenOn, elevation) && !busy) {
                events++
                show(a, a.getString(R.string.msg_lift))
                AppLog.i(TAG, "напоминание поднять телефон")
            }
        }

        val p = pauses
        if (p != null && p.step(1.0, screenOn, MotionEngine.processor.dose.snapshot().sumSq) && !busy) {
            events++
            pauseEndMs = nowMs + (PauseScheduler.PAUSE_S * 1000).toLong()
            ModuleOverlay.pauseUntilNanos = SystemClock.elapsedRealtimeNanos() + (PauseScheduler.PAUSE_S * 1e9).toLong()
            Haptics.nudge(a)
            OverlayController.wakeView()
            AppLog.i(TAG, "пауза на дорогу ${PauseScheduler.PAUSE_S.toInt()} с")
        }
        if (pauseEndMs != 0L && nowMs >= pauseEndMs) {
            pauseEndMs = 0L
            Haptics.pauseEnd(a)
        }

        if (breathEndMs != 0L && nowMs >= breathEndMs) stopBreathing()
        publish()
    }

    /** A short message at the top edge with a soft buzz; also used by the lab. Main thread. */
    fun show(a: Context, text: String) {
        ModuleOverlay.message = text
        ModuleOverlay.messageUntilNanos = SystemClock.elapsedRealtimeNanos() + MESSAGE_MS * 1_000_000
        Haptics.nudge(a)
        OverlayController.wakeView()
    }

    /** Whether the user may start [m] by hand on this trip. */
    fun available(m: Module): Boolean = app != null && m in modules

    /** Starts a breathing session (6 breaths a minute). Main thread. */
    fun startBreathing(context: Context) {
        val a = context.applicationContext
        val perMin = BreathPacer.ON_PER_MIN
        breathEndMs = SystemClock.elapsedRealtime() + (BreathPacer.SESSION_S * 1000).toLong()
        events++
        if (SettingsRepository.dots.value.breathVibration) {
            Haptics.breathe(a, perMin)
            ModuleOverlay.breathStartNanos = 0L
        } else {
            ModuleOverlay.breathPerMin = perMin
            ModuleOverlay.breathStartNanos = SystemClock.elapsedRealtimeNanos()
            OverlayController.wakeView()
        }
        AppLog.i(TAG, "дыхание: ${perMin.toInt()} в минуту, ${(BreathPacer.SESSION_S / 60).toInt()} мин")
        publish(breathing = true)
    }

    fun stopBreathing() {
        if (breathEndMs == 0L) return
        breathEndMs = 0L
        ModuleOverlay.breathStartNanos = 0L
        app?.let { Haptics.stop(it) }
        publish()
    }

    /** Opens the audio task screen; works from the background thanks to «поверх других окон». */
    fun openAudioTask(context: Context) {
        events++
        runCatching {
            context.startActivity(Intent(context, AudioTaskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { AppLog.e(TAG, "не удалось открыть аудиозадачку", it) }
        publish()
    }

    /** The tone was played from the offer. */
    fun onTonePlayed() {
        events++
        publish()
    }

    private fun publish(breathing: Boolean = breathEndMs != 0L) {
        _status.value = ModuleStatus(breathing = breathing, events = events, modules = modules)
    }
}
