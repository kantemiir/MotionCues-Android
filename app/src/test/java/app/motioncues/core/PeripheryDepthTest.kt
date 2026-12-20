package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.0: side and end bands of different depth (the field reaches deeper on the axis it moves along). */
class PeripheryDepthTest {
    private val out = FloatArray(PeripheryLattice.MAX_FLOATS)

    private fun deepestX(n: Int, width: Float): Float {
        var d = 0f
        for (i in 0 until n) {
            val x = out[i * 3]
            val y = out[i * 3 + 1]
            // Only dots in the middle rows belong to the side bands alone.
            if (y in 600f..1400f) d = maxOf(d, minOf(x, width - x))
        }
        return d
    }

    @Test
    fun deeperSideBandsReachFurtherIn() {
        val w = 1000f
        val h = 2000f
        val nBase = PeripheryLattice.compute(w, h, 80f, 80f, 20f, 0f, 0f, out)
        val baseDepth = deepestX(nBase, w)
        val nDeep = PeripheryLattice.compute(w, h, 160f, 80f, 20f, 0f, 0f, out)
        val deep = deepestX(nDeep, w)
        assertTrue("side dots reach ${deep}px vs $baseDepth", deep > baseDepth + 50f)
        assertTrue(deep < 160f)
        assertTrue(nDeep > nBase)
    }

    @Test
    fun equalBandsMatchTheSingleBandCall() {
        val a = PeripheryLattice.compute(800f, 1600f, 64f, 22f, 5f, 7f, out)
        val copy = out.copyOf(a * 3)
        val b = PeripheryLattice.compute(800f, 1600f, 64f, 64f, 22f, 5f, 7f, out)
        assertEquals(a, b)
        for (i in 0 until a * 3) assertEquals(copy[i], out[i], 0f)
    }

    @Test
    fun bandsNeverExceedHalfTheScreen() {
        val n = PeripheryLattice.compute(400f, 800f, 1000f, 1000f, 20f, 0f, 0f, out)
        assertTrue(n in 1..PeripheryLattice.MAX_DOTS)
    }
}
