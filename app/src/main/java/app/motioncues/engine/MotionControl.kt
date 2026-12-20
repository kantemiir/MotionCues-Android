package app.motioncues.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One place to start and stop a trip — the dots and the motion service — used by the app screen, the
 * tile, the notification and auto start. The overlay window is shown first, because Android 15 lets
 * the service start from the background only while it is visible.
 */
object MotionControl {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private var pendingAuto: Boolean? = null
    val starting: Boolean get() = pendingAuto != null

    fun cancelPendingAuto(context: Context) {
        if (pendingAuto == true) stop(context, "отмена автозапуска", manual = false)
    }

    internal fun setRunning(context: Context, value: Boolean) {
        pendingAuto = null
        if (_running.value == value) return
        _running.value = value
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, DotsTileService::class.java))
        }
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * Shows the overlay first, then starts the foreground service once the window is visible. Calls
     * [onFailure] if the overlay permission is missing or the system refuses to start the service.
     * [source] goes to the event log; [auto] marks a trip started by vehicle detection (only those stop
     * by themselves when the ride ends).
     */
    fun start(
        context: Context,
        source: String = "приложение",
        auto: Boolean = false,
        onFailure: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        if (_running.value || starting) return
        if (!canDrawOverlays(app)) {
            AppLog.w("DOTS", "включение ($source) отменено: нет разрешения «поверх других окон»")
            onFailure?.invoke()
            return
        }
        AppLog.i("DOTS", "включение: $source")
        pendingAuto = auto
        fun failed() {
            pendingAuto = null
            onFailure?.invoke()
        }
        OverlayController.show(
            app,
            onVisible = {
                try {
                    app.startForegroundService(Intent(app, MotionService::class.java).putExtra(MotionService.EXTRA_AUTO, auto))
                } catch (e: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException is an IllegalStateException.
                    AppLog.e("DOTS", "система не дала запустить сервис ($source)", e)
                    OverlayController.hide()
                    failed()
                } catch (e: SecurityException) {
                    AppLog.e("DOTS", "нет прав на запуск сервиса ($source)", e)
                    OverlayController.hide()
                    failed()
                }
            },
            onFailure = ::failed,
        )
    }

    /** [manual] = the user switched the dots off: auto start then waits for the end of the ride. */
    fun stop(context: Context, source: String = "приложение", manual: Boolean = true) {
        val app = context.applicationContext
        AppLog.i("DOTS", "выключение: $source")
        if (manual && (_running.value || starting)) VehicleDetector.onManualStop(app)
        app.stopService(Intent(app, MotionService::class.java))
        OverlayController.hide()
        setRunning(app, false)
    }
}
