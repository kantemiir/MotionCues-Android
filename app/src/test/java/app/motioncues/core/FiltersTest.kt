package app.motioncues.core

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class FiltersTest {
    private val rate = 200.0
    private val dt = 1.0 / rate

    /** Peak output amplitude of the processing chain for a unit sine, measured after a settling time. */
    private fun chainAmplitude(freqHz: Double): Double {
        val hp = HighPass1(MotionProcessor.HIGH_PASS_HZ)
        val lp = LowPass2(MotionProcessor.LOW_PASS_HZ)
        var peak = 0.0
        val total = (60 * rate).toInt()
        for (i in 0 until total) {
            val x = sin(2 * PI * freqHz * i * dt)
            val y = lp.step(hp.step(x, dt), dt)
            if (i > total / 2) peak = maxOf(peak, abs(y))
        }
        return peak
    }

    @Test
    fun carManoeuvresPassThrough() {
        // Braking, speeding up and lane changes sit at roughly 0.1–0.5 Hz.
        assertTrue(chainAmplitude(0.3) > 0.85)
        assertTrue(chainAmplitude(0.15) > 0.85)
    }

    @Test
    fun handShakeIsCut() {
        // 2 Hz cut-off (v2 default, less lag): 5 Hz is cut to under a third, 10 Hz to under a tenth.
        assertTrue(chainAmplitude(5.0) < 0.3)
        assertTrue(chainAmplitude(10.0) < 0.1)
    }

    @Test
    fun constantOffsetIsRemoved() {
        val hp = HighPass1(MotionProcessor.HIGH_PASS_HZ)
        val lp = LowPass2(MotionProcessor.LOW_PASS_HZ)
        var y = 0.0
        for (i in 0 until (200 * rate).toInt()) y = lp.step(hp.step(1.0, dt), dt)
        assertTrue(abs(y) < 0.05)
    }
}
