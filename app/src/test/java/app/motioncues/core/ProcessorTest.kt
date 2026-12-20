package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ProcessorTest {
    private val step = 5_000_000L // 200 Hz
    private val g = 9.81f

    @Test
    fun processorSeesBrakingAsNegativeLongitudinal() {
        val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        p.onGravity(0f, 0f, g)
        var t = 1_000_000_000L
        repeat(200) { p.onLinear(0f, 0f, 0f, t); t += step } // 1 s of steady driving
        repeat(600) { p.onLinear(0f, -2f, 0f, t); t += step } // then 3 s of braking
        assertTrue("lon=${p.lon}", p.lon < -0.8f)
        assertTrue("lat=${p.lat}", abs(p.lat) < 0.05f)
    }

    @Test
    fun turningThePhoneInHandMutesTheSignal() {
        val p = MotionProcessor()
        var t = 1_000_000_000L
        repeat(400) { p.onGyro(0f, 3f, 0f, t); t += step }
        assertTrue("gate=${p.handGate}", p.handGate < 0.05f)
    }

    /** Phone flat, screen up: a left turn is a counter-clockwise rotation about +Z (up) → positive yaw. */
    @Test
    fun leftTurnGivesPositiveYawWithAnyGravitySource() {
        for (own in listOf(true, false)) {
            val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = own))
            p.onGravity(0f, 0f, g)
            var t = 1_000_000_000L
            repeat(400) { p.onAccel(0f, 0f, g, t); p.onGyro(0f, 0f, 0f, t); t += step }
            repeat(400) { p.onGyro(0f, 0f, 0.3f, t); p.onAccel(0f, 0f, g, t); t += step }
            assertTrue("own=$own yaw=${p.yaw}", p.yaw > 0.25f)
        }
    }

    /** Phone upright facing the passenger: "up" is +Y, so a left turn is a rotation about +Y. */
    @Test
    fun yawUsesTheVerticalNotThePhoneAxis() {
        val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        p.onGravity(0f, g, 0f)
        var t = 1_000_000_000L
        repeat(400) { p.onGyro(0f, 0.3f, 0f, t); t += step }
        assertTrue("yaw=${p.yaw}", p.yaw > 0.25f)
        val q = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        q.onGravity(0f, g, 0f)
        t = 1_000_000_000L
        repeat(400) { q.onGyro(0f, 0f, 0.3f, t); t += step } // rotating about the screen normal is not yaw
        assertTrue("no yaw from a horizontal axis: ${q.yaw}", abs(q.yaw) < 0.02f)
    }

    /**
     * Quality test #2a: steady city turn (lat = 2.5 m/s², vertical yaw = 0.6 rad/s, phone stationary
     * in hand) must NOT be muted by handGate.
     */
    @Test
    fun cityTurnWithVerticalYawDoesNotMuteLateralSignal() {
        for (own in listOf(true, false)) {
            val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = own))
            p.onGravity(0f, g, 0f) // upright facing passenger
            var t = 1_000_000_000L
            repeat(200) {
                p.onGyro(0f, 0f, 0f, t)
                if (own) p.onAccel(0f, g, 0f, t) else p.onLinear(0f, 0f, 0f, t)
                t += step
            }
            var minGate = 1f
            repeat(400) { // 2 s steady right turn: lat=+2.5 m/s², yaw=-0.6 rad/s about +Y
                p.onGyro(0f, -0.6f, 0f, t)
                if (own) p.onAccel(2.5f, g, 0f, t) else p.onLinear(2.5f, 0f, 0f, t)
                minGate = minOf(minGate, p.handGate)
                t += step
            }
            assertTrue("own=$own minGate=$minGate lat=${p.lat}", minGate >= 0.95f)
            assertTrue("own=$own lat=${p.lat}", p.lat > 1.6f)
        }
    }

    /**
     * Quality test #2b: tilting/rolling the phone in hand (> 0.8 rad/s) or twisting horizontally
     * without vehicle acceleration still gets muted by handGate.
     */
    @Test
    fun pitchRollOrUnsupportedWristTwistMutesHandGate() {
        // 1) Pitch/roll in hand at 0.9 rad/s even during a turn
        val pTilt = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        pTilt.onGravity(0f, g, 0f)
        var t = 1_000_000_000L
        repeat(300) {
            pTilt.onGyro(0.9f, 0f, 0f, t) // pitch about screen X while upright
            pTilt.onLinear(2.0f, 0f, 0f, t)
            t += step
        }
        assertTrue("pitch gate=${pTilt.handGate}", pTilt.handGate < 0.25f)

        // 2) Horizontal wrist twist around vertical (0.95 rad/s) without car acceleration
        val pTwist = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        pTwist.onGravity(0f, g, 0f)
        t = 1_000_000_000L
        repeat(300) {
            pTwist.onGyro(0f, 0.95f, 0f, t)
            pTwist.onLinear(0f, 0f, 0f, t)
            t += step
        }
        assertTrue("twist gate=${pTwist.handGate}", pTwist.handGate < 0.2f)
    }

    /** Quality test #1 (wake): braking/turning from idle fires wake immediately, while 0.28 m/s² hand noise stays silent. */
    @Test
    fun wakeSignalFiresSwiftlyOnBrakingAndIgnoresCalmNoise() {
        val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = false))
        p.onGravity(0f, 0f, g)
        var t = 1_000_000_000L
        val dtStep = 10_000_000L // 100 Hz like MotionEngine
        var wakes = 0
        p.onWakeSignal = { wakes++ }
        p.wakeThresholdMs2 = Tuning.DEFAULT.deadZoneMs2
        p.wakeArmed = true

        // 10 s of 0.28 m/s² RMS hand shake at 1.5 Hz (attenuated further by LP2 + below 0.35 deadzone)
        repeat(1000) { i ->
            val shake = (0.28 * kotlin.math.sqrt(2.0) * kotlin.math.sin(2 * kotlin.math.PI * 1.5 * (i * 0.01))).toFloat()
            p.onLinear(shake, shake * 0.5f, 0f, t)
            t += dtStep
        }
        assertEquals("noise must not wake", 0, wakes)
        assertTrue(p.wakeArmed)

        // Sudden -2.0 m/s² braking onset: wakes within 60 ms
        var wakeDelayMs = -1
        for (i in 1..20) {
            p.onLinear(0f, -2.0f, 0f, t)
            if (wakes > 0 && wakeDelayMs < 0) wakeDelayMs = i * 10
            t += dtStep
        }
        assertEquals(1, wakes)
        assertFalse(p.wakeArmed)
        assertTrue("wakeDelayMs=$wakeDelayMs", wakeDelayMs in 10..60)
    }

    @Test
    fun ownGravityFeedsVerticalHeaveIntoDose() {
        val p = MotionProcessor(Tuning.DEFAULT.copy(ownGravity = true))
        var t = 1_000_000_000L
        val dtStep = 10_000_000L
        repeat(100) { p.onGyro(0f, 0f, 0f, t); p.onAccel(0f, 0f, g, t); t += dtStep }
        val start = p.dose.snapshot()
        // 20 s of pure vertical 0.25 Hz suspension heave (no horizontal acceleration)
        for (i in 0 until 2000) {
            val hv = (0.8 * kotlin.math.sin(2 * kotlin.math.PI * 0.25 * i * 0.01)).toFloat()
            p.onGyro(0f, 0f, 0f, t)
            p.onAccel(0f, 0f, g + hv, t)
            t += dtStep
        }
        val msdv = DoseMeter.msdv(start, p.dose.snapshot())
        assertTrue("vertical heave dose msdv=$msdv", msdv > 1.5)
    }
}
