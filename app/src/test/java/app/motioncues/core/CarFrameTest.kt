package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CarFrameTest {
    private val scratch = FloatArray(3)
    private val out = FloatArray(2)
    private val eps = 1e-3f

    private fun project(g: FloatArray, a: FloatArray, rotation: Int = 0): FloatArray {
        CarFrame.project(g[0], g[1], g[2], a[0], a[1], a[2], rotation, scratch, out)
        return out
    }

    @Test
    fun flatPhoneTopForward() {
        val g = floatArrayOf(0f, 0f, 9.81f)
        project(g, floatArrayOf(0f, 2f, 0f))
        assertEquals(2f, out[0], eps)
        assertEquals(0f, out[1], eps)
        project(g, floatArrayOf(1.5f, 0f, 0f))
        assertEquals(0f, out[0], eps)
        assertEquals(1.5f, out[1], eps)
    }

    @Test
    fun uprightPhoneFacingPassenger() {
        val g = floatArrayOf(0f, 9.81f, 0f)
        // Forward is away from the passenger, i.e. into the screen (-Z).
        project(g, floatArrayOf(0f, 0f, -2f))
        assertEquals(2f, out[0], eps)
        assertEquals(0f, out[1], eps)
        project(g, floatArrayOf(-1f, 0f, 0f))
        assertEquals(-1f, out[1], eps)
    }

    @Test
    fun tiltedReadingPostureIgnoresVerticalBumps() {
        val c = 0.866f
        val s = 0.5f
        val g = floatArrayOf(0f, 9.81f * c, 9.81f * s)
        // A bump straight up must not look like braking or turning.
        project(g, floatArrayOf(0f, 2f * c, 2f * s))
        assertEquals(0f, out[0], eps)
        assertEquals(0f, out[1], eps)
        // Horizontal forward in device coordinates is (0, s, -c).
        project(g, floatArrayOf(0f, 2f * s, -2f * c))
        assertEquals(2f, out[0], eps)
    }

    @Test
    fun landscapeRotation90() {
        // Device turned counter-clockwise: device +X points up, screen-right is device -Y.
        val g = floatArrayOf(9.81f, 0f, 0f)
        project(g, floatArrayOf(0f, 0f, -2f), rotation = 1)
        assertEquals(2f, out[0], eps)
        project(g, floatArrayOf(0f, -1f, 0f), rotation = 1)
        assertEquals(1f, out[1], eps)
    }

    @Test
    fun landscapeRotation270() {
        val g = floatArrayOf(-9.81f, 0f, 0f)
        project(g, floatArrayOf(0f, 1f, 0f), rotation = 3)
        assertEquals(1f, out[1], eps)
        project(g, floatArrayOf(0f, 0f, -2f), rotation = 3)
        assertEquals(2f, out[0], eps)
    }

    @Test
    fun noGravityYieldsZero() {
        val ok = CarFrame.project(0f, 0f, 0f, 1f, 1f, 1f, 0, scratch, out)
        assertFalse(ok)
        assertEquals(0f, out[0], 0f)
        assertEquals(0f, out[1], 0f)
    }

    @Test
    fun threeElementOutputExtractsVerticalHeaveAcrossPostures() {
        val out3 = FloatArray(3)
        val c = 0.866f
        val s = 0.5f
        val g = floatArrayOf(0f, 9.81f * c, 9.81f * s)
        // Pure vertical upward heave along gravity (+2.0 m/s²)
        CarFrame.project(g[0], g[1], g[2], 0f, 2f * c, 2f * s, 0, scratch, out3)
        assertEquals(0f, out3[0], eps)
        assertEquals(0f, out3[1], eps)
        assertEquals(2f, out3[2], eps)

        // Pure horizontal forward accel (+2.0 m/s²) has zero vertical heave
        CarFrame.project(g[0], g[1], g[2], 0f, 2f * s, -2f * c, 0, scratch, out3)
        assertEquals(2f, out3[0], eps)
        assertEquals(0f, out3[2], eps)
    }
}
