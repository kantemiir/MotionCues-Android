package app.motioncues.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns raw sensor samples into a smooth car-frame force.
 *
 * Two sources of "acceleration without gravity", chosen by [Tuning.ownGravity]:
 * Android's TYPE_LINEAR_ACCELERATION + TYPE_GRAVITY ([onLinear]/[onGravity]), or the raw
 * accelerometer minus our own [GravityEstimator] ([onAccel] + [onGyro]).
 *
 * Exactly one thread feeds samples at a time: the live sensor thread, or the playback
 * thread while a recording is replayed. Results are published through @Volatile fields
 * that the drawing thread reads without locks or allocations.
 */
class MotionProcessor(initial: Tuning = Tuning.DEFAULT) {
    @Volatile var rotation: Int = 0

    /** Change from any thread; the feeding thread picks it up on the next sample. */
    @Volatile var tuning: Tuning = initial

    /** Longitudinal car acceleration after filtering, m/s² (+ = speeding up). */
    @Volatile var lon: Float = 0f
        private set
    /** Lateral car acceleration after filtering, m/s² (+ = turning right). */
    @Volatile var lat: Float = 0f
        private set
    /** Car-frame values before filtering, for charts, dose, and exports. */
    @Volatile var rawLon: Float = 0f
        private set
    @Volatile var rawLat: Float = 0f
        private set
    @Volatile var rawHeave: Float = 0f
        private set
    /** 1 = trust the signal, 0 = the phone is being turned in the hand. */
    @Volatile var handGate: Float = 1f
        private set
    /** Yaw rate about the vertical, rad/s, + = turning left. Low-passed like the accelerations. */
    @Volatile var yaw: Float = 0f
        private set
    /** Timestamp (elapsedRealtimeNanos clock) of the last processed sample. */
    @Volatile var lastSampleNanos: Long = 0L
        private set

    /** Event-driven wake from overlay idle: fires on the feeding thread once when motion exceeds [wakeThresholdMs2]. */
    @Volatile var onWakeSignal: (() -> Unit)? = null
    @Volatile var wakeArmed: Boolean = false
    @Volatile var wakeThresholdMs2: Double = initial.deadZoneMs2

    /** Dots' current offset in dp, written by the overlay so the charts can show it. */
    @Volatile var dotXdp: Float = 0f
    @Volatile var dotYdp: Float = 0f

    /** Last 30 s at 50 rows/s for the debug charts. */
    val trace = TraceBuffer(TraceBuffer.RATE_HZ * TraceBuffer.SECONDS, TraceBuffer.CHANNELS)
    private val traceRow = FloatArray(TraceBuffer.CHANNELS)
    private var nextTraceNanos = 0L

    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    @Volatile private var pubGx = 0f
    @Volatile private var pubGy = 0f
    @Volatile private var pubGz = 0f
    private var lastRotation = 0
    private var calibrating = 0.0
    private var baselineLon = 0.0
    private var baselineLat = 0.0
    private var handling = 0.0
    private var lastCarNanos = 0L
    private var lastGyroNanos = 0L

    private var applied: Tuning = initial
    private var lonHp = MotionBaseline(initial.highPassHz)
    private var latHp = MotionBaseline(initial.highPassHz)
    private var lonLp = LowPass2(initial.lowPassHz)
    private var latLp = LowPass2(initial.lowPassHz)
    private val gyroHorizLp = LowPass1(GYRO_SMOOTH_HZ)
    private val gyroVertLp = LowPass1(GYRO_SMOOTH_HZ)
    private val yawLp = LowPass2(YAW_LOW_PASS_HZ)
    val gravity = GravityEstimator(initial.gravityTauS)

    /** Motion sickness dose; accumulates for the life of the process (trips read differences). */
    val dose = DoseMeter()
    /** false while a recording is replayed: replayed motion is not a ride. */
    @Volatile var doseLive = true

    private val scratch = FloatArray(3)
    private val car = FloatArray(3)

    /** The gravity vector in use (own estimate or Android's), phone axes, m/s²; zeros before the first sample. Any thread. */
    fun gravityVector(out: FloatArray) {
        out[0] = pubGx
        out[1] = pubGy
        out[2] = pubGz
    }

    private fun publishGravity() {
        if (tuning.ownGravity && gravity.ready) {
            pubGx = gravity.gx.toFloat()
            pubGy = gravity.gy.toFloat()
            pubGz = gravity.gz.toFloat()
        } else {
            pubGx = gx
            pubGy = gy
            pubGz = gz
        }
    }

    fun onGravity(x: Float, y: Float, z: Float) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        gx = x; gy = y; gz = z
        if (!tuning.ownGravity || !gravity.ready) {
            pubGx = x; pubGy = y; pubGz = z
        }
    }

    fun onGyro(x: Float, y: Float, z: Float, tNanos: Long) {
        if (!validVector(x, y, z) || (lastGyroNanos != 0L && tNanos <= lastGyroNanos)) return
        if (lastGyroNanos != 0L && tNanos - lastGyroNanos > STALE_NS) resetAfterPause()
        val dt = dtSeconds(lastGyroNanos, tNanos)
        lastGyroNanos = tNanos
        val magSq = (x * x + y * y + z * z).toDouble()

        // Decompose rotation about vertical (yaw) vs horizontal axes (pitch/roll) when gravity is known:
        // pitch/roll in a car is almost always phone handling, while smooth yaw accompanied by horizontal
        // car acceleration is a real vehicle turn and must not be muted by handGate.
        val own = tuning.ownGravity && gravity.ready
        val ux = if (own) gravity.gx else gx.toDouble()
        val uy = if (own) gravity.gy else gy.toDouble()
        val uz = if (own) gravity.gz else gz.toDouble()
        val un = sqrt(ux * ux + uy * uy + uz * uz)
        val start = tuning.handGateRadS

        if (un > 1.0) {
            val yawInst = (x * ux + y * uy + z * uz) / un
            yaw = yawLp.step(yawInst, dt).toFloat()

            val horizInst = sqrt((magSq - yawInst * yawInst).coerceAtLeast(0.0))
            val horizSmooth = gyroHorizLp.step(horizInst, dt)
            val vertSmooth = gyroVertLp.step(abs(yawInst), dt)

            val gHoriz = (1.0 - (horizSmooth - start) / start).coerceIn(0.0, 1.0)
            val aHoriz = hypot(lon.toDouble(), lat.toDouble())
            val turnSupport = ((aHoriz - TURN_SUPPORT_MIN_MS2) / TURN_SUPPORT_SPAN_MS2).coerceIn(0.0, 1.0)
            val vertStart = start * (1.0 + TURN_YAW_BOOST * turnSupport)
            val gVert = (1.0 - (vertSmooth - vertStart) / start).coerceIn(0.0, 1.0)
            handGate = min(gHoriz, gVert).toFloat()
        } else {
            val horizSmooth = gyroHorizLp.step(sqrt(magSq), dt)
            handGate = (1.0 - (horizSmooth - start) / start).coerceIn(0.0, 1.0).toFloat()
        }

        handling = if (handGate < 0.1f) handling + dt else 0.0
        gravity.onGyro(x, y, z, tNanos)
        if (tuning.ownGravity && gravity.ready) publishGravity()
    }

    /** Android's linear acceleration; used when [Tuning.ownGravity] is off. */
    fun onLinear(x: Float, y: Float, z: Float, tNanos: Long) {
        val t = tuning
        if (t !== applied) reconfigure(t)
        if (t.ownGravity) return
        if (!validVector(x, y, z) || !acceptTime(tNanos)) return
        val r = rotation
        val valid = CarFrame.project(gx, gy, gz, x, y, z, r, scratch, car)
        if (!axesValid(valid, r)) return
        consume(car[0], car[1], car[2], tNanos)
    }

    /** Raw accelerometer; always feeds the own gravity estimate, drives the output when [Tuning.ownGravity] is on. */
    fun onAccel(x: Float, y: Float, z: Float, tNanos: Long) {
        val t = tuning
        if (t !== applied) reconfigure(t)
        if (!validVector(x, y, z) || (t.ownGravity && !acceptTime(tNanos))) return
        if (t.ownGravity && (lastGyroNanos == 0L || tNanos - lastGyroNanos > STALE_NS)) {
            // A stopped gyro leaves gravity fixed in the phone frame.
            if (gravity.ready) resetAfterPause()
            return
        }
        gravity.onAccel(x, y, z, tNanos)
        if (!t.ownGravity || !gravity.ready) return
        publishGravity()
        val ex = gravity.gx.toFloat()
        val ey = gravity.gy.toFloat()
        val ez = gravity.gz.toFloat()
        val r = rotation
        val valid = CarFrame.project(ex, ey, ez, x - ex, y - ey, z - ez, r, scratch, car)
        if (!axesValid(valid, r)) return
        consume(car[0], car[1], car[2], tNanos)
    }

    fun fresh(now: Long): Boolean {
        val sample = lastSampleNanos
        return sample != 0L && now - sample in 0L..STALE_NS
    }

    private fun validVector(x: Float, y: Float, z: Float) =
        x.isFinite() && y.isFinite() && z.isFinite() && x*x + y*y + z*z < 1_000_000f

    private fun acceptTime(now: Long): Boolean {
        if (lastCarNanos == 0L) return true
        if (now <= lastCarNanos) return false
        if (now - lastCarNanos > STALE_NS) resetAfterPause()
        return true
    }

    private fun axesValid(valid: Boolean, r: Int): Boolean {
        if (!valid || lastRotation != r) {
            lastRotation = r
            resetAxes()
            dose.resetFilters()
        }
        return valid
    }

    private fun resetAxes() {
        lonHp.reset(); latHp.reset(); lonLp.reset(); latLp.reset()
        lon = 0f; lat = 0f
        calibrating = 0.0
        lastCarNanos = 0L
        lastSampleNanos = 0L
    }

    private fun consume(carLon: Float, carLat: Float, carHeave: Float, tNanos: Long) {
        val dt = dtSeconds(lastCarNanos, tNanos)
        lastCarNanos = tNanos
        rawLon = carLon
        rawLat = carLat
        rawHeave = carHeave
        // A single first sample can include a bump. Average a short baseline on acquisition
        // and after a sustained wrist movement, never continuously re-zero on a vehicle turn.
        if (handling > 0.08) {
            lonLp.reset(); latLp.reset()
            lonLp.step(0.0, dt); latLp.step(0.0, dt)
            lon = 0f; lat = 0f
            if (handling > 0.75) resetAxes()
            return
        }
        if (applied.ownGravity && calibrating < 0.40) {
            calibrating += dt
            val weight = dt / calibrating
            baselineLon += (carLon - baselineLon) * weight
            baselineLat += (carLat - baselineLat) * weight
            lonHp.prime(baselineLon)
            latHp.prime(baselineLat)
            lonLp.step(0.0, dt)
            latLp.step(0.0, dt)
            lastSampleNanos = tNanos
            return
        }
        val correction = if (applied.ownGravity) min(gravity.correction, dt / GravityEstimator.DEFAULT_TAU_S) else 0.0
        // Attenuate handling before smoothing too, so a wrist impulse cannot escape
        // through the low-pass tail just as the hand gate opens again.
        lon = lonLp.step(handGate * lonHp.step(carLon.toDouble(), dt, correction), dt).toFloat()
        lat = latLp.step(handGate * latHp.step(carLat.toDouble(), dt, correction), dt).toFloat()
        lastSampleNanos = tNanos
        if (doseLive) dose.step(carLon.toDouble(), carLat.toDouble(), dt, handGate.toDouble(), heaveMs2 = carHeave.toDouble())

        if (wakeArmed) {
            val g = handGate.toDouble()
            val thresh = wakeThresholdMs2
            if (abs(lon * g) > thresh || abs(lat * g) > thresh) {
                wakeArmed = false
                onWakeSignal?.invoke()
            }
        }

        if (tNanos >= nextTraceNanos) {
            nextTraceNanos = if (nextTraceNanos == 0L || tNanos - nextTraceNanos > TRACE_STEP_NANOS * 10) {
                tNanos + TRACE_STEP_NANOS
            } else {
                nextTraceNanos + TRACE_STEP_NANOS
            }
            traceRow[TraceBuffer.CH_RAW_LON] = rawLon
            traceRow[TraceBuffer.CH_LON] = lon
            traceRow[TraceBuffer.CH_RAW_LAT] = rawLat
            traceRow[TraceBuffer.CH_LAT] = lat
            traceRow[TraceBuffer.CH_DOT_X] = dotXdp
            traceRow[TraceBuffer.CH_DOT_Y] = dotYdp
            traceRow[TraceBuffer.CH_GATE] = handGate
            traceRow[TraceBuffer.CH_YAW] = yaw
            trace.write(traceRow)
        }
    }

    private fun reconfigure(t: Tuning) {
        // New filters start from rest; a short settling blip is acceptable while tuning.
        lonHp = MotionBaseline(t.highPassHz)
        latHp = MotionBaseline(t.highPassHz)
        lonLp = LowPass2(t.lowPassHz)
        latLp = LowPass2(t.lowPassHz)
        gravity.tauSeconds = t.gravityTauS
        if (t.ownGravity != applied.ownGravity) {
            resetAxes()
            publishGravity()
        }
        applied = t
    }

    /** Clears filter and gravity state after a pause (e.g. screen off) while keeping the debug trace and accumulated dose. */
    fun resetAfterPause() {
        resetAxes()
        handling = 0.0
        gx = 0f; gy = 0f; gz = 0f
        gyroHorizLp.reset(); gyroVertLp.reset(); yawLp.reset()
        gravity.reset()
        dose.resetFilters()
        rawLon = 0f; rawLat = 0f; rawHeave = 0f; handGate = 1f; yaw = 0f
        pubGx = 0f; pubGy = 0f; pubGz = 0f
        lastGyroNanos = 0L
    }

    fun reset() {
        resetAfterPause()
        nextTraceNanos = 0L
        trace.clear()
    }

    private fun dtSeconds(prev: Long, now: Long): Double {
        if (prev == 0L) return 0.005
        return ((now - prev) / 1e9).coerceIn(0.0005, 0.05)
    }

    companion object {
        /** Starting values from the spec, kept for display and tests. */
        val LOW_PASS_HZ = Tuning.DEFAULT.lowPassHz
        val HIGH_PASS_HZ = Tuning.DEFAULT.highPassHz
        const val GYRO_SMOOTH_HZ = 4.0
        const val YAW_LOW_PASS_HZ = 2.0
        /** Filtered horizontal acceleration from which yaw looks like a vehicle turn rather than wrist twist. */
        const val TURN_SUPPORT_MIN_MS2 = 0.4
        const val TURN_SUPPORT_SPAN_MS2 = 0.6
        /** Up to +120% higher vertical yaw threshold during a corroborated turn (0.5 → 1.1 rad/s). */
        const val TURN_YAW_BOOST = 1.2
        private const val STALE_NS = 250_000_000L
        private const val TRACE_STEP_NANOS = 1_000_000_000L / TraceBuffer.RATE_HZ
    }
}
