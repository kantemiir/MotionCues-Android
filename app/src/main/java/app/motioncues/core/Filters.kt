package app.motioncues.core

import kotlin.math.PI

/** First-order low-pass filter that handles a variable time step. */
class LowPass1(private val cutoffHz: Double) {
    private val rc = 1.0 / (2.0 * PI * cutoffHz)
    private var y = 0.0
    private var primed = false

    fun step(x: Double, dt: Double): Double {
        if (!primed) {
            y = x
            primed = true
            return y
        }
        val a = dt / (rc + dt)
        y += a * (x - y)
        return y
    }

    fun reset() {
        primed = false
        y = 0.0
    }
}

/**
 * Second-order low-pass filter: two cascaded first-order stages.
 * Each stage gets cutoff / 0.6436, so the -3 dB point of the pair lands on [cutoffHz].
 */
class LowPass2(val cutoffHz: Double) {
    private val a = LowPass1(cutoffHz / 0.6436)
    private val b = LowPass1(cutoffHz / 0.6436)

    fun step(x: Double, dt: Double): Double = b.step(a.step(x, dt), dt)

    fun reset() {
        a.reset()
        b.reset()
    }
}

/** First-order high-pass filter that handles a variable time step. Removes drift and road slope. */
class HighPass1(val cutoffHz: Double) {
    private val rc = 1.0 / (2.0 * PI * cutoffHz)
    private var y = 0.0
    private var xPrev = 0.0
    private var primed = false

    fun step(x: Double, dt: Double): Double {
        if (!primed) {
            xPrev = x
            y = 0.0
            primed = true
            return 0.0
        }
        val a = rc / (rc + dt)
        y = a * (y + x - xPrev)
        xPrev = x
        return y
    }

    fun reset() {
        primed = false
        y = 0.0
        xPrev = 0.0
    }
}

/**
 * Second-order high-pass filter: two cascaded first-order stages.
 * Each stage gets cutoff × 0.6436, so the -3 dB point of the pair lands on [cutoffHz].
 */
class HighPass2(val cutoffHz: Double) {
    private val a = HighPass1(cutoffHz * 0.6436)
    private val b = HighPass1(cutoffHz * 0.6436)

    fun step(x: Double, dt: Double): Double = b.step(a.step(x, dt), dt)

    fun reset() {
        a.reset()
        b.reset()
    }
}

/**
 * High-pass for the overlay. The gravity estimator already absorbs part of a manoeuvre.
 * Letting a second exponential average learn the whole brake creates a fictitious
 * acceleration on release. Limit the drift learned per second, and account for the
 * simultaneous gravity correction along this axis. Reacquire persistent offsets
 * (e.g. starting mid-turn) instead of treating them as a permanent manoeuvre.
 */
internal class MotionBaseline(cutoffHz: Double) {
    private val rate = 2.0 * PI * cutoffHz
    private var bias = 0.0
    private var sustained = 0.0
    private var primed = false

    fun step(x: Double, dt: Double, gravityCorrection: Double): Double {
        if (!primed) {
            bias = x
            primed = true
        }
        val residual = x - bias
        sustained = if (kotlin.math.abs(residual) > 0.35) sustained + dt else (sustained - 3 * dt).coerceAtLeast(0.0)
        val tracking = ((sustained - 12.0) / 3.0).coerceIn(0.0, 1.0)
        // Smooth transition between following small offsets and protecting a manoeuvre.
        val quiet = ((0.55 - kotlin.math.abs(residual)) / 0.20).coerceIn(0.0, 1.0)
        val follow = maxOf(quiet, tracking)
        val k = rate * (1.0 + quiet) * dt
        val alpha = k / (1.0 + k)
        bias += alpha * (residual * follow + residual.coerceIn(-0.12, 0.12) * (1.0 - follow))
        bias -= x * gravityCorrection * (1.0 - follow)
        // The gravity correction also removes a pre-existing bias over time.
        bias -= bias * gravityCorrection
        return x - bias
    }

    fun prime(value: Double) {
        bias = value
        primed = true
        sustained = 0.0
    }

    fun reset() {
        primed = false
        sustained = 0.0
    }
}
