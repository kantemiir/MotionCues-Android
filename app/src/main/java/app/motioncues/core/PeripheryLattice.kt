package app.motioncues.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * An endless staggered lattice of dots (like a textured surface outside the car) that is translated
 * by an offset and shown only in bands along the screen edges, fading out toward the centre so the
 * middle of the screen stays clear. Allocation-free.
 *
 * The side bands (left, right) and the top and bottom bands can have different depths: since 1.0 the
 * field reaches deeper on the axis it moves along (Kantemir: «если влево идут — уходил чуть глубже»).
 *
 * The lattice has rows [spacingPx] apart, odd rows shifted right by half a spacing, columns
 * [spacingPx] apart. It repeats after an x offset of one spacing and a y offset of two spacings.
 */
object PeripheryLattice {
    const val MAX_DOTS = 1400
    /** x, y, alpha per dot. */
    const val MAX_FLOATS = MAX_DOTS * 3

    /** Share of the band (from the screen edge) in which dots are fully opaque. */
    private const val CORE = 0.4f
    private const val MIN_ALPHA = 0.01f

    /** Band width: [fraction] of the shorter screen side. */
    fun bandPx(width: Float, height: Float, fraction: Float): Float = min(width, height) * fraction

    /** Centre the initial row within the margin instead of clipping half the dots. */
    fun initialPhase(length: Float, spacing: Float): Float {
        val remainder = length % spacing
        return (if (remainder < spacing / 2) remainder + spacing else remainder) / 2
    }

    /** Same depth on all four sides. */
    fun compute(
        width: Float,
        height: Float,
        bandPx: Float,
        spacingPx: Float,
        offsetX: Float,
        offsetY: Float,
        out: FloatArray,
    ): Int = compute(width, height, bandPx, bandPx, spacingPx, offsetX, offsetY, out)

    /**
     * Writes dot centres and alpha into [out] as x, y, a, x, y, a, … and returns the number of dots (≤ [MAX_DOTS]).
     * [sideBand] = depth of the left and right bands, [endBand] = of the top and bottom ones, px.
     * The whole lattice is translated by (offsetX, offsetY) in px and repeats endlessly.
     */
    fun compute(
        width: Float,
        height: Float,
        sideBand: Float,
        endBand: Float,
        spacingPx: Float,
        offsetX: Float,
        offsetY: Float,
        out: FloatArray,
    ): Int {
        if (width <= 0f || height <= 0f || spacingPx <= 0f || sideBand <= 0f || endBand <= 0f) return 0
        val sb = min(sideBand, width / 2f)
        val eb = min(endBand, height / 2f)
        val s = spacingPx
        val half = s * 0.5f
        val ox = reduce(offsetX, s)
        val oy = reduce(offsetY, 2f * s)
        val kMin = -floor(oy / s).toInt()
        val kMax = floor((height - oy) / s).toInt()
        var n = 0
        for (k in kMin..kMax) {
            val y = oy + k * s
            if (y < 0f || y > height) continue
            val odd = Math.floorMod(k, 2) == 1
            // First column position at or after x = 0 for this row.
            val base = if (odd) ox + half else ox
            val x0 = base - floor(base / s) * s
            if (y < eb || y > height - eb) {
                // Row lies in the top or bottom band: the whole width is visible.
                var x = x0
                while (x <= width) {
                    n = emit(width, height, sb, eb, x, y, out, n)
                    if (n >= MAX_DOTS) return MAX_DOTS
                    x += s
                }
            } else {
                // Only the left and right bands can be visible.
                val leftEnd = max(0, ceil((sb - x0) / s).toInt())
                var j = 0
                while (j < leftEnd) {
                    val x = x0 + j * s
                    if (x > width) break
                    n = emit(width, height, sb, eb, x, y, out, n)
                    if (n >= MAX_DOTS) return MAX_DOTS
                    j++
                }
                j = max(leftEnd, floor((width - sb - x0) / s).toInt() + 1)
                while (true) {
                    val x = x0 + j * s
                    if (x > width) break
                    n = emit(width, height, sb, eb, x, y, out, n)
                    if (n >= MAX_DOTS) return MAX_DOTS
                    j++
                }
            }
        }
        return n
    }

    /** Positive remainder of [value] modulo [period], computed in double to survive huge offsets. */
    private fun reduce(value: Float, period: Float): Float {
        val p = period.toDouble()
        var r = value.toDouble() % p
        if (r < 0.0) r += p
        val f = r.toFloat()
        return if (f >= period) 0f else f
    }

    /** Appends the dot if it is visible; returns the new dot count. */
    private fun emit(
        width: Float,
        height: Float,
        sideBand: Float,
        endBand: Float,
        x: Float,
        y: Float,
        out: FloatArray,
        n: Int,
    ): Int {
        if (x < 0f || x > width) return n
        // Depth into the nearest band as a share of that band's depth.
        val t = min(min(x, width - x) / sideBand, min(y, height - y) / endBand)
        if (t >= 1f) return n
        val alpha = if (t <= CORE) {
            1f
        } else {
            val u = (t - CORE) / (1f - CORE)
            1f - u * u * (3f - 2f * u)
        }
        if (alpha <= MIN_ALPHA) return n
        val i = n * 3
        out[i] = x
        out[i + 1] = y
        out[i + 2] = alpha
        return n + 1
    }
}
