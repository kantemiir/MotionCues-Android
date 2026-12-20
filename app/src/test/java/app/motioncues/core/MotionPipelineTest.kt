package app.motioncues.core

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class MotionPipelineTest {
    private val p = MotionProcessor()
    private val field = CueField()
    private var now = 1_000_000_000L

    private fun tick(x: Float = 0f, y: Float = 0f, z: Float = 9.81f, pitch: Float = 0f) {
        now += 10_000_000L
        p.onGyro(pitch, 0f, 0f, now)
        p.onAccel(x, y, z, now)
        field.step(.01, p.lon.toDouble() * p.handGate, p.lat.toDouble() * p.handGate, 60.0, 1.2, .35)
    }

    @Test fun brakeDoesNotCreatePhantomAccelerationDuringTheFollowingStop() {
        repeat(100) { tick() }
        repeat(7) { tick(y = -2f) }
        assertTrue(field.velYdp < -5)
        repeat(393) { tick(y = -2f) }
        assertTrue(field.velYdp < -35)
        repeat(1100) {
            tick()
            assertTrue("reverse at $it: ${field.velYdp}", field.velYdp < 1)
            if (it >= 100) assertTrue(abs(field.velYdp) < 2)
        }
    }

    @Test fun gentleAccelerationSurvivesAndSettles() {
        repeat(100) { tick() }
        repeat(1200) { tick(y = .7f) }
        assertTrue(field.offsetYdp > 50)
        repeat(1100) { tick(); assertTrue(field.velYdp > -2.0) }
    }

    @Test fun repeatedOppositeTurns() {
        repeat(100) { tick() }
        repeat(4) {
            repeat(140) { tick(x = -1.6f) }
            assertTrue(field.velXdp > 20)
            repeat(140) { tick(x = 1.6f) }
            assertTrue(field.velXdp < -20)
            repeat(180) { tick() }
            assertTrue(abs(field.velXdp) < 2)
        }
    }

    @Test fun vibrationAndPhoneTiltDoNotBecomeATurn() {
        repeat(100) { tick() }
        repeat(100) {
            val angle = (it+1) * .012
            tick(sin(it * 2.0).toFloat(), (9.81 * sin(angle)).toFloat(), (9.81 * cos(angle)).toFloat(), 1.2f)
        }
        repeat(300) { tick(0f, (9.81*sin(1.2)).toFloat(), (9.81*cos(1.2)).toFloat()) }
        assertTrue(abs(field.offsetXdp) < 1 && abs(field.offsetYdp) < 1)
    }

    @Test fun staleAndInvalidSamplesCannotHoldThePreviousTurn() {
        repeat(100) { tick() }
        repeat(120) { tick(x = 2f) }
        assertTrue(p.fresh(now))
        p.onAccel(Float.NaN, 0f, 9.81f, now+1L)
        p.onAccel(0f, 0f, 9.81f, now-1L)
        assertEquals(now, p.lastSampleNanos)
        now += 400_000_000L
        assertFalse(p.fresh(now))
        tick()
        assertEquals(0f, p.lat, 0f)
        p.resetAfterPause()
        assertFalse(p.fresh(now))
    }

    @Test fun rotationClearsOldAxesAndDegeneratePoseIsSilent() {
        repeat(100) { tick() }
        repeat(100) { tick(x = 2f) }
        p.rotation = 1
        tick()
        assertEquals(0f, p.lat, 0f)
        repeat(100) { tick() }
        repeat(100) { tick(x = 2f) }
        assertTrue(p.lon > 1f)
        p.reset()
        repeat(100) { tick(y = 9.81f, z = 0f) }
        assertFalse(p.fresh(now))
    }

    @Test fun gyroDropoutCannotTurnTiltIntoBraking() {
        repeat(100) { tick() }
        repeat(80) {
            now += 10_000_000L
            p.onAccel(0f, 5f, 8.4f, now)
        }
        assertFalse(p.fresh(now))
        assertEquals(0f, p.lon, 0f)
    }

    @Test fun halfTurnReversesBothScreenAxesWithoutOldMomentum() {
        repeat(100) { tick() }
        repeat(50) { tick(x=1f, y=1f) }
        p.rotation = 2
        repeat(150) { tick() }
        repeat(100) { tick(x=1f, y=1f) }
        assertTrue(p.lon < -.7 && p.lat < -.7)
    }

    @Test fun speedFlowCannotOverrideBraking() {
        assertEquals(20.0, CueField.cruiseFlow(20.0, .05, 0.0, .35), 1e-6)
        assertEquals(0.0, CueField.cruiseFlow(40.0, -.36, 0.0, .35), 1e-6)
        assertEquals(0.0, CueField.cruiseFlow(40.0, 0.0, .45, .35), 1e-6)
    }

    @Test fun identicalHeldForceAtDifferentRefreshRatesAndAfterDroppedFrames() {
        fun distance(hz: Int): Double {
            val f = CueField()
            repeat(hz*2) { f.step(1.0/hz, 7.0, -8.0, 160.0, 1.2, .35) }
            assertTrue(hypot(f.velXdp, f.velYdp) <= CueField.MAX_SPEED_DP_S + 1e-6)
            repeat(hz) { f.step(1.0/hz, 0.0, 0.0, 160.0, 1.2, .35) }
            return hypot(f.offsetXdp, f.offsetYdp)
        }
        val reference = distance(60)
        for (hz in listOf(10, 30, 90, 120, 144)) assertEquals(reference, distance(hz), 1e-6)
    }
}
