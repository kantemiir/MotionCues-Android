package app.motioncues.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lab: a soft «whoosh» (low-passed noise, 300 ms, fade in and out) panned to one ear or both.
 * Three static [AudioTrack] instances (left, centre, right) are built once per trip so [play]
 * does no allocations or AudioTrack creation on the main thread during a manoeuvre.
 */
object SoundCue {
    private const val RATE = 44_100
    private const val LENGTH_S = 0.3
    private const val AMPLITUDE = 0.22

    private var trackLeft: AudioTrack? = null
    private var trackCenter: AudioTrack? = null
    private var trackRight: AudioTrack? = null
    private var prepared = false

    fun prepare() {
        if (prepared) return
        val n = (RATE * LENGTH_S).toInt()
        val mono = FloatArray(n)
        val rnd = Random(7)
        var lp1 = 0.0
        var lp2 = 0.0
        val a = 0.06 // one-pole low pass twice: a dull rush, not a hiss
        for (i in 0 until n) {
            val white = rnd.nextDouble() * 2 - 1
            lp1 += (white - lp1) * a
            lp2 += (lp1 - lp2) * a
            val env = sin(PI * i / n) // smooth rise and fall
            mono[i] = (lp2 * env).toFloat()
        }
        // Normalise to a peak of 1; AMPLITUDE sets the loudness.
        val peak = mono.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-6f)
        for (i in mono.indices) mono[i] /= peak

        runCatching {
            trackLeft = buildTrack(mono, pan = -1f)
            trackCenter = buildTrack(mono, pan = 0f)
            trackRight = buildTrack(mono, pan = 1f)
            prepared = true
        }.onFailure {
            AppLog.e("LAB", "не удалось подготовить звуковые подсказки", it)
            release()
        }
    }

    private fun buildTrack(mono: FloatArray, pan: Float): AudioTrack {
        val left = if (pan > 0f) 1f - pan else 1f
        val right = if (pan < 0f) 1f + pan else 1f
        val pcm = ShortArray(mono.size * 2)
        for (i in mono.indices) {
            val v = mono[i] * AMPLITUDE
            pcm[2 * i] = (v * left * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            pcm[2 * i + 1] = (v * right * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
            .also { it.write(pcm, 0, pcm.size) }
    }

    /** [pan] −1 = left ear, 0 = both, 1 = right ear. Main thread. */
    fun play(pan: Float) {
        val t = when {
            pan < -0.1f -> trackLeft
            pan > 0.1f -> trackRight
            else -> trackCenter
        } ?: return
        runCatching {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            check(t.setVolume(0f) == AudioTrack.SUCCESS)
            t.play()
            if (TonePlayer.allowedRoute(t.routedDevice)) t.setVolume(1f) else t.stop()
        }.onFailure { AppLog.e("LAB", "звук не прошёл", it) }
    }

    fun release() {
        for (t in listOf(trackLeft, trackCenter, trackRight)) {
            runCatching {
                if (t?.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
                t?.release()
            }
        }
        trackLeft = null
        trackCenter = null
        trackRight = null
        prepared = false
    }
}
