package app.motioncues.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import android.view.View
import app.motioncues.R
import app.motioncues.core.BreathPacer
import app.motioncues.core.CueField
import app.motioncues.core.PeripheryLattice
import app.motioncues.settings.CueParams
import app.motioncues.settings.OverlayStyle
import app.motioncues.settings.SettingsRepository
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Full-screen transparent view that draws the cues. Choreographer frame loop at the display rate;
 * nothing is allocated per frame, and nothing is redrawn while the field rests.
 *
 * Look: an endless lattice of small two-tone dots, visible only in bands along the screen edges and
 * fading toward the centre. Motion: [CueField] — the vehicle's acceleration slides the field, a steady
 * road leaves it still and dimmed. Since 1.0 (Kantemir: «как на iPhone»): moving dots leave a faint
 * short trail, and the field reaches deeper from the edges on the axis it moves along.
 *
 * Two more looks with the same motion ([OverlayStyle]) — dashed lane marking sliding along the edges,
 * and a horizon drawn only in the left and right bands. The helper layer ([ModuleOverlay]): a short
 * message at the top, a pause countdown, the breathing edge glow. The lab layer ([LabOverlay]): the
 * true horizon at the side edges, dimming on a rocking ride, the speed flow.
 */
@SuppressLint("ViewConstructor")
class DotsOverlayView(
    context: Context,
    private val onFirstVisible: () -> Unit,
    private val onOpacityChanged: (Float) -> Unit,
) : View(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val dots = FloatArray(PeripheryLattice.MAX_FLOATS)
    private var dotCount = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.BLACK }
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeCap = Paint.Cap.ROUND }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val lineShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.BLACK; strokeCap = Paint.Cap.ROUND }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF7FD3FF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val dimPaint = Paint().apply { style = Paint.Style.FILL; color = Color.BLACK }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xE60A0B0C.toInt() }
    private val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC14D.toInt(); textAlign = Paint.Align.CENTER }
    private var basePillTextSize = 0f
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowShaders = arrayOfNulls<Shader>(4)
    private val pillRect = RectF()
    private var glowW = 0
    private var glowH = 0
    private var drawnStyle: OverlayStyle? = null
    private var style = OverlayStyle.DOTS
    private var horizonY = 0.0
    private var horizonTilt = 0.0
    private var moduleDrawn = false
    private var breathLevel = 0f
    private var pauseLeftS = 0
    private var drawnMessage: String? = null
    private var drawnPauseLeft = 0
    private var drawnBreathing = false
    private var motionRotation = -1

    private val field = CueField()
    private var cue: CueParams? = null
    /** Extra depth of the side and end bands, 0..cue.depth, smoothed. */
    private var depthSide = 0.0
    private var depthEnd = 0.0
    /** Lab speed flow: an extra downward offset, dp. */
    private var flowOffsetDp = 0.0
    private var flowVelocity = 0.0
    /** Field velocity in px/s as drawn (for the trails), and current adaptive trail scale. */
    private var drawVelX = 0f
    private var drawVelY = 0f
    private var drawTrailScale = 1f

    // Lab: true horizon slope (dy/dx on screen, NaN = phone too flat to tell) and dimming as drawn.
    private val grav = FloatArray(3)
    private var horizonSlope = Float.NaN
    private var drawnSlope = Float.NaN
    private var drawnDim = 0f

    private var lastFrameNanos = 0L
    private var lastDrawNanos = 0L
    private var statsWindowNanos = 0L
    private var drawsInWindow = 0
    private var running = false
    private var screenOn = true
    private var firstVisibleSent = false

    // What is on screen now; a frame is redrawn only when this changes noticeably.
    private var drawnOffX = Float.NaN
    private var drawnOffY = Float.NaN
    private var drawnIntensity = -1f
    private var drawnSide = -1f
    private var drawnEnd = -1f
    private var drawnW = 0
    private var drawnH = 0
    private var intensity = 0f

    // Rest mode: once the field is still, the 120 Hz frame loop stops. MotionProcessor wakes it
    // immediately from the sensor thread on manoeuvre onset; a slow 2 Hz fallback catches non-motion
    // state changes (settings, lab, helpers) without wasting battery in calm stretches.
    private val mainHandler = Handler(Looper.getMainLooper())
    private var calmSeconds = 0.0
    private var idle = false
    private var wakingFromIdle = false
    private var idleSinceNanos = 0L
    private val wakeFromSensor = Runnable { wake() }
    private val sensorWakeCallback: () -> Unit = { mainHandler.post(wakeFromSensor) }
    private val idleCheck = object : Runnable {
        override fun run() {
            if (!running || !idle || !screenOn) return
            if (somethingToShow()) wake() else postDelayed(this, IDLE_CHECK_MS)
        }
    }

    // A 180° display flip can leave the view size and Configuration unchanged.
    private val displayChanges = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) {
            val d = display ?: return
            if (id != d.displayId) return
            if (MotionEngine.displayRotation != d.rotation) {
                updateRotation()
                wake()
            }
            DebugStats.displayHz = d.refreshRate
        }
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayChanges, mainHandler)
        updateRotation()
        MotionEngine.processor.onWakeSignal = sensorWakeCallback
        running = true
        lastFrameNanos = 0L
        wakingFromIdle = false
        if (screenOn) Choreographer.getInstance().postFrameCallback(this)
    }

    /** Stops both the vsync loop and sensor/fallback wake checks while the screen is off. Main thread. */
    fun setScreenOn(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        MotionEngine.processor.wakeArmed = false
        mainHandler.removeCallbacks(wakeFromSensor)
        wakingFromIdle = false
        if (!on) {
            Choreographer.getInstance().removeFrameCallback(this)
            removeCallbacks(idleCheck)
            if (!idle) {
                idle = true
                idleSinceNanos = SystemClock.elapsedRealtimeNanos()
            }
            DebugStats.overlayIdle = true
            DebugStats.drawHz = 0f
            statsWindowNanos = 0L
            return
        }
        if (!running) return
        field.reset()
        flowVelocity = 0.0
        depthSide = 0.0
        depthEnd = 0.0
        if (idle) {
            DebugStats.idleNanos += SystemClock.elapsedRealtimeNanos() - idleSinceNanos
            idle = false
        }
        DebugStats.overlayIdle = false
        removeCallbacks(idleCheck)
        calmSeconds = 0.0
        lastFrameNanos = 0L
        drawnIntensity = -1f
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        context.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayChanges)
        MotionEngine.processor.wakeArmed = false
        MotionEngine.processor.onWakeSignal = null
        mainHandler.removeCallbacks(wakeFromSensor)
        Choreographer.getInstance().removeFrameCallback(this)
        removeCallbacks(idleCheck)
        super.onDetachedFromWindow()
    }

    /** True when the sensors show a manoeuvre or the settings changed — worth waking the frame loop. */
    private fun somethingToShow(): Boolean {
        val p = MotionEngine.processor
        val t = SettingsRepository.tuning.value
        val g = if (Player.isPlaying || p.fresh(SystemClock.elapsedRealtimeNanos())) p.handGate else 0f
        val settings = SettingsRepository.dots.value
        // Yaw alone (the phone turned in the hand) wakes nothing: the field ignores it too.
        return abs(p.lon * g) > t.deadZoneMs2 || abs(p.lat * g) > t.deadZoneMs2 ||
            ModuleOverlay.active(SystemClock.elapsedRealtimeNanos()) ||
            settings.style !== drawnStyle ||
            settings.cue != cue ||
            width != drawnW || height != drawnH ||
            settings.style != OverlayStyle.HORIZON && LabOverlay.flowDpS > 0.3f && p.fresh(SystemClock.elapsedRealtimeNanos()) ||
            abs(LabOverlay.dim - drawnDim) > 0.003f ||
            LabOverlay.trueHorizon && horizonChanged()
    }

    private fun horizonChanged(): Boolean {
        updateTrueHorizon()
        val a = horizonSlope
        val b = drawnSlope
        return a.isNaN() != b.isNaN() || !a.isNaN() && abs(a - b) > HORIZON_SLOPE_STEP
    }

    private fun goIdle() {
        idle = true
        idleSinceNanos = SystemClock.elapsedRealtimeNanos()
        DebugStats.overlayIdle = true
        DebugStats.drawHz = 0f
        statsWindowNanos = 0L
        OverlayController.setHighRefresh(false)
        val p = MotionEngine.processor
        p.wakeThresholdMs2 = SettingsRepository.tuning.value.deadZoneMs2
        p.wakeArmed = true
        if (somethingToShow()) wake() else postDelayed(idleCheck, IDLE_CHECK_MS)
    }

    /** Something new to draw from the helpers or the lab. Main thread. */
    fun poke() = wake()

    private fun wake() {
        if (!idle || !running || !screenOn) return
        MotionEngine.processor.wakeArmed = false
        mainHandler.removeCallbacks(wakeFromSensor)
        idle = false
        wakingFromIdle = true
        DebugStats.idleNanos += SystemClock.elapsedRealtimeNanos() - idleSinceNanos
        DebugStats.overlayIdle = false
        removeCallbacks(idleCheck)
        calmSeconds = 0.0
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && !firstVisibleSent) {
            firstVisibleSent = true
            post { onFirstVisible() }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        updateRotation()
        wake()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateRotation()
        wake()
    }

    private fun updateRotation() {
        val d = display ?: return
        MotionEngine.onDisplayRotation(d.rotation)
        DebugStats.displayHz = d.refreshRate
    }

    /**
     * Lab «истинный горизонт»: the slope of the real horizon on the screen, from gravity. The horizon is
     * perpendicular to gravity's projection on the screen; NaN when the phone lies nearly flat.
     */
    private fun updateTrueHorizon() {
        MotionEngine.processor.gravityVector(grav)
        // Phone axes → screen axes (x right, y up) for the current display rotation.
        val px = grav[0]
        val py = grav[1]
        val sx: Float
        val sy: Float
        when (display?.rotation ?: Surface.ROTATION_0) {
            Surface.ROTATION_90 -> { sx = py; sy = -px }
            Surface.ROTATION_180 -> { sx = -px; sy = -py }
            Surface.ROTATION_270 -> { sx = -py; sy = px }
            else -> { sx = px; sy = py }
        }
        // The sensor reports the reaction to gravity (points up). On screen y grows downward.
        val downX = -sx
        val downY = sy
        horizonSlope = if (sqrt(downX * downX + downY * downY) < HORIZON_MIN_G || abs(downY) < 0.5f) {
            Float.NaN
        } else {
            (-downX / downY).coerceIn(-HORIZON_MAX_SLOPE, HORIZON_MAX_SLOPE)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running || !screenOn) return
        val settings = SettingsRepository.dots.value
        val c = settings.cue
        if (c != cue) {
            cue = c
            ring.strokeWidth = 1.2f * density
            line.strokeWidth = 2.4f * density
            lineShadow.strokeWidth = 4.4f * density
            horizonPaint.strokeWidth = 2f * density
            trail.strokeWidth = c.dotSizeDp * density * TRAIL_WIDTH_SHARE
            basePillTextSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
            pillText.textSize = basePillTextSize
            onOpacityChanged(c.windowAlpha)
            drawnIntensity = -1f // force a redraw
        }
        val tuning = SettingsRepository.tuning.value

        val dt = if (lastFrameNanos == 0L) {
            if (wakingFromIdle) {
                wakingFromIdle = false
                val hz = DebugStats.displayHz.takeIf { it > 1f } ?: 60f
                (1.0 / hz).coerceIn(0.004, 0.033)
            } else {
                0.0
            }
        } else {
            ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.1)
        }
        if (lastFrameNanos != 0L) {
            val hz = DebugStats.displayHz
            val expected = if (hz > 1f) 1.0 / hz else 1.0 / 60
            DebugStats.frames++
            if (dt > expected * 1.5) DebugStats.missedFrames++
            if (dt > 0) {
                val inst = (1.0 / dt).toFloat()
                DebugStats.fps = if (DebugStats.fps == 0f) inst else DebugStats.fps * 0.95f + inst * 0.05f
            }
        }
        lastFrameNanos = frameTimeNanos
        updateRateStats(frameTimeNanos)

        val p = MotionEngine.processor
        val valid = Player.isPlaying || p.fresh(SystemClock.elapsedRealtimeNanos())
        if (!valid || motionRotation != p.rotation) {
            field.stopMotion()
            horizonY = 0.0
            horizonTilt = 0.0
            motionRotation = p.rotation
        }
        val gate = if (valid) p.handGate.toDouble() else 0.0
        val sampleNanos = p.lastSampleNanos
        // During playback timestamps come from the recording, so their age means nothing.
        if (sampleNanos != 0L && !Player.isPlaying) {
            val ageMs = ((SystemClock.elapsedRealtimeNanos() - sampleNanos) / 1e6).toFloat()
            DebugStats.sampleAgeMs = DebugStats.sampleAgeMs * 0.9f + ageMs * 0.1f
        }

        val adapt = p.dose.adaptationLevel()
        val gainBoost = 1.0 + ADAPT_GAIN_BOOST * adapt
        val restIntensity = CueField.REST_INTENSITY + ADAPT_REST_BOOST * adapt
        val depthScale = 1.0 + ADAPT_DEPTH_BOOST * adapt
        val trailScale = 1f + ADAPT_TRAIL_BOOST * adapt.toFloat()

        val sign = if (settings.invert) -1.0 else 1.0
        field.step(
            dt,
            lonMs2 = p.lon * gate * sign,
            latMs2 = p.lat * gate * sign,
            accelGain = c.accelGain * gainBoost,
            damping = tuning.fieldDamping,
            deadZoneMs2 = tuning.deadZoneMs2,
            restIntensity = restIntensity,
        )
        // Downward GPS drift must never mask braking or suggest acceleration in a turn.
        val cruise = if (valid && settings.style != OverlayStyle.HORIZON && gate > 0.9)
            CueField.cruiseFlow(LabOverlay.flowDpS.toDouble(), p.lon * gate, p.lat * gate, tuning.deadZoneMs2)
        else 0.0
        // Yield immediately, resume gradually after the braking tail is gone.
        val targetFlow = if (field.velYdp < -MOVING_DP_S) 0.0 else cruise
        flowVelocity = if (targetFlow <= flowVelocity) targetFlow
            else flowVelocity + (targetFlow - flowVelocity) * (1 - exp(-dt / 0.6))
        val flow = flowVelocity
        flowOffsetDp += flow * dt
        val velX = field.velXdp
        val velY = field.velYdp + flow
        val offXdp = field.offsetXdp
        val offYdp = field.offsetYdp + flowOffsetDp
        intensity = max(field.intensity.toFloat(), if (flow > 0.3) FLOW_INTENSITY else 0f)
        p.dotXdp = velX.toFloat()
        p.dotYdp = velY.toFloat()
        DebugStats.dotsAlpha = intensity
        drawVelX = (velX * density).toFloat()
        drawVelY = (velY * density).toFloat()
        drawTrailScale = trailScale

        // Depth: the field reaches deeper on the axis it moves along — quickly in, slowly back.
        val targetSide = min(1.0, abs(field.velXdp) / DEPTH_REF_DP_S) * c.depth * depthScale
        val targetEnd = min(1.0, abs(field.velYdp) / DEPTH_REF_DP_S) * c.depth * depthScale
        fun follow(cur: Double, target: Double): Double {
            val tau = if (target > cur) DEPTH_ATTACK_S else DEPTH_RELEASE_S
            return cur + (target - cur) * (1.0 - exp(-dt / tau))
        }
        depthSide = follow(depthSide, targetSide)
        depthEnd = follow(depthEnd, targetEnd)

        // Offsets modulo the lattice periods, in double precision, then to px. The horizon does not
        // slide: its height follows the longitudinal push and its tilt the lateral one, smoothed.
        style = settings.style
        val spacingPx = SPACING_DP * density
        val offX: Float
        val offY: Float
        when (style) {
            OverlayStyle.DOTS -> {
                offX = ((offXdp * density) % spacingPx).toFloat()
                offY = ((offYdp * density) % (2.0 * spacingPx)).toFloat()
            }
            OverlayStyle.MARKING -> {
                val period = MARK_PERIOD_DP * density
                offX = ((offXdp * density) % period).toFloat()
                offY = ((offYdp * density) % period).toFloat()
            }
            OverlayStyle.HORIZON -> {
                val dz = tuning.deadZoneMs2
                fun pastDead(v: Double) = CueField.driveSignal(v, dz)
                val lonNow = pastDead(p.lon * gate * sign)
                val latNow = pastDead(p.lat * gate * sign)
                val k = 1.0 - exp(-dt / HORIZON_SMOOTH_S)
                val gain = c.accelGain * gainBoost * HORIZON_GAIN_SHARE
                horizonY += (lonNow * gain - horizonY) * k
                horizonTilt += (-latNow * gain * HORIZON_TILT_SHARE - horizonTilt) * k
                val limit = (height / 2f / density - 40f).coerceAtLeast(0f).toDouble()
                horizonY = horizonY.coerceIn(-limit, limit)
                horizonTilt = horizonTilt.coerceIn(-HORIZON_MAX_TILT_DP, HORIZON_MAX_TILT_DP)
                offX = (horizonTilt * density).toFloat()
                offY = (horizonY * density).toFloat()
            }
        }

        // Helper layer: redraw a few times a second while something is shown, once more to clear it.
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val moduleActive = ModuleOverlay.active(nowNanos)
        if (moduleActive) {
            val bs = ModuleOverlay.breathStartNanos
            breathLevel = if (bs != 0L) BreathPacer.level((nowNanos - bs) / 1e9, ModuleOverlay.breathPerMin).toFloat() else 0f
            pauseLeftS = kotlin.math.ceil((ModuleOverlay.pauseUntilNanos - nowNanos) / 1e9).toInt().coerceAtLeast(0)
        }
        val labHorizon = LabOverlay.trueHorizon
        if (labHorizon) updateTrueHorizon()
        val dim = LabOverlay.dim

        // Redraw pace follows the speed: slow motion looks the same at 30–60 fps and costs a
        // fraction of redrawing the full-screen layer at every vsync of a 120 Hz display. The
        // field itself still advances every vsync, so a redraw always shows the current position.
        val speed = hypot(velX, velY)
        val minIntervalNanos = when {
            speed > FAST_DP_S -> 0L
            speed > SLOW_DP_S -> NANOS_60_FPS
            else -> NANOS_30_FPS
        }
        val due = frameTimeNanos - lastDrawNanos >= minIntervalNanos - PACE_TOLERANCE_NANOS

        val w = width
        val h = height
        val resized = w != drawnW || h != drawnH
        val message = if (nowNanos < ModuleOverlay.messageUntilNanos) ModuleOverlay.message else null
        val breathing = ModuleOverlay.breathStartNanos != 0L
        val moduleDue = moduleActive && (!moduleDrawn || message != drawnMessage || pauseLeftS != drawnPauseLeft ||
            breathing != drawnBreathing || breathing && frameTimeNanos - lastDrawNanos >= NANOS_30_FPS - PACE_TOLERANCE_NANOS)
        val wantSlope = if (labHorizon) horizonSlope else Float.NaN
        val labChanged = abs(dim - drawnDim) > 0.003f ||
            wantSlope.isNaN() != drawnSlope.isNaN() ||
            !wantSlope.isNaN() && abs(wantSlope - drawnSlope) > HORIZON_SLOPE_STEP
        val band = PeripheryLattice.bandPx(w.toFloat(), h.toFloat(), BAND_FRACTION)
        // A percentage alone covers the start of every line on wide screens.
        val sideBand = min(band, 26f * density) * (1f + (depthSide * SIDE_EXPANSION).toFloat())
        val endBand = min(band, 32f * density) * (1f + depthEnd.toFloat())
        val changed = resized || style !== drawnStyle || moduleDue || (!moduleActive && moduleDrawn) || labChanged || due && (
            abs(offX - drawnOffX) > 0.05f || abs(offY - drawnOffY) > 0.05f || abs(intensity - drawnIntensity) > 0.003f ||
                abs(sideBand - drawnSide) > 0.5f || abs(endBand - drawnEnd) > 0.5f
            )
        if (changed) {
            if (style == OverlayStyle.DOTS) {
                dotCount = PeripheryLattice.compute(w.toFloat(), h.toFloat(), sideBand, endBand, spacingPx,
                    offX + PeripheryLattice.initialPhase(w.toFloat(), spacingPx / 2),
                    offY + PeripheryLattice.initialPhase(h.toFloat(), spacingPx), dots)
            }
            drawnMessage = message
            drawnPauseLeft = pauseLeftS
            drawnBreathing = breathing
            moduleDrawn = moduleActive
            drawnStyle = style
            drawnOffX = offX; drawnOffY = offY; drawnIntensity = intensity; drawnW = w; drawnH = h
            drawnSide = sideBand; drawnEnd = endBand
            drawnDim = dim
            drawnSlope = wantSlope
            lastDrawNanos = frameTimeNanos
            drawsInWindow++
            invalidate()
        }

        // Top refresh rate only for fast motion; slower motion is smooth at the system's choice.
        OverlayController.setHighRefresh(style != OverlayStyle.HORIZON && speed > FAST_DP_S)
        val moving = abs(velX) > MOVING_DP_S || abs(velY) > MOVING_DP_S
        val horizonMoving = style == OverlayStyle.HORIZON && (abs(horizonY) > 0.3 || abs(horizonTilt) > 0.3)
        val depthMoving = depthSide > 0.01 || depthEnd > 0.01
        val settled = !moving && !moduleActive && !horizonMoving && !depthMoving && !labChanged &&
            abs(field.intensity - restIntensity) < SETTLED_INTENSITY
        calmSeconds = if (settled) calmSeconds + dt else 0.0
        if (calmSeconds > IDLE_AFTER_S) {
            goIdle()
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    /**
     * Once a second: redraws per second for the debug screen, and the display's current refresh
     * rate — it changes while running (60 ↔ 120 Hz), and a stale value counted every 60 Hz frame
     * as missed (8.6 % «missed» on the bus ride, 2026-11-17).
     */
    private fun updateRateStats(frameTimeNanos: Long) {
        if (statsWindowNanos == 0L) {
            statsWindowNanos = frameTimeNanos
            drawsInWindow = 0
            return
        }
        val span = frameTimeNanos - statsWindowNanos
        if (span < 1_000_000_000L) return
        DebugStats.drawHz = (drawsInWindow * 1e9 / span).toFloat()
        display?.let { DebugStats.displayHz = it.refreshRate }
        statsWindowNanos = frameTimeNanos
        drawsInWindow = 0
    }

    override fun onDraw(canvas: Canvas) {
        val c = cue ?: return
        if (drawnDim > 0.003f) {
            dimPaint.alpha = (drawnDim * 255).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        }
        if (intensity > 0f) {
            when (drawnStyle) {
                OverlayStyle.MARKING -> drawMarking(canvas)
                OverlayStyle.HORIZON -> drawHorizon(canvas)
                else -> drawDots(canvas, c)
            }
        }
        if (!drawnSlope.isNaN()) drawTrueHorizon(canvas)
        if (moduleDrawn) drawModules(canvas)
    }

    private fun drawDots(canvas: Canvas, c: CueParams) {
        if (dotCount == 0) return
        val r = c.dotSizeDp * density / 2f
        // Trails: a short streak behind each dot along the field's motion — barely visible, longer
        // when faster. Two steps of fading instead of a gradient: no shader per dot.
        val trailEff = c.trail * drawTrailScale
        val trailS = TRAIL_S * trailEff
        var tx = -drawVelX * trailS
        var ty = -drawVelY * trailS
        val len = hypot(tx, ty)
        val maxLen = TRAIL_MAX_DP * density * max(trailEff, 0.01f)
        if (len > maxLen) {
            tx *= maxLen / len
            ty *= maxLen / len
        }
        val withTrail = trailEff > 0f && min(len, maxLen) > TRAIL_MIN_PX
        for (i in 0 until dotCount) {
            val a = dots[i * 3 + 2] * intensity
            if (a <= 0.01f) continue
            val cx = dots[i * 3]
            val cy = dots[i * 3 + 1]
            if (withTrail) {
                // Shorten inward trails so they cannot reach into the reading area.
                var scale = 1f
                if (cy >= drawnEnd && cy <= height - drawnEnd && tx != 0f) {
                    val inward = if (cx < width / 2f) tx else -tx
                    if (inward > 0f) scale = ((drawnSide - min(cx, width - cx)) / inward).coerceIn(0f, 1f)
                }
                val dx = tx * scale
                val dy = ty * scale
                trail.alpha = (255 * TRAIL_FAR_ALPHA * a).toInt()
                canvas.drawLine(cx + dx * 0.5f, cy + dy * 0.5f, cx + dx, cy + dy, trail)
                trail.alpha = (255 * TRAIL_NEAR_ALPHA * a).toInt()
                canvas.drawLine(cx, cy, cx + dx * 0.5f, cy + dy * 0.5f, trail)
            }
            fill.alpha = (242 * a).toInt()
            ring.alpha = (140 * a).toInt()
            canvas.drawCircle(cx, cy, r, fill)
            canvas.drawCircle(cx, cy, r, ring)
        }
    }

    private fun strokeAlpha(a: Float) {
        line.alpha = (242 * a).toInt().coerceIn(0, 255)
        lineShadow.alpha = (130 * a).toInt().coerceIn(0, 255)
    }

    private fun seg(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        canvas.drawLine(x0, y0, x1, y1, lineShadow)
        canvas.drawLine(x0, y0, x1, y1, line)
    }

    /** Dashes along the four edges, sliding with the field: left/right with its vertical motion, top/bottom with the horizontal. */
    private fun drawMarking(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val band = PeripheryLattice.bandPx(w, h, BAND_FRACTION)
        val period = MARK_PERIOD_DP * density
        val dash = period * MARK_DASH_SHARE
        strokeAlpha(intensity)
        val cx0 = band / 2f
        val cx1 = w - band / 2f
        var y = drawnOffY - period
        while (y < h) {
            if (y + dash > band && y < h - band) {
                seg(canvas, cx0, y, cx0, y + dash)
                seg(canvas, cx1, y, cx1, y + dash)
            }
            y += period
        }
        val cy0 = band / 2f
        val cy1 = h - band / 2f
        var x = drawnOffX - period
        while (x < w) {
            if (x + dash > band && x < w - band) {
                seg(canvas, x, cy0, x + dash, cy0)
                seg(canvas, x, cy1, x + dash, cy1)
            }
            x += period
        }
    }

    /** The horizon in the left and right bands only: a main line and two fainter ones above and below. */
    private fun drawHorizon(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val band = PeripheryLattice.bandPx(w, h, BAND_FRACTION)
        val base = h / 2f + drawnOffY
        val slope = -2f * drawnOffX / w // drawnOffX = how much the right end is higher, px
        for (k in -1..1) {
            val a = intensity * if (k == 0) 1f else 0.45f
            strokeAlpha(a)
            val yMid = base + k * HORIZON_LADDER_DP * density
            val yl0 = yMid + slope * (0f - w / 2f)
            val yl1 = yMid + slope * (band - w / 2f)
            val yr0 = yMid + slope * (w - band - w / 2f)
            val yr1 = yMid + slope * (w - w / 2f)
            seg(canvas, 0f, yl0, band, yl1)
            seg(canvas, w - band, yr0, w, yr1)
        }
    }

    /** Lab: where the real horizon is, as two short light-blue strokes at the side edges through the screen centre. */
    private fun drawTrueHorizon(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val len = PeripheryLattice.bandPx(w, h, BAND_FRACTION) * 1.4f
        val cy = h / 2f
        val s = drawnSlope
        horizonPaint.alpha = 200
        canvas.drawLine(0f, cy + s * (0f - w / 2f), len, cy + s * (len - w / 2f), horizonPaint)
        canvas.drawLine(w - len, cy + s * (w - len - w / 2f), w, cy + s * (w / 2f), horizonPaint)
    }

    /** Helper layer: breathing glow on all edges, then the message or the pause countdown at the top. */
    private fun drawModules(canvas: Canvas) {
        val w = width
        val h = height
        val band = PeripheryLattice.bandPx(w.toFloat(), h.toFloat(), BAND_FRACTION)
        if (ModuleOverlay.breathStartNanos != 0L) {
            if (w != glowW || h != glowH) {
                glowW = w; glowH = h
                val c0 = 0xFFFFB020.toInt()
                val c1 = 0x00FFB020
                glowShaders[0] = LinearGradient(0f, 0f, band * 1.5f, 0f, c0, c1, Shader.TileMode.CLAMP)
                glowShaders[1] = LinearGradient(w.toFloat(), 0f, w - band * 1.5f, 0f, c0, c1, Shader.TileMode.CLAMP)
                glowShaders[2] = LinearGradient(0f, 0f, 0f, band * 1.5f, c0, c1, Shader.TileMode.CLAMP)
                glowShaders[3] = LinearGradient(0f, h.toFloat(), 0f, h - band * 1.5f, c0, c1, Shader.TileMode.CLAMP)
            }
            glow.alpha = (40 + 170 * breathLevel).toInt()
            val e = band * 1.5f
            glow.shader = glowShaders[0]; canvas.drawRect(0f, 0f, e, h.toFloat(), glow)
            glow.shader = glowShaders[1]; canvas.drawRect(w - e, 0f, w.toFloat(), h.toFloat(), glow)
            glow.shader = glowShaders[2]; canvas.drawRect(0f, 0f, w.toFloat(), e, glow)
            glow.shader = glowShaders[3]; canvas.drawRect(0f, h - e, w.toFloat(), h.toFloat(), glow)
            glow.shader = null
        }
        val now = SystemClock.elapsedRealtimeNanos()
        val text = when {
            now < ModuleOverlay.pauseUntilNanos -> context.getString(R.string.msg_pause, pauseLeftS)
            now < ModuleOverlay.messageUntilNanos -> ModuleOverlay.message
            else -> null
        } ?: return
        if (basePillTextSize > 0f) pillText.textSize = basePillTextSize
        var tw = pillText.measureText(text)
        var ph = pillText.textSize * 1.9f
        val maxPillW = (w - 24f * density).coerceAtLeast(1f)
        if (tw + ph > maxPillW && tw > 0f) {
            val scale = (maxPillW / (tw + ph)).coerceAtLeast(0.65f)
            pillText.textSize = pillText.textSize * scale
            tw = pillText.measureText(text)
            ph = pillText.textSize * 1.9f
        }
        // Below the status bar and the camera cutout: the overlay window covers them (seen on the 12T Pro).
        val inset = rootWindowInsets
            ?.getInsets(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout())
            ?.top ?: 0
        val top = inset + band * 0.35f
        val halfW = min((tw + ph) / 2f, maxPillW / 2f)
        pillRect.set(w / 2f - halfW, top, w / 2f + halfW, top + ph)
        canvas.drawRoundRect(pillRect, ph / 2f, ph / 2f, pill)
        canvas.drawText(text, w / 2f, pillRect.centerY() - (pillText.descent() + pillText.ascent()) / 2f, pillText)
    }

    /** Highest refresh rate the display supports, used as the overlay's preferred rate. */
    fun maxRefreshRate(): Float {
        val d = display ?: return 0f
        var best = d.refreshRate
        for (m in d.supportedModes) best = max(best, m.refreshRate)
        return min(best, 240f)
    }

    companion object {
        /** Band width at rest as a share of the shorter screen side (spec: at most 8 % of the width). */
        const val BAND_FRACTION = 0.08f
        /**
         * Depth: at a field speed of [DEPTH_REF_DP_S] on an axis, the bands of that axis are deeper by
         * the selected depth at the ends, less at the sides to preserve text margins.
         */
        const val DEPTH_REF_DP_S = 25.0
        const val SIDE_EXPANSION = 0.40
        const val DEPTH_ATTACK_S = 0.15
        const val DEPTH_RELEASE_S = 1.5
        /** Adaptive closed-loop boosts during rough 0.1–0.5 Hz driving (0 at calm, full at rough). */
        const val ADAPT_GAIN_BOOST = 0.25
        const val ADAPT_REST_BOOST = 0.15
        const val ADAPT_DEPTH_BOOST = 0.35
        const val ADAPT_TRAIL_BOOST = 0.25f
        /** Trail: how far back the streak reaches, s of motion (× the strength's trail), its cap and look. */
        const val TRAIL_S = 0.18f
        const val TRAIL_MAX_DP = 28f
        const val TRAIL_MIN_PX = 1.5f
        const val TRAIL_WIDTH_SHARE = 0.75f
        const val TRAIL_NEAR_ALPHA = 0.28f
        const val TRAIL_FAR_ALPHA = 0.12f
        /** Lab speed flow: the dots are at least this bright while they drift. */
        const val FLOW_INTENSITY = 0.5f
        /** Lab true horizon: redraw when the slope changes by this much (≈ 0.6°); not shown when flatter. */
        const val HORIZON_SLOPE_STEP = 0.01f
        const val HORIZON_MIN_G = 3f
        const val HORIZON_MAX_SLOPE = 3f
        /** Lane marking: one dash and one gap, dp; the dash takes this share. */
        const val MARK_PERIOD_DP = 30f
        const val MARK_DASH_SHARE = 0.5f
        /** Horizon: shift per 1 m/s² as a share of the dots' field gain (Норма 60 → 30 dp). App's choice. */
        const val HORIZON_GAIN_SHARE = 0.5
        /** Tilt (right end up, dp) relative to the shift for the same push. */
        const val HORIZON_TILT_SHARE = 0.8
        const val HORIZON_MAX_TILT_DP = 120.0
        const val HORIZON_SMOOTH_S = 0.16
        /** Distance between the horizon line and its two fainter companions. */
        const val HORIZON_LADDER_DP = 26f
        /** Lattice spacing: about two dots across the band on a phone. */
        const val SPACING_DP = 22f
        /** Field speed above which it counts as moving (no rest mode), dp/s. */
        const val MOVING_DP_S = 0.3
        /** Faster than this: redraw at every vsync and ask for the top refresh rate, dp/s. */
        const val FAST_DP_S = 20.0
        /** Slower than this: 30 redraws a second are enough, dp/s (between: 60). */
        const val SLOW_DP_S = 5.0
        private const val NANOS_60_FPS = 1_000_000_000L / 60
        private const val NANOS_30_FPS = 1_000_000_000L / 30
        /** Vsyncs jitter; without slack a 60 fps pace on a 120 Hz display would drop to 40. */
        private const val PACE_TOLERANCE_NANOS = 2_000_000L
        /** Dimming counts as finished this close to the calm level. */
        const val SETTLED_INTENSITY = 0.03
        /** Calm this long → stop the frame loop. */
        const val IDLE_AFTER_S = 1.0
        /** Slow fallback poll while idle (sensor thread wakes motion immediately on onset). */
        const val IDLE_CHECK_MS = 500L
    }
}
