package app.motioncues.engine

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.motioncues.core.BreathPacer

/**
 * Vibrations of the stage 6 modules. [VibrationAttributes.USAGE_PHYSICAL_EMULATION]: allowed from the
 * background and not muted by silent mode or «Не беспокоить» (checked on the test phone in stage 5).
 */
object Haptics {
    private val attrs = VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_PHYSICAL_EMULATION).build()

    private fun vibrator(context: Context): Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }

    /** vibrate(effect, VibrationAttributes) exists from Android 13; Android 12 gets the plain call. */
    private fun Vibrator.go(effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= 33) vibrate(effect, attrs) else vibrate(effect)
    }

    private fun play(context: Context, effect: VibrationEffect) {
        runCatching { vibrator(context)?.go(effect) }.onFailure { AppLog.e("HAPTIC", "вибрация не прошла", it) }
    }

    /** A soft single nudge: «поднимите телефон», «пауза». */
    fun nudge(context: Context) = play(context, VibrationEffect.createOneShot(60, 110))

    /** Lab: start of a turn — one firm short tap. */
    fun tap(context: Context) = play(context, VibrationEffect.createOneShot(35, 200))

    /** Lab: start of a hard brake — two quick taps. */
    fun doubleTap(context: Context) =
        play(context, VibrationEffect.createWaveform(longArrayOf(0, 30, 70, 30), intArrayOf(0, 200, 0, 200), -1))

    /** End of a pause: two short pulses. */
    fun pauseEnd(context: Context) =
        play(context, VibrationEffect.createWaveform(longArrayOf(0, 70, 120, 70), intArrayOf(0, 160, 0, 160), -1))

    /**
     * Breathing by vibration: rises over the inhale and fades over the exhale, repeating until [stop].
     * Steps of [STEP_MS]; amplitudes stay low (≤ [MAX_AMPLITUDE]) — a hum, not a buzz.
     */
    fun breathe(context: Context, perMin: Double) {
        val v = vibrator(context) ?: return
        val periodMs = (BreathPacer.period(perMin) * 1000).toLong()
        val steps = (periodMs / STEP_MS).toInt()
        val timings = LongArray(steps) { STEP_MS }
        val amps = IntArray(steps) { i ->
            val level = BreathPacer.level(i * STEP_MS / 1000.0, perMin)
            if (v.hasAmplitudeControl()) (level * MAX_AMPLITUDE).toInt() else if (level > 0.5) 255 else 0
        }
        runCatching { v.go(VibrationEffect.createWaveform(timings, amps, 0)) }
            .onFailure { AppLog.e("HAPTIC", "вибрация дыхания не прошла", it) }
    }

    fun stop(context: Context) {
        runCatching { vibrator(context)?.cancel() }
    }

    private const val STEP_MS = 100L
    private const val MAX_AMPLITUDE = 90
}
