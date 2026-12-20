package app.motioncues.core

/**
 * Filter and motion parameters, adjustable on the debug screen (for development only).
 *
 * v3 defaults (Apple-style field, see CLAUDE.md «Как устроены точки»):
 * - low-pass 2 Hz, high-pass 0.02 Hz: the upper end of the spec's 1–2 Hz for less lag, and
 *   sustained braking kept for ~8 s (close to the 0.08–2 Hz band of the open-source MotionClue);
 * - field damping 1.2 /s: the dot field slides while a manoeuvre lasts and settles within ~1 s
 *   after it (same constant as DavidVentura/motion-sickness-app);
 * - dead zone 0.35 m/s² (v4): with the phone in the hand the filtered noise is 0.25–0.3 m/s² RMS
 *   (bus ride 2026-11-17); at 0.2 the field kept wandering while the vehicle stood still;
 * - hand gate from 0.5 rad/s (v4, was 0.8): mutes the signal sooner while the phone is handled;
 * - own gravity on: Android's gravity swallowed a 12 s acceleration in that trip.
 */
data class Tuning(
    /** Low-pass cut-off against hand shake, Hz (spec: 1–2). */
    val lowPassHz: Double = 2.0,
    /** High-pass cut-off against drift and road slope, Hz (spec: about 0.03). */
    val highPassHz: Double = 0.02,
    /** How fast the dot field stops after a manoeuvre, 1/s. */
    val fieldDamping: Double = 1.2,
    /** Acceleration below this is treated as noise, m/s². */
    val deadZoneMs2: Double = 0.35,
    /** Phone rotation rate where we start trusting the signal less, rad/s. Fully muted at twice this. */
    val handGateRadS: Double = 0.5,
    /**
     * true = own gravity estimate (gyroscope + slow accelerometer correction, see GravityEstimator);
     * false = Android's linear-acceleration sensor, which loses sustained braking after ~1–2 s.
     */
    val ownGravity: Boolean = true,
    /** How slowly the own gravity estimate follows the accelerometer, s. */
    val gravityTauS: Double = GravityEstimator.DEFAULT_TAU_S,
) {
    companion object {
        val DEFAULT = Tuning()

        val LOW_PASS_RANGE = 0.5..3.0
        val HIGH_PASS_RANGE = 0.01..0.10
        val DAMPING_RANGE = 0.4..3.0
        val DEAD_ZONE_RANGE = 0.0..0.6
        val HAND_GATE_RANGE = 0.3..1.6
        val GRAVITY_TAU_RANGE = 3.0..60.0
    }
}
