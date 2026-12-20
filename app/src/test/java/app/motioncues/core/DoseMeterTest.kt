package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class DoseMeterTest {
    private val rate = 100.0
    private val dt = 1.0 / rate

    /** Feeds [seconds] of a sine on the longitudinal axis; returns the RMS over the second half. */
    private fun bandRms(freqHz: Double, amplitude: Double = 1.0, seconds: Double = 120.0): Double {
        val m = DoseMeter()
        val n = (seconds * rate).toInt()
        var half = m.snapshot()
        for (i in 0 until n) {
            if (i == n / 2) half = m.snapshot()
            m.step(amplitude * sin(2 * PI * freqHz * i * dt), 0.0, dt)
        }
        return DoseMeter.rms(half, m.snapshot())
    }

    @Test
    fun bandCentreCounts() {
        // Inside the band a sine keeps most of its RMS (amplitude / √2 ≈ 0.707).
        assertTrue(bandRms(0.22) > 0.55)
    }

    @Test
    fun outsideTheBandIsWeak() {
        // Road vibration (5 Hz) and slow drift (0.01 Hz) hardly add to the dose.
        assertTrue(bandRms(5.0) < 0.05)
        assertTrue(bandRms(0.01) < 0.05)
    }

    @Test
    fun steadyOffsetAddsNothing() {
        // A constant tilt of the phone must not count as sickness.
        val m = DoseMeter()
        for (i in 0 until (300 * rate).toInt()) m.step(0.8, -0.5, dt)
        val start = m.snapshot()
        for (i in 0 until (60 * rate).toInt()) m.step(0.8, -0.5, dt)
        assertTrue(DoseMeter.msdv(start, m.snapshot()) < 0.01)
    }

    @Test
    fun doseGrowsWithSquareRootOfTime() {
        // MSDV = (∫a² dt)^½: four times as long → twice the dose.
        val m = DoseMeter()
        val zero = m.snapshot()
        for (i in 0 until (60 * rate).toInt()) m.step(sin(2 * PI * 0.2 * i * dt), 0.0, dt)
        val oneMin = m.snapshot()
        for (i in (60 * rate).toInt() until (240 * rate).toInt()) m.step(sin(2 * PI * 0.2 * i * dt), 0.0, dt)
        val ratio = DoseMeter.msdv(zero, m.snapshot()) / DoseMeter.msdv(zero, oneMin)
        assertEquals(2.0, ratio, 0.1)
    }

    @Test
    fun bothAxesAddUp() {
        val a = DoseMeter()
        val b = DoseMeter()
        val n = (120 * rate).toInt()
        for (i in 0 until n) {
            val s = sin(2 * PI * 0.25 * i * dt)
            a.step(s, 0.0, dt)
            b.step(s, s, dt)
        }
        val z = DoseMeter.Snapshot(0.0, 0.0)
        assertEquals(sqrt(2.0), DoseMeter.msdv(z, b.snapshot()) / DoseMeter.msdv(z, a.snapshot()), 0.01)
    }

    @Test
    fun zeroWeightIgnoresSamples() {
        val m = DoseMeter()
        for (i in 0 until (60 * rate).toInt()) m.step(sin(2 * PI * 0.2 * i * dt), 0.0, dt, weight = 0.0)
        assertEquals(0.0, m.snapshot().sumSq, 1e-12)
        assertEquals(0.0, m.snapshot().seconds, 1e-12)
    }

    @Test
    fun verticalHeaveInBandContributesWhileRoadVibrationIsRejected() {
        val heaveInBand = DoseMeter()
        val heaveHighFreq = DoseMeter()
        val z = DoseMeter.Snapshot(0.0, 0.0)
        for (i in 0 until (120 * rate).toInt()) {
            val t = i * dt
            heaveInBand.step(0.0, 0.0, dt, heaveMs2 = sin(2 * PI * 0.25 * t))
            heaveHighFreq.step(0.0, 0.0, dt, heaveMs2 = sin(2 * PI * 5.0 * t))
        }
        assertTrue(DoseMeter.rms(z, heaveInBand.snapshot()) > 0.55)
        assertTrue(DoseMeter.rms(z, heaveHighFreq.snapshot()) < 0.05)
    }

    @Test
    fun slidingAdaptationRisesOnRoughRideAndRelaxesOnCalmRoad() {
        val m = DoseMeter()
        // Calm road: low 0.2 Hz oscillation
        for (i in 0 until (40 * rate).toInt()) {
            m.step(0.12 * sin(2 * PI * 0.2 * i * dt), 0.0, dt)
        }
        assertTrue("calm adapt=${m.adaptationLevel()}", m.adaptationLevel() < 0.05)

        // Rough wavy road (combined horizontal + heave in 0.25 Hz)
        for (i in 0 until (45 * rate).toInt()) {
            val s = sin(2 * PI * 0.25 * i * dt)
            m.step(0.75 * s, 0.4 * s, dt, heaveMs2 = 0.45 * s)
        }
        assertTrue("rough adapt=${m.adaptationLevel()} rms=${m.recentRms}", m.adaptationLevel() > 0.7)

        // Returns to calm highway -> adaptation releases back toward 0
        for (i in 0 until (90 * rate).toInt()) {
            m.step(0.0, 0.0, dt)
        }
        assertTrue("relaxed adapt=${m.adaptationLevel()}", m.adaptationLevel() < 0.1)
    }
}
