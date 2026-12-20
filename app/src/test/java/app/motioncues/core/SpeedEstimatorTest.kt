package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedEstimatorTest {

    /** Drives an estimator with 200 Hz accel samples and tracks the lowest speed seen. */
    private class Rig(val est: SpeedEstimator = SpeedEstimator()) {
        var t = 1_000_000_000L
        var minSpeed = Float.MAX_VALUE

        fun gps(speed: Float, accuracy: Float = 5f) = est.onGps(speed, accuracy, t)

        fun advance(seconds: Double, lon: Float = 0f) {
            val n = Math.round(seconds * 200.0).toInt()
            repeat(n) {
                t += STEP_NANOS
                est.onAccel(lon, t)
                est.tick(t)
                if (est.speedMs < minSpeed) minSpeed = est.speedMs
            }
        }
    }

    @Test
    fun steadyGpsHoldsSpeed() {
        val r = Rig()
        r.gps(10f)
        repeat(5) {
            r.advance(1.0)
            r.gps(10f)
        }
        assertEquals(10.0, r.est.speedMs.toDouble(), 0.05)
        assertTrue(r.est.available)
    }

    @Test
    fun deadReckoningFollowsBraking() {
        val r = Rig()
        r.gps(15f)
        for (k in 1..4) {
            val trueStart = 15.0 - 2.0 * (k - 1)
            r.advance(0.5, -2f)
            assertEquals(trueStart - 1.0, r.est.speedMs.toDouble(), 0.6)
            r.advance(0.5, -2f)
            r.gps((15.0 - 2.0 * k).toFloat())
        }
        assertEquals(7.0, r.est.speedMs.toDouble(), 0.5)
    }

    @Test
    fun singleZeroFixIsIgnored() {
        val r = Rig()
        r.gps(8f)
        repeat(5) {
            r.advance(1.0)
            r.gps(8f)
        }
        r.minSpeed = Float.MAX_VALUE
        r.advance(1.0)
        r.gps(0f)
        repeat(5) {
            r.advance(1.0)
            r.gps(8f)
        }
        assertTrue("min speed ${r.minSpeed}", r.minSpeed >= 6f)
    }

    @Test
    fun twoAgreeingRejectedFixesAreARealChange() {
        val r = Rig()
        r.gps(10f)
        repeat(4) {
            r.advance(1.0)
            r.gps(10f)
        }
        repeat(3) {
            r.advance(1.0)
            r.gps(2f)
        }
        assertEquals(2.0, r.est.speedMs.toDouble(), 0.5)
    }

    @Test
    fun staleEstimateDecaysToZero() {
        val r = Rig()
        r.gps(10f)
        r.advance(1.0)
        r.gps(10f)
        r.advance(r.est.staleAfterSeconds + 3.0)
        assertEquals(0f, r.est.speedMs, 0f)
        assertFalse(r.est.available)
    }

    @Test
    fun unusableFixesAreIgnored() {
        val r = Rig()
        r.gps(10f)
        repeat(3) {
            r.advance(1.0)
            r.gps(10f)
        }
        val before = r.est.speedMs
        r.gps(-1f)
        assertEquals(before, r.est.speedMs, 0f)
        r.gps(2f, 60f)
        assertEquals(before, r.est.speedMs, 0f)
    }

    private companion object {
        const val STEP_NANOS = 5_000_000L
    }
}
