package app.motioncues.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.motioncues.core.DoseMeter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class TripState(
    val active: Boolean = false,
    val startMs: Long = 0,
    /** Started by vehicle detection: only such trips end by themselves. */
    val auto: Boolean = false,
    /** Motion dose so far, m/s^1.5 (how shaky the ride was). */
    val msdv: Double = 0.0,
)

/**
 * A trip is the time the motion service runs. Since 1.0 nothing is stored: the trip only feeds the
 * helpers (modules), the lab features and the exit-by-walking check, and shows its length and dose.
 */
object TripManager {
    private val _state = MutableStateFlow(TripState())
    val state: StateFlow<TripState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var doseStart = DoseMeter.Snapshot(0.0, 0.0)

    private val ticker = object : Runnable {
        override fun run() {
            if (!_state.value.active) return
            val msdv = DoseMeter.msdv(doseStart, MotionEngine.processor.dose.snapshot())
            _state.update { it.copy(msdv = msdv) }
            main.postDelayed(this, TICK_MS)
        }
    }

    /** The service started the sensors. Main thread. */
    fun onDotsStarted(context: Context, auto: Boolean) {
        if (_state.value.active) return
        doseStart = MotionEngine.processor.dose.snapshot()
        _state.value = TripState(active = true, startMs = System.currentTimeMillis(), auto = auto)
        prefs(context).edit().putBoolean(PREF_LAST_AUTO, auto).apply()
        ModuleEngine.start(context)
        LabEngine.start(context)
        WalkDetector.start(context, auto)
        main.postDelayed(ticker, TICK_MS)
        AppLog.i("TRIP", "поездка началась" + if (auto) " (автозапуск)" else "")
    }

    /** Whether the last trip was started by vehicle detection — for a service restarted by the system. */
    fun lastStartWasAuto(context: Context): Boolean = prefs(context).getBoolean(PREF_LAST_AUTO, false)

    /** The service is stopping; call before the sensors stop. Main thread. */
    fun onDotsStopped(context: Context) {
        val s = _state.value
        if (!s.active) return
        main.removeCallbacks(ticker)
        WalkDetector.stop()
        LabEngine.stop()
        ModuleEngine.stop()
        val msdv = DoseMeter.msdv(doseStart, MotionEngine.processor.dose.snapshot())
        _state.value = TripState()
        val minutes = (System.currentTimeMillis() - s.startMs) / 60_000L
        AppLog.i("TRIP", "поездка окончена: $minutes мин, доза ${"%.2f".format(Locale.US, msdv)}")
    }

    private fun prefs(context: Context) = context.getSharedPreferences("motioncues", Context.MODE_PRIVATE)

    private const val TICK_MS = 5_000L
    private const val PREF_LAST_AUTO = "trip_last_auto"
}
