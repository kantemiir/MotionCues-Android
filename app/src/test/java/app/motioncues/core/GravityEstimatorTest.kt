package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GravityEstimatorTest {
    private val g = 9.81f
    private val stepNanos = 2_500_000L // 400 Hz

    @Test
    fun stillPhoneSettlesOnGravity() {
        val e = GravityEstimator()
        var t = 1_000_000_000L
        repeat(400) { e.onAccel(0f, 0f, g, t); e.onGyro(0f, 0f, 0f, t); t += stepNanos }
        assertEquals(0.0, e.gx, 1e-6)
        assertEquals(g.toDouble(), e.gz, 1e-4)
    }

    /** The core of the fix: 10 s of steady braking must not be swallowed as gravity. */
    @Test
    fun sustainedAccelerationSurvivesWithSlowCorrection() {
        fun linearForwardAfter10s(tau: Double): Double {
            val e = GravityEstimator(tau)
            var t = 1_000_000_000L
            repeat(400) { e.onAccel(0f, 0f, g, t); e.onGyro(0f, 0f, 0f, t); t += stepNanos }
            repeat(4000) { e.onAccel(0f, 1f, g, t); e.onGyro(0f, 0f, 0f, t); t += stepNanos } // 1 m/s² forward
            return 1.0 - e.gy
        }
        val slow = linearForwardAfter10s(15.0)
        val fast = linearForwardAfter10s(1.0)
        assertTrue("slow=$slow", slow > 0.45)
        assertTrue("an Android-like fast correction loses it: fast=$fast", fast < 0.01)
    }

    /** Turning the phone is tracked by the gyroscope, not mistaken for acceleration. */
    @Test
    fun followsRotationFromGyro() {
        val e = GravityEstimator()
        val w = 0.5f // rad/s about the X axis
        var t = 1_000_000_000L
        repeat(400) { e.onAccel(0f, 0f, g, t); e.onGyro(0f, 0f, 0f, t); t += stepNanos }
        val steps = (Math.PI / 2 / w / (stepNanos / 1e9)).toInt() // a quarter turn
        var maxLinear = 0.0
        for (i in 1..steps) {
            val th = w * i * stepNanos / 1e9
            val ay = (g * sin(th)).toFloat()
            val az = (g * cos(th)).toFloat()
            e.onGyro(w, 0f, 0f, t)
            e.onAccel(0f, ay, az, t)
            val lin = sqrt((ay - e.gy) * (ay - e.gy) + (az - e.gz) * (az - e.gz))
            maxLinear = maxOf(maxLinear, lin)
            t += stepNanos
        }
        assertTrue("phantom acceleration while turning: $maxLinear", maxLinear < 0.1)
        assertEquals(g.toDouble(), e.gy, 0.05)
        assertTrue(abs(e.gz) < 0.05)
    }

    @Test
    fun shakingDoesNotCorrect() {
        val e = GravityEstimator(tauSeconds = 0.5)
        var t = 1_000_000_000L
        repeat(400) { e.onAccel(0f, 0f, g, t); t += stepNanos }
        repeat(400) { e.onAccel(0f, 6f, g + 4f, t); t += stepNanos } // |a| far from 1 g
        assertEquals(0.0, e.gy, 1e-6)
    }

    @Test
    fun initialBumpIsNormalisedToEarth() {
        val e = GravityEstimator()
        e.onAccel(0f, 0f, 16f, 1_000_000_000L)
        assertTrue(e.ready)
        assertEquals(GravityEstimator.EARTH, e.gz, 1e-4)
    }

    /**
     * 4 s of braking at 2 m/s², phone flat. With the slow own gravity most of it survives
     * (what remains is set by the spec's 0.03 Hz drift filter, ≈ −0.65); an Android-like fast
     * gravity correction leaves almost nothing.
     */
    @Test
    fun processorWithOwnGravityKeepsSteadyBraking() {
        fun lonAfterBraking(tau: Double): MotionProcessor {
            val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = true, gravityTauS = tau))
            var t = 1_000_000_000L
            repeat(800) { p.onGyro(0f, 0f, 0f, t); p.onAccel(0f, 0f, g, t); t += stepNanos } // 2 s still
            repeat(1600) { p.onGyro(0f, 0f, 0f, t); p.onAccel(0f, -2f, g, t); t += stepNanos } // 4 s braking
            return p
        }
        val own = lonAfterBraking(15.0)
        val androidLike = lonAfterBraking(1.0)
        assertTrue("own lon=${own.lon}", own.lon < -0.5f)
        assertTrue("lat=${own.lat}", abs(own.lat) < 0.05f)
        assertTrue("android-like lon=${androidLike.lon}", androidLike.lon > -0.15f)
    }
}
