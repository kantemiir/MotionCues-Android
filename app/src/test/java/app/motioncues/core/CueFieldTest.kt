package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CueFieldTest {
    private val dt = 1.0 / 120
    private val d = Tuning.DEFAULT
    private val gain = 60.0 // «Норма»

    private fun CueField.run(seconds: Double, lon: Double = 0.0, lat: Double = 0.0) {
        repeat((seconds / dt).toInt()) {
            step(dt, lon, lat, accelGain = gain, damping = d.fieldDamping, deadZoneMs2 = d.deadZoneMs2)
        }
    }

    @Test
    fun brakingSlidesDotsUpWhileItLastsThenTheyStop() {
        val f = CueField()
        f.run(3.0, lon = -2.0)
        val afterBrake = f.offsetYdp
        assertTrue("dots move up while braking: $afterBrake", afterBrake < -60.0)
        assertTrue("still sliding at the end of braking: ${f.velYdp}", f.velYdp < -25.0)
        f.run(5.0)
        assertTrue("stopped after: ${f.velYdp}", abs(f.velYdp) < 1.0)
        val rest = f.offsetYdp
        f.run(5.0)
        assertEquals("no drift on a steady road", rest, f.offsetYdp, 0.5)
    }

    @Test
    fun speedingUpSlidesDotsDown() {
        val f = CueField()
        f.run(2.0, lon = 1.5)
        assertTrue(f.offsetYdp > 20.0)
    }

    @Test
    fun leftTurnSweepsRightAndKeepsSweepingWhileTurning() {
        val f = CueField()
        // A left turn pulls to the left: lateral acceleration negative.
        f.run(1.0, lat = -1.5)
        val x1 = f.offsetXdp
        f.run(3.0, lat = -1.5)
        val x2 = f.offsetXdp
        assertTrue("moves right: $x1", x1 > 15.0)
        assertTrue("keeps sweeping during the turn: $x1 -> $x2", x2 - x1 > 100.0)
        f.run(5.0)
        assertTrue("stops after the turn: ${f.velXdp}", abs(f.velXdp) < 1.0)
    }

    @Test
    fun rightTurnSweepsLeft() {
        val f = CueField()
        f.run(2.0, lat = 1.5)
        assertTrue(f.offsetXdp < -60.0)
    }

    @Test
    fun bothAxesRespondAlike() {
        val v = CueField().apply { run(2.0, lon = -1.2) }
        val h = CueField().apply { run(2.0, lat = 1.2) }
        assertEquals(abs(v.offsetYdp), abs(h.offsetXdp), 1e-9)
    }

    @Test
    fun noiseBelowDeadZoneDoesNotMoveTheField() {
        val f = CueField()
        val rnd = java.util.Random(7)
        repeat((20.0 / dt).toInt()) {
            f.step(dt, rnd.nextGaussian() * 0.1, rnd.nextGaussian() * 0.1, gain, d.fieldDamping, d.deadZoneMs2)
        }
        assertEquals(0.0, f.offsetXdp, 1.0)
        assertEquals(0.0, f.offsetYdp, 1.0)
        assertEquals(CueField.REST_INTENSITY, f.intensity, 0.01)
    }

    @Test
    fun dotsBrightenOnManoeuvreAndDimSlowlyAfter() {
        val f = CueField()
        f.run(1.0, lon = -1.5)
        assertTrue(f.intensity > 0.95)
        f.run(1.0)
        assertTrue("dims slowly: ${f.intensity}", f.intensity > 0.75)
        f.run(15.0)
        assertEquals(CueField.REST_INTENSITY, f.intensity, 0.05)
    }

    /** Quality test #1: immediate response from rest without bounce-back on brake release. */
    @Test
    fun brakingStartsFastAndNeverReversesOnRelease() {
        val f = CueField()
        f.run(0.05, lon = -2.0)
        assertTrue("fast onset velocity: ${f.velYdp}", f.velYdp < -25.0)
        f.run(0.10, lon = -2.0)
        assertTrue("visible shift by 150ms: ${f.offsetYdp}", f.offsetYdp < -5.0)
        assertTrue("brightens rapidly: ${f.intensity}", f.intensity > 0.75)

        // Sudden release must decay monotonically without reversing sign
        f.run(0.05, lon = 0.0)
        assertTrue("no reversal after release: ${f.velYdp}", f.velYdp <= 0.0)
    }

    /** Quality test #3: realistic 0.25–0.30 m/s² RMS hand noise through the processor filter chain does not drift or brighten. */
    @Test
    fun realisticHandNoiseDoesNotDriftOrFalseBrighten() {
        val f = CueField()
        val rnd = java.util.Random(42)
        val hpX = HighPass1(d.highPassHz).apply { step(0.0, dt) }
        val hpY = HighPass1(d.highPassHz).apply { step(0.0, dt) }
        val lpX = LowPass2(d.lowPassHz)
        val lpY = LowPass2(d.lowPassHz)
        var speedSum = 0.0
        var intensitySum = 0.0
        var sumSqX = 0.0
        val steps = (30.0 / dt).toInt()
        repeat(steps) {
            val ax = lpX.step(hpX.step(rnd.nextGaussian() * 1.3, dt), dt)
            val ay = lpY.step(hpY.step(rnd.nextGaussian() * 1.3, dt), dt)
            sumSqX += ax * ax
            f.step(dt, ax, ay, gain, d.fieldDamping, d.deadZoneMs2)
            speedSum += kotlin.math.hypot(f.velXdp, f.velYdp)
            intensitySum += f.intensity
        }
        val rmsX = kotlin.math.sqrt(sumSqX / steps)
        val meanSpeed = speedSum / steps
        val meanIntensity = intensitySum / steps
        assertTrue("rmsX=$rmsX", rmsX in 0.22..0.32)
        assertTrue("meanSpeed=$meanSpeed", meanSpeed < 2.0)
        assertTrue("driftX=${f.offsetXdp}, driftY=${f.offsetYdp}", abs(f.offsetXdp) < 10.0 && abs(f.offsetYdp) < 10.0)
        assertTrue("meanIntensity=$meanIntensity", meanIntensity < 0.62)
    }

    @Test
    fun adaptiveRestIntensityHoldsHigherAnchorAndRelaxes() {
        val f = CueField()
        repeat((12.0 / dt).toInt()) {
            f.step(dt, 0.0, 0.0, gain, d.fieldDamping, d.deadZoneMs2, restIntensity = 0.50)
        }
        assertEquals(0.50, f.intensity, 0.01)
        repeat((12.0 / dt).toInt()) {
            f.step(dt, 0.0, 0.0, gain, d.fieldDamping, d.deadZoneMs2, restIntensity = CueField.REST_INTENSITY)
        }
        assertEquals(CueField.REST_INTENSITY, f.intensity, 0.01)
    }
}
