package app.motioncues.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import app.motioncues.StartCuesActivity
import app.motioncues.R

/**
 * Notifications besides the service's own one: «похоже, вы в машине» when the system did not let the
 * dots start by themselves, and the «Тон 100 Гц» offer at the start of a trip.
 */
object TripNotifications {
    const val CHANNEL_ID = "trip"
    private const val ID_OFFER = 19
    private const val ID_TONE = 21

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        // Channels of earlier versions (ratings, 5-minute reminders) are gone with them.
        for (old in listOf("remind")) runCatching { nm.deleteNotificationChannel(old) }
        val ch = NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_trip), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_trip_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    /**
     * «Тон 100 Гц» at the start of a trip: the warning and a «Включить» button. The tone plays only
     * through headphones; the button goes to the service.
     */
    fun offerTone(context: Context, playing: Boolean = false) {
        val play = PendingIntent.getService(
            context, 60,
            Intent(context, MotionService::class.java).setAction(MotionService.ACTION_TONE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dots)
            .setContentTitle(context.getString(if (playing) R.string.tone_playing else R.string.tone_offer_title))
            .setContentText(context.getString(R.string.tone_offer_text))
            .setStyle(Notification.BigTextStyle().bigText(context.getString(R.string.tone_offer_long)))
            .addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_dots), context.getString(if (playing) R.string.tone_stop else R.string.tone_offer_play), play).build())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(if (playing) TonePlayer.DURATION_MS else TONE_TIMEOUT_MS)
            .build()
        notify(context, ID_TONE, n)
    }

    fun cancelTone(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_TONE)
    }

    /** The car was detected but Android refused to start the dots from the background. */
    fun offerStart(context: Context) {
        val open = PendingIntent.getActivity(
            context, 3,
            Intent(context, StartCuesActivity::class.java)
                .putExtra(StartCuesActivity.EXTRA_START_AUTO, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dots)
            .setContentTitle(context.getString(R.string.offer_start_title))
            .setContentText(context.getString(R.string.offer_start_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(OFFER_TIMEOUT_MS)
            .build()
        notify(context, ID_OFFER, n)
    }

    fun cancelOffer(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_OFFER)
    }

    private fun notify(context: Context, id: Int, n: Notification) {
        // Without the notification permission this is silently dropped by the system.
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, n) }
            .onFailure { AppLog.e("TRIP", "не удалось показать уведомление", it) }
    }

    private const val OFFER_TIMEOUT_MS = 15 * 60_000L
    private const val TONE_TIMEOUT_MS = 10 * 60_000L
}
