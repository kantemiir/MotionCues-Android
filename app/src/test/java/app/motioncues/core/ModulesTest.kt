package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LiftDetectorTest {
    @Test
    fun elevation() {
        assertEquals(0.0, LiftDetector.elevationDeg(0.0, 0.0, 9.81)!!, 0.01) // flat, screen up
        assertEquals(90.0, LiftDetector.elevationDeg(0.0, 9.81, 0.0)!!, 0.01) // upright
        assertEquals(45.0, LiftDetector.elevationDeg(0.0, 6.937, 6.937)!!, 0.1)
        assertNull(LiftDetector.elevationDeg(0.0, 0.0, 0.0))
    }

    @Test
    fun remindsAfterThirtySecondsLowThenWaits() {
        val d = LiftDetector(placebo = false)
        var fired = -1
        for (s in 1..400) {
            if (d.step(1.0, screenOn = true, elevationDeg = 20.0)) {
                if (fired < 0) fired = s
            }
        }
        assertEquals(30, fired)
        // Low all the time: 30 s, then every cooldown (120 s) — at 30, 150, 270, 390.
        assertEquals(4, d.reminders)
        assertEquals(400.0, d.lowSeconds, 1e-9)
    }

    @Test
    fun raisedOrScreenOffDoesNotRemind() {
        val d = LiftDetector(placebo = false)
        repeat(100) { assertFalse(d.step(1.0, screenOn = true, elevationDeg = 70.0)) }
        repeat(100) { assertFalse(d.step(1.0, screenOn = false, elevationDeg = 10.0)) }
        // Low with gaps shorter than 30 s never adds up.
        repeat(10) {
            repeat(20) { assertFalse(d.step(1.0, true, 10.0)) }
            assertFalse(d.step(1.0, true, 80.0))
        }
        assertEquals(0, d.reminders)
        assertEquals(100.0 + 21 * 10, d.screenSeconds, 1e-9)
    }

    @Test
    fun placeboIgnoresTheTilt() {
        val d = LiftDetector(placebo = true, random = Random(5))
        repeat(1000) { d.step(1.0, screenOn = true, elevationDeg = 80.0) }
        // 1000 s with reminders every 90–300 s.
        assertTrue(d.reminders in 3..11)
    }
}

class PauseSchedulerTest {
    @Test
    fun byDoseButNotTooOften() {
        val p = PauseScheduler()
        var dose = 0.0
        val at = ArrayList<Int>()
        for (s in 1..900) {
            dose += 0.05 // a rough ride: ∫a² grows 0.05 per second → 4 every 80 s
            if (p.step(1.0, screenOn = true, doseSumSq = dose)) at += s
        }
        // Dose reached early, but the minimum gap is 4 min.
        assertEquals(listOf(240, 480, 720), at)
    }

    @Test
    fun calmRideGetsTheTimer() {
        val p = PauseScheduler()
        val at = ArrayList<Int>()
        for (s in 1..1300) if (p.step(1.0, screenOn = true, doseSumSq = 0.0)) at += s
        assertEquals(listOf(600, 1200), at)
    }

    @Test
    fun screenOffNoPause() {
        val p = PauseScheduler()
        for (s in 1..1300) assertFalse(p.step(1.0, screenOn = false, doseSumSq = s.toDouble()))
    }
}

class BreathPacerTest {
    @Test
    fun sixPerMinute() {
        val f = BreathPacer.ON_PER_MIN
        assertEquals(10.0, BreathPacer.period(f), 1e-9)
        assertEquals(0.0, BreathPacer.level(0.0, f), 1e-9)
        assertEquals(1.0, BreathPacer.level(4.0, f), 1e-9) // inhale 40 % of 10 s
        assertEquals(0.0, BreathPacer.level(10.0, f), 1e-9)
        assertTrue(BreathPacer.inhaling(2.0, f))
        assertFalse(BreathPacer.inhaling(6.0, f))
        // Rises during the inhale, falls during the exhale.
        assertTrue(BreathPacer.level(3.0, f) > BreathPacer.level(1.0, f))
        assertTrue(BreathPacer.level(8.0, f) < BreathPacer.level(5.0, f))
        assertEquals(5.0, BreathPacer.period(BreathPacer.PLACEBO_PER_MIN), 1e-9)
    }
}

class LetterTaskTest {
    @Test
    fun scoresHitsMissesAndFalseTaps() {
        val t = LetterTask(Random(3))
        var repeats = 0
        var tappedRepeats = 0
        var prev: Char? = null
        repeat(200) { i ->
            val c = t.next()
            assertTrue(c in LetterTask.LETTERS)
            if (c == prev) {
                repeats++
                if (i % 2 == 0) { assertTrue(t.tap()); tappedRepeats++ }
            } else if (i % 7 == 0) {
                assertFalse(t.tap())
            }
            prev = c
        }
        t.finish()
        assertEquals(tappedRepeats, t.hits)
        assertEquals(repeats - tappedRepeats, t.misses)
        assertTrue(t.falseTaps > 0)
        // About a quarter of the letters repeat.
        assertTrue(repeats in 30..70)
    }

    @Test
    fun oneTapPerLetter() {
        val t = LetterTask(Random(1))
        t.next()
        t.tap()
        assertFalse(t.tap())
        assertEquals(1, t.hits + t.falseTaps)
    }
}
