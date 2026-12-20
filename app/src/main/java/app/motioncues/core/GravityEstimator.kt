package app.motioncues.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Own estimate of the gravity direction in phone coordinates.
 *
 * Why: Android's TYPE_GRAVITY / TYPE_LINEAR_ACCELERATION pull the gravity estimate toward
 * the accelerometer within a couple of seconds, so a sustained brake or speed-up gets
 * counted as gravity and vanishes (trip 2026-11-17: 12 s of +0.7 m/s² integrated to ≈ 0).
 *
 * Here gravity follows the phone's rotation from the gyroscope and is pulled toward the
 * accelerometer only slowly, with time constant [tauSeconds]. Samples whose magnitude is far
 * from 1 g (shaking, bumps) do not correct it at all.
 */
class GravityEstimator(var tauSeconds: Double = DEFAULT_TAU_S) {
    var gx = 0.0
        private set
    var gy = 0.0
        private set
    var gz = 0.0
        private set
    var ready = false
        private set

    var correction = 0.0
        private set

    private var lastAccNanos = 0L
    private var lastGyroNanos = 0L

    /** Gyroscope sample, rad/s, device axes. */
    fun onGyro(wx: Float, wy: Float, wz: Float, tNanos: Long) {
        val prev = lastGyroNanos
        lastGyroNanos = tNanos
        if (!ready || prev == 0L) return
        val dt = ((tNanos - prev) / 1e9).coerceIn(0.0, 0.05)
        // Rodrigues rotation by -ω dt. Unlike a normalized Euler step, this also
        // preserves the component parallel to the axis on fast, oblique rotations.
        val x = wx * dt
        val y = wy * dt
        val z = wz * dt
        val angle = sqrt(x*x + y*y + z*z)
        if (angle < 1e-9) return
        val s = kotlin.math.sin(angle) / angle
        val c = kotlin.math.cos(angle)
        val dot = (x*gx + y*gy + z*gz) * ((1 - c) / (angle * angle))
        val cx = y * gz - z * gy
        val cy = z * gx - x * gz
        val cz = x * gy - y * gx
        gx = c * gx - s * cx + dot * x
        gy = c * gy - s * cy + dot * y
        gz = c * gz - s * cz + dot * z
    }

    /** Raw accelerometer sample, m/s², device axes. */
    fun onAccel(ax: Float, ay: Float, az: Float, tNanos: Long) {
        correction = 0.0
        val prev = lastAccNanos
        lastAccNanos = tNanos
        if (!ready) {
            val mag = sqrt((ax * ax + ay * ay + az * az).toDouble())
            if (mag > 1.0) {
                // If the very first sample arrives during a bump, keep its direction but clamp length to 1 g
                // so onGyro does not preserve a distorted gravity magnitude for ~15 s.
                val k = if (abs(mag - EARTH) > REJECT_MS2) EARTH / mag else 1.0
                gx = ax * k; gy = ay * k; gz = az * k
                ready = true
            }
            return
        }
        val dt = if (prev == 0L) 0.005 else ((tNanos - prev) / 1e9).coerceIn(0.0, 0.05)
        val mag = sqrt((ax * ax + ay * ay + az * az).toDouble())
        if (abs(mag - EARTH) > REJECT_MS2) return
        val a = dt / (tauSeconds + dt)
        correction = a
        gx += a * (ax - gx)
        gy += a * (ay - gy)
        gz += a * (az - gz)
    }

    fun reset() {
        ready = false
        gx = 0.0; gy = 0.0; gz = 0.0
        lastAccNanos = 0L
        lastGyroNanos = 0L
    }

    companion object {
        const val DEFAULT_TAU_S = 15.0
        const val EARTH = 9.80665
        /** Accelerometer samples further than this from 1 g are shaking or bumps: no correction. */
        const val REJECT_MS2 = 1.5
    }
}
