package app.motioncues.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import android.media.AudioRouting
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Optional 100 Hz test tone. Cap track gain, never change the user's media volume.
 * A2DP can also be a car stereo. Check the active route before unmuting and on changes.
 */
object TonePlayer {
    const val FREQ_HZ = 100
    const val DURATION_MS = 60_000L
    const val VOLUME_CAP = 0.5
    private const val RATE = 48_000
    private const val AMPLITUDE = 0.5
    private const val FADE_MS = 500L

    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var fadingOutTrack: AudioTrack? = null
    private var startedMs = 0L
    private var gain = 0f
    private var sessionId = 0
    private var noisyContext: Context? = null
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                stopImmediate("отключены наушники")
            }
        }
    }

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    internal fun allowedRoute(device: AudioDeviceInfo?): Boolean = when (device?.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET -> true
        else -> false
    }

    fun headphones(context: Context): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any(::allowedRoute)
    }

    private val routeListener = AudioRouting.OnRoutingChangedListener { output ->
        if ((output === track || output === fadingOutTrack) && !allowedRoute(output.routedDevice)) {
            stopImmediate("сменился аудиовыход")
        }
    }

    private fun release(t: AudioTrack) {
        runCatching { t.removeOnRoutingChangedListener(routeListener) }
        runCatching { t.stop() }
        t.release()
    }

    /** Plays the tone; false (and nothing plays) without headphones. Main thread. */
    fun play(context: Context): Boolean {
        val app = context.applicationContext
        if (track != null) return true
        if (!headphones(app)) {
            AppLog.w("TONE", "тон не включён: нет наушников")
            return false
        }
        // Finish any in-flight fade-out before starting a new session.
        fadingOutTrack?.let { old ->
            release(old)
            fadingOutTrack = null
        }
        main.removeCallbacksAndMessages(null)
        val id = ++sessionId

        // Exactly 100 periods of 100 Hz in one second at 48 kHz: the loop joins without a click.
        val frames = RATE
        val pcm = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2 * PI * FREQ_HZ * i / RATE) * AMPLITUDE * Short.MAX_VALUE).toInt().toShort()
            pcm[2 * i] = s
            pcm[2 * i + 1] = s
        }
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        } catch (e: RuntimeException) {
            AppLog.e("TONE", "не удалось создать аудиодорожку", e)
            return false
        }
        try {
            check(t.write(pcm, 0, pcm.size) == pcm.size)
            check(t.setLoopPoints(0, frames, -1) == AudioTrack.SUCCESS)
            check(t.setVolume(0f) == AudioTrack.SUCCESS)
            t.addOnRoutingChangedListener(routeListener, main)
            t.play()
            if (!allowedRoute(t.routedDevice)) {
                release(t)
                return false
            }
        } catch (e: RuntimeException) {
            release(t)
            AppLog.e("TONE", "не удалось запустить тон", e)
            return false
        }
        track = t
        gain = 0f
        startedMs = System.currentTimeMillis()
        _playing.value = true
        registerNoisy(app)
        ramp(t, up = true, id = id)
        main.postDelayed({ if (sessionId == id) stop(app) }, DURATION_MS)
        TripNotifications.offerTone(app, playing = true)
        AppLog.i("TONE", "тон 100 Гц: 60 с")
        return true
    }

    private fun ramp(t: AudioTrack, up: Boolean, id: Int, onDone: (() -> Unit)? = null) {
        val steps = 10
        val initial = gain
        for (k in 1..steps) {
            main.postDelayed({
                if (sessionId != id) return@postDelayed
                if (!allowedRoute(t.routedDevice)) {
                    stopImmediate("сменился аудиовыход")
                    return@postDelayed
                }
                gain = if (up) VOLUME_CAP.toFloat() * k / steps else initial * (steps - k) / steps
                runCatching { t.setVolume(gain) }
                if (k == steps) onDone?.invoke()
            }, FADE_MS * k / steps)
        }
    }

    /** Stops immediately without a fade (e.g. headphones unplugged). Main thread. */
    private fun stopImmediate(reason: String) {
        val t = track ?: fadingOutTrack ?: return
        track = null
        fadingOutTrack = null
        sessionId++
        noisyContext?.let { TripNotifications.cancelTone(it) }
        unregisterNoisy()
        main.removeCallbacksAndMessages(null)
        release(t)
        _playing.value = false
        AppLog.i("TONE", "тон остановлен ($reason) через ${(System.currentTimeMillis() - startedMs) / 1000} с")
    }

    /** Stops early or at the end; fades the track out. Main thread. */
    fun stop(context: Context) {
        val t = track ?: return
        track = null
        TripNotifications.cancelTone(context)
        main.removeCallbacksAndMessages(null)
        val id = sessionId
        fadingOutTrack = t
        _playing.value = false
        ramp(t, up = false, id = id) {
            if (fadingOutTrack === t) {
                fadingOutTrack = null
                release(t)
                unregisterNoisy()
                AppLog.i("TONE", "тон остановлен через ${(System.currentTimeMillis() - startedMs) / 1000} с")
            }
        }
    }

    private fun registerNoisy(app: Context) {
        if (noisyContext != null) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                app.registerReceiver(noisyReceiver, filter)
            }
            noisyContext = app
        }
    }

    private fun unregisterNoisy() {
        val c = noisyContext ?: return
        noisyContext = null
        runCatching { c.unregisterReceiver(noisyReceiver) }
    }
}
