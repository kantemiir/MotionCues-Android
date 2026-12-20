package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class PeripheryLatticeTest {
    private val w = 1220f
    private val h = 2712f
    private val band = PeripheryLattice.bandPx(w, h, 0.08f)
    private val spacing = 66f

    private class Picture(val n: Int, val data: FloatArray) {
        fun x(i: Int) = data[i * 3]
        fun y(i: Int) = data[i * 3 + 1]
        fun a(i: Int) = data[i * 3 + 2]
    }

    private fun picture(ox: Float, oy: Float): Picture {
        val out = FloatArray(PeripheryLattice.MAX_FLOATS)
        val n = PeripheryLattice.compute(w, h, band, spacing, ox, oy, out)
        return Picture(n, out)
    }

    /** Same count, and every dot of [a] has an unused partner in [b] within [tol] (multiset equality). */
    private fun assertSamePicture(a: Picture, b: Picture, tol: Float) {
        assertEquals(a.n, b.n)
        val used = BooleanArray(b.n)
        for (i in 0 until a.n) {
            var found = false
            for (j in 0 until b.n) {
                if (used[j]) continue
                if (abs(a.x(i) - b.x(j)) <= tol && abs(a.y(i) - b.y(j)) <= tol && abs(a.a(i) - b.a(j)) <= tol) {
                    used[j] = true
                    found = true
                    break
                }
            }
            assertTrue("no partner for dot ${a.x(i)}, ${a.y(i)}, ${a.a(i)}", found)
        }
    }

    @Test
    fun dotsAreOnScreenAndInsideBand() {
        val p = picture(13f, 29f)
        assertTrue(p.n > 0)
        assertTrue(p.n <= PeripheryLattice.MAX_DOTS)
        for (i in 0 until p.n) {
            val x = p.x(i)
            val y = p.y(i)
            assertTrue(x in 0f..w)
            assertTrue(y in 0f..h)
            val d = min(min(x, w - x), min(y, h - y))
            assertTrue("d=$d", d < band)
            assertTrue(p.a(i) > 0.01f && p.a(i) <= 1f)
        }
    }

    @Test
    fun centreIsClear() {
        val p = picture(13f, 29f)
        for (i in 0 until p.n) {
            val inX = p.x(i) >= band && p.x(i) <= w - band
            val inY = p.y(i) >= band && p.y(i) <= h - band
            assertTrue("dot in centre: ${p.x(i)}, ${p.y(i)}", !(inX && inY))
        }
    }

    @Test
    fun latticeIsPeriodic() {
        val base = picture(13f, 29f)
        assertSamePicture(base, picture(13f + 66f, 29f), 0.01f)
        assertSamePicture(base, picture(13f, 29f + 132f), 0.01f)
        assertSamePicture(base, picture(13f + 66f * 10000, 29f - 132f * 5000), 0.05f)
    }

    @Test
    fun smallShiftMovesDots() {
        val a = picture(0f, 0f)
        val bx = picture(5f, 0f)
        assertShifted(a, bx, 5f, 0f)
        val by = picture(0f, 7f)
        assertShifted(a, by, 0f, 7f)
    }

    private fun assertShifted(a: Picture, b: Picture, dx: Float, dy: Float) {
        var total = 0
        var matched = 0
        for (i in 0 until a.n) {
            val x = a.x(i)
            val y = a.y(i)
            if (!(x < 0.3f * band && y > 0.3f * band && y < h - 0.3f * band)) continue
            total++
            for (j in 0 until b.n) {
                if (abs(b.x(j) - (x + dx)) <= 0.05f && abs(b.y(j) - (y + dy)) <= 0.05f) {
                    matched++
                    break
                }
            }
        }
        assertTrue("no dots to compare", total > 0)
        assertTrue("matched $matched of $total", matched >= total * 0.8f)
    }

    @Test
    fun softInnerEdgeExists() {
        val p = picture(13f, 29f)
        var soft = false
        for (i in 0 until p.n) {
            val a = p.a(i)
            if (a < 1f && a > 0.01f) soft = true
            val d = min(min(p.x(i), w - p.x(i)), min(p.y(i), h - p.y(i)))
            if (d <= 0.4f * band) assertEquals(1f, a, 0f)
        }
        assertTrue(soft)
    }

    @Test
    fun degenerateInputReturnsZero() {
        val out = FloatArray(PeripheryLattice.MAX_FLOATS)
        assertEquals(0, PeripheryLattice.compute(w, h, band, 0f, 0f, 0f, out))
        assertEquals(0, PeripheryLattice.compute(0f, h, band, spacing, 0f, 0f, out))
    }
}
