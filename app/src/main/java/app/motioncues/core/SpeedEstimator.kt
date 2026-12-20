package app.motioncues.core

import kotlin.math.abs
import kotlin.math.max

/**
 * Vehicle speed for recordings and the debug screen (it once drove a «flowing» dot mode, removed in v0.4.0).
 *
 * GPS gives speed about once a second. Between fixes the estimate is dead-reckoned with the
 * car's longitudinal acceleration (already filtered, m/s², + = speeding up). Each usable fix
 * pulls the estimate toward GPS by [gpsBlend] (complementary filter).
 *
 * Single-writer: every method is called from one thread; [speedMs] and [available] are
 * published through @Volatile for a drawing thread. Timestamps are nanoseconds on the
 * elapsedRealtimeNanos clock. No allocation per call.
 */
class SpeedEstimator(
    /** Fraction of the GPS error removed per fix (complementary filter), 0..1. */
    val gpsBlend: Double = 0.6,
    /** Without a usable fix for this long the estimate is unavailable and decays to zero. */
    val staleAfterSeconds: Double = 3.0,
    /** How fast the speed decays to zero once stale, m/s per second. */
    val staleDecayMs2: Double = 4.0,
) {
    /** Estimated speed, m/s, never negative. */
    @Volatile
    var speedMs: Float = 0f
        private set

    /** true while GPS fixes keep arriving (last usable fix younger than staleAfterSeconds). */
    @Volatile
    var available: Boolean = false
        private set

    private var est = 0.0
    private var hasFix = false
    private var lastUsableNanos = 0L
    private var lastAcceptedNanos = 0L
    private var pendingValid = false
    private var pendingSpeed = 0.0
    private var lastAccelNanos = NONE
    private var lastTickNanos = NONE

    /** GPS fix. speedMs < 0 means the fix has no speed; accuracyM < 0 means unknown accuracy. */
    fun onGps(speedMs: Float, accuracyM: Float, tNanos: Long) {
        if (!(speedMs >= 0f)) return
        if (accuracyM >= 0f && !(accuracyM <= MAX_ACCURACY_M)) return
        val gps = speedMs.toDouble().coerceAtMost(MAX_SPEED_MS)
        lastUsableNanos = tNanos
        // First fix, or the estimate has fully decayed: trust GPS directly.
        if (!hasFix || (!available && est <= 0.0)) {
            snap(gps, tNanos)
            return
        }
        val error = gps - est
        val sinceAccepted = ((tNanos - lastAcceptedNanos) / 1e9).coerceAtLeast(0.0)
        val limit = max(OUTLIER_BASE_MS, OUTLIER_ACCEL_MS2 * sinceAccepted)
        if (abs(error) > limit) {
            // One rejected fix is a glitch; two that agree with each other are a real change.
            if (pendingValid && abs(gps - pendingSpeed) <= AGREE_MS) {
                snap(gps, tNanos)
            } else {
                pendingValid = true
                pendingSpeed = gps
            }
            return
        }
        est = (est + gpsBlend * error).coerceIn(0.0, MAX_SPEED_MS)
        lastAcceptedNanos = tNanos
        pendingValid = false
        available = true
        publish()
    }

    /** Car longitudinal acceleration sample (m/s²). Integrates between fixes. */
    fun onAccel(lonMs2: Float, tNanos: Long) {
        val prev = lastAccelNanos
        lastAccelNanos = tNanos
        if (prev == NONE || !available) return
        val dt = ((tNanos - prev) / 1e9).coerceIn(0.0, MAX_ACCEL_DT_S)
        est = (est + lonMs2 * dt).coerceIn(0.0, MAX_SPEED_MS)
        publish()
    }

    /** Call regularly (e.g. every accel sample is fine, or every frame) to update staleness/decay. */
    fun tick(tNanos: Long) {
        val prev = lastTickNanos
        lastTickNanos = tNanos
        if (available && (tNanos - lastUsableNanos) / 1e9 > staleAfterSeconds) {
            available = false
        }
        if (available || prev == NONE || est <= 0.0) return
        val dt = ((tNanos - prev) / 1e9).coerceIn(0.0, MAX_TICK_DT_S)
        est = max(0.0, est - staleDecayMs2 * dt)
        publish()
    }

    fun reset() {
        est = 0.0
        hasFix = false
        lastUsableNanos = 0L
        lastAcceptedNanos = 0L
        pendingValid = false
        pendingSpeed = 0.0
        lastAccelNanos = NONE
        lastTickNanos = NONE
        speedMs = 0f
        available = false
    }

    private fun snap(value: Double, tNanos: Long) {
        est = value.coerceIn(0.0, MAX_SPEED_MS)
        hasFix = true
        lastAcceptedNanos = tNanos
        pendingValid = false
        available = true
        publish()
    }

    private fun publish() {
        speedMs = est.toFloat()
    }

    companion object {
        const val MAX_SPEED_MS = 70.0
        const val MAX_ACCURACY_M = 25.0

        /** A fix further than max(this, OUTLIER_ACCEL_MS2 × dt) from the estimate is an outlier. */
        private const val OUTLIER_BASE_MS = 4.0
        private const val OUTLIER_ACCEL_MS2 = 3.0

        /** Two rejected fixes within this of each other mean a real change. */
        private const val AGREE_MS = 2.0
        private const val MAX_ACCEL_DT_S = 0.05
        private const val MAX_TICK_DT_S = 0.1
        private const val NONE = Long.MIN_VALUE
    }
}
