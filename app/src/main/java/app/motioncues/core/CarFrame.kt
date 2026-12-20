package app.motioncues.core

import kotlin.math.sqrt

/**
 * Converts phone-frame linear acceleration into the car frame.
 *
 * Assumptions from the spec: the passenger faces forward and holds the phone in front
 * of them. The lateral axis is the screen's "right" direction projected onto the
 * horizontal plane. The longitudinal axis is perpendicular to it in that plane,
 * pointing away from the passenger.
 *
 * Android sensor axes (device frame): X right, Y up along the screen, Z out of the
 * screen. TYPE_GRAVITY reads about (0, 0, +9.81) when the phone lies flat, so the
 * gravity vector points "up".
 */
object CarFrame {

    /**
     * Screen-right axis in device coordinates for each Display rotation
     * (Surface.ROTATION_0..ROTATION_270). Same mapping as Android's AccelerometerPlay
     * sample: ROTATION_90 → screen x = -device y, ROTATION_270 → screen x = +device y.
     */
    fun screenRight(rotation: Int, out: FloatArray) {
        when (rotation and 3) {
            0 -> { out[0] = 1f; out[1] = 0f; out[2] = 0f }
            1 -> { out[0] = 0f; out[1] = -1f; out[2] = 0f }
            2 -> { out[0] = -1f; out[1] = 0f; out[2] = 0f }
            else -> { out[0] = 0f; out[1] = 1f; out[2] = 0f }
        }
    }

    /**
     * Projects linear acceleration [ax, ay, az] onto the car axes.
     * Writes out[0] = longitudinal (m/s², + = speeding up),
     *        out[1] = lateral (m/s², + = acceleration to the right, i.e. turning right),
     *        and if out.size >= 3, out[2] = vertical heave (m/s², + = upward along gravity).
     * Returns false and writes zeros when the horizontal axes are degenerate
     * (no gravity yet, or screen-right points straight up/down).
     */
    fun project(
        gx: Float, gy: Float, gz: Float,
        ax: Float, ay: Float, az: Float,
        rotation: Int,
        scratch: FloatArray,
        out: FloatArray,
    ): Boolean {
        val gn = sqrt(gx * gx + gy * gy + gz * gz)
        if (gn < 1e-3f) {
            out[0] = 0f; out[1] = 0f
            if (out.size >= 3) out[2] = 0f
            return false
        }
        val ux = gx / gn
        val uy = gy / gn
        val uz = gz / gn
        if (out.size >= 3) out[2] = ax * ux + ay * uy + az * uz

        screenRight(rotation, scratch)
        val rDotU = scratch[0] * ux + scratch[1] * uy + scratch[2] * uz
        var rx = scratch[0] - rDotU * ux
        var ry = scratch[1] - rDotU * uy
        var rz = scratch[2] - rDotU * uz
        val rn = sqrt(rx * rx + ry * ry + rz * rz)
        if (rn < 0.2f) {
            out[0] = 0f; out[1] = 0f
            return false
        }
        rx /= rn; ry /= rn; rz /= rn

        // forward = up × right
        val fx = uy * rz - uz * ry
        val fy = uz * rx - ux * rz
        val fz = ux * ry - uy * rx

        out[0] = ax * fx + ay * fy + az * fz
        out[1] = ax * rx + ay * ry + az * rz
        return true
    }
}
