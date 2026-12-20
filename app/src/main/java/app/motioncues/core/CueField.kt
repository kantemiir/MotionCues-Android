package app.motioncues.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Motion of the edge dot field. The signs follow apparent inertia. The transfer function,
 * gain, damping and dead zone are project choices, not published Apple parameters.
 *
 * No yaw-rate flow since v0.5.3: in both rides of 2026-11-17/18 (phone in the hand, bus) the
 * phone turning in the hand gave most of the yaw, and the yaw flow made up most of the dots'
 * motion while the vehicle did nothing — Kantemir felt worse with it. Both axes now respond the
 * same way, to acceleration only.
 *
 * Screen axes: x to the right, y down. Directions, as if the dots were outside the vehicle:
 * braking → up, speeding up → down, left turn → right, right turn → left. They are in the
 * phone's frame, so for a passenger facing sideways they follow the push the body feels.
 */
class CueField {
    /**
     * Field offset, dp. Grows without bound (a double stays precise for years of driving); the
     * drawing code takes it modulo the lattice period in double precision before going to float.
     */
    var offsetXdp = 0.0
        private set
    var offsetYdp = 0.0
        private set
    /** Field velocity, dp/s. */
    var velXdp = 0.0
        private set
    var velYdp = 0.0
        private set
    /** 0..1: how prominent the dots are. Full during manoeuvres, dimmed to [REST_INTENSITY] when calm. */
    var intensity = REST_INTENSITY
        private set

    private var flowVelXdp = 0.0
    private var flowVelYdp = 0.0

    /**
     * Advances the field by [dt] seconds.
     * @param lonMs2 longitudinal acceleration, + = speeding up (along the phone's top)
     * @param latMs2 lateral acceleration, + = to the right (turning right)
     * @param accelGain field acceleration per 1 m/s² beyond the dead zone, dp/s²
     * @param restIntensity calm baseline opacity, adapts upward during rough 0.1–0.5 Hz motion
     * @param leadTauS phase-lead time constant (s) to eliminate startup lag without reversal
     */
    fun step(
        dt: Double,
        lonMs2: Double,
        latMs2: Double,
        accelGain: Double,
        damping: Double,
        deadZoneMs2: Double,
        restIntensity: Double = REST_INTENSITY,
        leadTauS: Double = LEAD_TAU_S,
    ) {
        if (dt <= 0.0) return
        val lon = driveSignal(lonMs2, deadZoneMs2)
        val lat = driveSignal(latMs2, deadZoneMs2)

        // Phase-lead compensator: V(s) = G * (1 + T_lead * s) / (s + zeta) * A(s).
        // Reduce phase lag while preserving steady-state velocity below saturation.
        val leadShare = (leadTauS * damping).coerceIn(0.0, MAX_LEAD_SHARE)
        // Limit the steady speed of the whole lattice, even on a bump with custom gain.
        val gain = minOf(accelGain, MAX_SPEED_DP_S * damping / max(1e-6, kotlin.math.hypot(lat, lon)))
        val intGain = gain * (1.0 - leadShare)
        val leadVelGain = if (damping > 1e-6) gain * leadShare / damping else 0.0

        // Exact solution for one sample held across dt, including dropped frames.
        val decay = exp(-damping * dt)
        val integral = if (damping > 1e-6) (1.0 - decay) / damping else dt
        val oldX = flowVelXdp
        val oldY = flowVelYdp
        val stopDecay = exp(-STOP_RATE * dt)
        val stopIntegral = (1.0 - stopDecay) / STOP_RATE
        flowVelXdp = if (lat == 0.0) oldX * stopDecay else oldX * decay - lat * intGain * integral
        flowVelYdp = if (lon == 0.0) oldY * stopDecay else oldY * decay + lon * intGain * integral

        velXdp = flowVelXdp - lat * leadVelGain
        velYdp = flowVelYdp + lon * leadVelGain
        val drive = if (damping > 1e-6) (dt - integral) / damping else dt * dt / 2
        offsetXdp += oldX * (if (lat == 0.0) stopIntegral else integral) - lat * (intGain * drive + leadVelGain * dt)
        offsetYdp += oldY * (if (lon == 0.0) stopIntegral else integral) + lon * (intGain * drive + leadVelGain * dt)

        // Prominence: ramp smoothly with activity so brief hand jitter barely lifts brightness while
        // genuine braking/turning rises within ~ATTACK_S (0.10 s).
        val rest = restIntensity.coerceIn(REST_INTENSITY, 1.0)
        val activity = max(abs(lon), abs(lat))
        val activityFrac = ((activity - ACTIVITY_MIN) / (ACTIVITY_FULL - ACTIVITY_MIN)).coerceIn(0.0, 1.0)
        val target = rest + (1.0 - rest) * activityFrac
        val tau = if (target > intensity) ATTACK_S else RELEASE_S
        intensity += (target - intensity) * (1.0 - exp(-dt / tau))
    }

    fun reset() {
        offsetXdp = 0.0; offsetYdp = 0.0
        stopMotion()
    }

    /** Losing the sensor stream must not teleport the lattice or carry old momentum. */
    fun stopMotion() {
        velXdp = 0.0; velYdp = 0.0
        flowVelXdp = 0.0; flowVelYdp = 0.0
        intensity = REST_INTENSITY
    }

    companion object {
        const val MAX_SPEED_DP_S = 150.0
        private const val STOP_RATE = 5.0
        const val REST_INTENSITY = 0.35
        const val ATTACK_S = 0.10
        const val RELEASE_S = 3.0
        /** Phase-lead constant (s): 0.36 s → 43% instantaneous velocity share at damping 1.2 /s. */
        const val LEAD_TAU_S = 0.36
        const val MAX_LEAD_SHARE = 0.75
        /** Activity ramp beyond dead zone (m/s²): starts brightening above 0.10, full at 0.45. */
        const val ACTIVITY_MIN = 0.10
        const val ACTIVITY_FULL = 0.45

        fun cruiseFlow(flow: Double, lon: Double, lat: Double, zone: Double): Double {
            val fraction = max(abs(lon), abs(lat)) / max(0.01, zone)
            return flow * ((1 - fraction) * 2).coerceIn(0.0, 1.0)
        }

        /** Soft knee around the noise floor to avoid flicker on small excursions. */
        fun driveSignal(v: Double, zone: Double): Double {
            val above = deadZone(v, zone)
            val u = if (zone > 0) (abs(above) / (1.5 * zone)).coerceAtMost(1.0) else 1.0
            return above * u * (2.0 - u)
        }

        fun deadZone(v: Double, zone: Double): Double =
            if (abs(v) <= zone) 0.0 else v - zone * Math.signum(v)
    }
}
