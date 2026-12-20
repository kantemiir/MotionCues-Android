package app.motioncues.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import app.motioncues.core.TripEvent
import app.motioncues.core.TripEvents
import app.motioncues.settings.SettingsRepository
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Auto start and stop: Google's Activity Recognition Transition API tells when the phone starts
 * and stops riding in a vehicle (IN_VEHICLE ENTER / EXIT). Enter → the dots switch on by
 * themselves; exit → they switch off, but only if they were switched on by detection.
 *
 * Google does not promise how fast the transitions come; expect a minute or two of driving. The exit is
 * also taken from Google's «walking» and from the step detector ([WalkDetector]), which are faster.
 * Registrations are lost on reboot and app update — [BootReceiver] and the app start renew them.
 */
object VehicleDetector {
    enum class Status { OFF, NO_PERMISSION, STARTING, ON, FAILED }

    private val _status = MutableStateFlow(Status.OFF)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _suppressed = MutableStateFlow(false)
    /** The user switched the dots off during this ride: no auto start until the ride ends. */
    val suppressed: StateFlow<Boolean> = _suppressed.asStateFlow()

    private const val PREF_SUPPRESSED_UNTIL = "auto_suppressed_until"
    /** A manual stop holds auto start back until a vehicle exit, at most this long. */
    private const val SUPPRESS_MAX_MS = 3 * 3600_000L

    const val ACTION_TRANSITION = "app.motioncues.VEHICLE_TRANSITION"
    private const val LAST_EVENT = "transition_elapsed_ns"
    private const val BOOT = "transition_boot"
    private var requestId = 0

    private fun boot(context: Context) =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    private fun remember(context: Context, time: Long) {
        prefs(context).edit().putInt(BOOT, boot(context)).putLong(LAST_EVENT, time).apply()
    }

    fun receive(context: Context, events: List<TripEvent>, done: (() -> Unit)? = null) {
        val prefs = prefs(context)
        val last = if (prefs.getInt(BOOT, -2) == boot(context)) prefs.getLong(LAST_EVENT, -1) else -1L
        val batch = TripEvents(last)
        val e = batch.accept(SystemClock.elapsedRealtimeNanos(), events)
        if (batch.last != last) remember(context, batch.last)
        if (e == null) {
            done?.invoke()
            return
        }
        if (batch.sawExit) clearSuppression(context)
        onTransition(context, e.enter, e.source, done)
    }

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    /** Registers or removes the transition updates to match the setting and the permission. Main thread. */
    @SuppressLint("MissingPermission") // checked just above the request
    fun refresh(context: Context, done: (() -> Unit)? = null) {
        val id = ++requestId
        val app = context.applicationContext
        isSuppressed(app)
        val client = ActivityRecognition.getClient(app)
        val pi = pendingIntent(app)
        val enabled = SettingsRepository.dots.value.autoStart
        if (!enabled || app.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
            _status.value = if (enabled) Status.NO_PERMISSION else Status.OFF
            runCatching { client.removeActivityTransitionUpdates(pi) }
            if (!enabled) {
                TripNotifications.cancelOffer(app)
                MotionControl.cancelPendingAuto(app)
            }
            done?.invoke()
            return
        }
        val request = ActivityTransitionRequest(
            listOf(
                ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.IN_VEHICLE)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                    .build(),
                ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.IN_VEHICLE)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                    .build(),
                // Walking often comes sooner than the vehicle exit; it ends the trip too.
                ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.WALKING)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                    .build(),
            ),
        )
        _status.value = Status.STARTING
        try {
            client.requestActivityTransitionUpdates(request, pi)
                .addOnCompleteListener { done?.invoke() }
                .addOnSuccessListener {
                    if (id != requestId) return@addOnSuccessListener
                    if (_status.value != Status.ON) AppLog.i("AUTO", "распознавание поездки в машине включено")
                    _status.value = Status.ON
                }
                .addOnFailureListener { e ->
                    if (id != requestId) return@addOnFailureListener
                    _status.value = Status.FAILED
                    AppLog.e("AUTO", "распознавание поездки недоступно (сервисы Google?)", e)
                }
        } catch (e: SecurityException) {
            done?.invoke()
            _status.value = Status.NO_PERMISSION
            AppLog.e("AUTO", "нет разрешения на распознавание активности", e)
        } catch (e: RuntimeException) {
            done?.invoke()
            _status.value = Status.FAILED
            AppLog.e("AUTO", "не удалось включить распознавание поездки", e)
        }
    }

    /**
     * In or out of a vehicle. Also called by the debug screen to test without driving. Main thread.
     * [onDone] runs once the start attempt has settled (for a broadcast receiver's goAsync).
     */
    fun onTransition(context: Context, enter: Boolean, source: String, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        if (enter) {
            AppLog.i("AUTO", "в машине ($source)")
            if (!SettingsRepository.dots.value.autoStart || !hasPermission(app) || MotionControl.running.value || MotionControl.starting) {
                onDone?.invoke()
                return
            }
            if (isSuppressed(app)) {
                AppLog.i("AUTO", "автозапуск пропущен: точки выключены вручную в этой поездке")
                onDone?.invoke()
                return
            }
            var failed = false
            MotionControl.start(app, source = "автозапуск: $source", auto = true) {
                failed = true
                TripNotifications.offerStart(app)
            }
            // The overlay window becomes visible asynchronously; give it time before letting go.
            Handler(Looper.getMainLooper()).postDelayed({
                if (!failed) TripNotifications.cancelOffer(app)
                onDone?.invoke()
            }, SETTLE_MS)
        } else {
            AppLog.i("AUTO", "вышли из машины ($source)")
            TripNotifications.cancelOffer(app)
            clearSuppression(app)
            MotionControl.cancelPendingAuto(app)
            if (MotionControl.running.value && TripManager.state.value.auto) {
                MotionControl.stop(app, source = "автостоп: $source", manual = false)
            }
            onDone?.invoke()
        }
    }

    /**
     * The user switched the dots off (button, notification, tile). Google keeps reporting «in a
     * vehicle» during the same ride, and the dots used to come back a minute later (2026-11-18):
     * hold auto start back until the vehicle exit, at most [SUPPRESS_MAX_MS].
     */
    fun onManualStop(context: Context) {
        remember(context, SystemClock.elapsedRealtimeNanos())
        prefs(context).edit().putLong(PREF_SUPPRESSED_UNTIL, System.currentTimeMillis() + SUPPRESS_MAX_MS).apply()
        _suppressed.value = true
        AppLog.i("AUTO", "точки выключены вручную — автозапуск ждёт конца поездки")
    }

    private fun isSuppressed(context: Context): Boolean {
        val s = System.currentTimeMillis() < prefs(context).getLong(PREF_SUPPRESSED_UNTIL, 0L)
        _suppressed.value = s
        return s
    }

    private fun clearSuppression(context: Context) {
        if (prefs(context).contains(PREF_SUPPRESSED_UNTIL)) prefs(context).edit().remove(PREF_SUPPRESSED_UNTIL).apply()
        _suppressed.value = false
    }

    private fun prefs(context: Context) = context.getSharedPreferences("motioncues", Context.MODE_PRIVATE)

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, VehicleReceiver::class.java).setAction(ACTION_TRANSITION),
            // Mutable: Google Play services adds the transition result to this intent.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

    private const val SETTLE_MS = 3_000L
}

/** Receives the vehicle transitions from Google Play services. */
class VehicleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != VehicleDetector.ACTION_TRANSITION || !ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val events = result.transitionEvents.mapNotNull {
            val enter = it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
            when (it.activityType) {
                DetectedActivity.IN_VEHICLE -> TripEvent(it.elapsedRealTimeNanos, enter, "распознавание")
                DetectedActivity.WALKING -> if (enter) TripEvent(it.elapsedRealTimeNanos, false, "пешком") else null
                else -> null
            }
        }
        val pending = goAsync()
        VehicleDetector.receive(context, events) { pending.finish() }
    }
}

/** Renews the transition registration after a reboot or an app update (both drop it). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                AppLog.i("AUTO", "обновляю распознавание поездки: ${intent.action}")
                val pending = goAsync()
                val main = Handler(Looper.getMainLooper())
                var finished = false
                val finish = Runnable {
                    if (!finished) pending.finish()
                    finished = true
                }
                main.postDelayed(finish, 7500L)
                VehicleDetector.refresh(context) {
                    main.removeCallbacks(finish)
                    finish.run()
                }
            }
        }
    }
}
