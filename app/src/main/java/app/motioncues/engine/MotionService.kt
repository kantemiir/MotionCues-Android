package app.motioncues.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import app.motioncues.MainActivity
import app.motioncues.R
import app.motioncues.core.RecordFormat

/**
 * Foreground service (specialUse, plus location while GPS is needed: a debug recording or the lab's
 * speed flow) that keeps the sensors and the overlay alive while the screen is locked or another app is open.
 */
class MotionService : Service() {

    private var screenOn = true
    private var screenRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenChanged(false)
                Intent.ACTION_SCREEN_ON -> onScreenChanged(true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenReceiver, filter)
        }
        screenRegistered = true
    }

    private fun onScreenChanged(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        if (!MotionEngine.isRunning) return
        MotionEngine.setScreenOn(on)
        LabEngine.setScreenOn(on)
        OverlayController.setScreenOn(on)
        refresh()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A stale notification or settings callback is not a request to start a ride.
        if (intent?.action != null && !MotionEngine.isRunning) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                AppLog.i("DOTS", "выключение: уведомление")
                VehicleDetector.onManualStop(this)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MARK_SICK -> { Recorder.mark(RecordFormat.MARK_SICK); return START_STICKY }
            ACTION_MARK_ODD -> { Recorder.mark(RecordFormat.MARK_ODD); return START_STICKY }
            ACTION_STOP_RECORDING -> { Recorder.stop(this, refreshService = false); refresh(); return START_STICKY }
            ACTION_REFRESH -> { refresh(); return START_STICKY }
            ACTION_TONE -> {
                if (!ModuleEngine.available(app.motioncues.core.Module.TONE)) return START_STICKY
                // The same button stops a tone that is playing.
                if (TonePlayer.playing.value) {
                    TonePlayer.stop(this)
                } else if (TonePlayer.play(this)) {
                    ModuleEngine.onTonePlayed()
                } else {
                    Toast.makeText(this, getString(R.string.tone_need_headphones), Toast.LENGTH_LONG).show()
                }
                return START_STICKY
            }
        }

        if (intent == null) AppLog.w("SERVICE", "сервис перезапущен системой после остановки процесса")
        // Android 15+: a visible overlay window must exist before startForeground from the background.
        if (!MotionControl.canDrawOverlays(this) || (intent != null && !OverlayController.isShown)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        OverlayController.show(this)
        if (!OverlayController.isShown || !goForeground()) {
            OverlayController.hide()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!MotionEngine.isRunning) {
            if (!MotionEngine.start(this)) {
                Toast.makeText(this, R.string.sensors_missing, Toast.LENGTH_LONG).show()
                stopSelf(startId)
                return START_NOT_STICKY
            }
            BatteryMeter.beginSession(this)
            AppLog.setDotsExpected(this, true)
            AppLog.i("SERVICE", "запущен, датчики работают")
            // A restart by the system brings no intent: keep how the interrupted trip was started.
            val auto = intent?.getBooleanExtra(EXTRA_AUTO, false) ?: TripManager.lastStartWasAuto(this)
            TripManager.onDotsStarted(this, auto)
            TripNotifications.cancelOffer(this)
            screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
            if (!screenOn) {
                MotionEngine.setScreenOn(false)
                LabEngine.setScreenOn(false)
                OverlayController.setScreenOn(false)
            }
            refresh() // GPS for the lab's speed flow, once the trip knows it wants it
        }
        MotionControl.setRunning(this, true)
        Recorder.onEngineStarted(this)
        Player.onEngineStarted()
        return START_STICKY
    }

    /** Re-posts the notification and the service type after the GPS need changed. */
    private fun refresh() {
        if (!MotionEngine.isRunning) return
        goForeground()
    }

    private fun goForeground(): Boolean {
        // GPS only when something needs it: the dots themselves use only the motion sensors. Started from
        // the background without «allow all the time», Android 14+ refuses the location type: the
        // fallback below goes on without GPS.
        val wantGps = (Recorder.state.value.recording || (LabEngine.wantsGps && screenOn)) && GpsTracker.hasPermission(this)
        var withGps = wantGps
        val ok = try {
            startForeground(NOTIFICATION_ID, buildNotification(), serviceType(withGps))
            true
        } catch (e: SecurityException) {
            if (!withGps) false.also { AppLog.e("SERVICE", "не удалось перейти в передний план", e) } else {
                AppLog.w("SERVICE", "GPS в фоне не разрешён — без GPS: ${e.message}")
                withGps = false
                runCatching { startForeground(NOTIFICATION_ID, buildNotification(), serviceType(false)) }.isSuccess
            }
        } catch (e: RuntimeException) {
            AppLog.e("SERVICE", "не удалось перейти в передний план", e)
            false
        }
        if (ok && withGps) GpsTracker.start(this) else GpsTracker.stop()
        return ok
    }

    private fun serviceType(withGps: Boolean): Int {
        val location = if (withGps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        return if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or location else location
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        AppLog.i("SERVICE", "приложение смахнули из недавних — точки продолжают работать")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (screenRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenRegistered = false
        }
        TripManager.onDotsStopped(this)
        Player.stop()
        Recorder.stop(this, refreshService = false)
        GpsTracker.stop()
        BatteryMeter.endSession(this)
        DebugStats.freezeCounters()
        MotionEngine.stop()
        OverlayController.hide()
        MotionControl.setRunning(this, false)
        AppLog.setDotsExpected(this, false)
        AppLog.i("SERVICE", "остановлен")
        super.onDestroy()
    }

    /** A quiet, collapsed notification: what is on, «Выключить» and «Открыть» (2026-11-21: no ratings). */
    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(code: Int, action: String, title: String): Notification.Action {
            val pi = PendingIntent.getService(
                this, code,
                Intent(this, MotionService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_dots), title, pi).build()
        }
        val rec = Recorder.state.value
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dots)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (rec.recording) {
            b.setContentTitle(getString(R.string.notif_recording))
                .setUsesChronometer(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtimeNanos() - rec.startedElapsedNanos) / 1_000_000L)
                .addAction(action(11, ACTION_MARK_SICK, "Мутит"))
                .addAction(action(12, ACTION_MARK_ODD, "Странно"))
                .addAction(action(13, ACTION_STOP_RECORDING, "Стоп запись"))
        } else {
            b.setContentTitle(getString(R.string.notif_on_title))
                .setContentText(getString(R.string.notif_on_text))
                .addAction(action(1, ACTION_STOP, getString(R.string.notif_turn_off)))
                .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_dots), getString(R.string.notif_open), openApp).build())
        }
        return b.build()
    }

    companion object {
        /** v2: minimal importance — silent and collapsed (the old «dots» channel was LOW). */
        const val CHANNEL_ID = "dots_v2"
        const val NOTIFICATION_ID = 17
        const val ACTION_STOP = "app.motioncues.STOP"
        const val ACTION_REFRESH = "app.motioncues.REFRESH"
        const val ACTION_MARK_SICK = "app.motioncues.MARK_SICK"
        const val ACTION_MARK_ODD = "app.motioncues.MARK_ODD"
        const val ACTION_STOP_RECORDING = "app.motioncues.STOP_RECORDING"
        const val ACTION_TONE = "app.motioncues.TONE"
        const val EXTRA_AUTO = "auto"

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            runCatching { nm.deleteNotificationChannel("dots") }
            val ch = NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_dots), NotificationManager.IMPORTANCE_MIN).apply {
                description = context.getString(R.string.channel_dots_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }
}
