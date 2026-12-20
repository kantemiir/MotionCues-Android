package app.motioncues.engine

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import app.motioncues.R
import app.motioncues.core.CueField
import app.motioncues.settings.OverlayStyle
import app.motioncues.settings.LabFeature
import app.motioncues.settings.SettingsRepository
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** What the lab asks the overlay to draw; written on the main thread, read by the frame loop. */
object LabOverlay {
    @Volatile var trueHorizon = false
    /** 0..[LabEngine.MAX_DIM]: how much the screen is darkened now. */
    @Volatile var dim = 0f
    /** Steady downward drift of the dots from the car's speed, dp/s (0 = off or no GPS). */
    @Volatile var flowDpS = 0f

    fun clear() {
        trueHorizon = false
        dim = 0f
        flowDpS = 0f
    }
}

/**
 * «Лаборатория»: ideas without studies behind them (see [LabFeature]), each off by default. Runs at
 * [RATE_HZ] on the main thread during a trip. All thresholds are this app's choice.
 */
object LabEngine {
    private const val TAG = "LAB"
    private const val RATE_HZ = 20
    private const val STEP_FAST_MS = 1000L / RATE_HZ
    private const val STEP_SLOW_MS = 1000L

    /** Cue onset: the push past the dead zone, m/s². */
    const val ONSET_MS2 = 1.2
    /** The push must fall below this before the next cue on the same axis. */
    const val RESET_MS2 = 0.5
    const val CUE_GAP_MS = 3_000L

    /** Rocking (dose band RMS over [ROCK_WINDOW_S]) from which the dimming starts and where it is full, m/s². */
    const val DIM_FROM = 0.15
    const val DIM_FULL = 0.5
    const val MAX_DIM = 0.3f
    const val ROCK_WINDOW_S = 10.0

    /** Fresh air: ∫a² in the dose band since the last reminder, m²/s³, and the minimum gap. */
    const val AIR_DOSE = 8.0
    const val AIR_GAP_MS = 15 * 60_000L

    /** Speed flow: dp/s per m/s of speed, and the cap. */
    const val FLOW_DP_PER_MS = 1.2f
    const val FLOW_MAX_DP_S = 40f

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var running = false
    private var screenOn = true
    private var stepMs = STEP_FAST_MS
    private var features: Set<LabFeature> = emptySet()

    private var lonArmed = true
    private var latArmed = true
    private var lastCueMs = 0L
    private var rockRms = 0.0
    private var lastSumSq = Double.NaN
    private var airSumSq = Double.NaN
    private var lastAirMs = 0L

    /** The speed flow needs GPS; the service asks for it while this is true. */
    @Volatile var wantsGps = false
        private set

    fun start(context: Context) {
        stop()
        val a = context.applicationContext
        app = a
        running = true
        screenOn = a.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        lonArmed = true
        latArmed = true
        lastCueMs = 0L
        rockRms = 0.0
        lastSumSq = Double.NaN
        airSumSq = Double.NaN
        lastAirMs = SystemClock.elapsedRealtime()
        applyFeatures(a, refreshService = false)
    }

    /** Re-reads lab toggles during an active trip so switches take effect immediately. Main thread. */
    fun syncSettings(context: Context) {
        if (!running) return
        applyFeatures(context.applicationContext, refreshService = true)
    }

    /** Pauses the lab tick while the screen is off. Main thread. */
    fun setScreenOn(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        if (on) lastSumSq = Double.NaN else LabOverlay.flowDpS = 0f
        updateTicker()
    }

    private fun applyFeatures(a: Context, refreshService: Boolean) {
        val prev = features
        val next = SettingsRepository.dots.value.lab
        val prevGps = wantsGps
        features = next

        LabOverlay.trueHorizon = LabFeature.TRUE_HORIZON in next
        if (LabFeature.SOUND_CUES in next && LabFeature.SOUND_CUES !in prev) SoundCue.prepare()
        if (LabFeature.SOUND_CUES !in next && LabFeature.SOUND_CUES in prev) SoundCue.release()
        if (LabFeature.DIM_ON_SHAKE !in next) {
            rockRms = 0.0
            lastSumSq = Double.NaN
            LabOverlay.dim = 0f
        }
        wantsGps = LabFeature.SPEED_FLOW in next && GpsTracker.hasPermission(a) &&
            SettingsRepository.dots.value.style != OverlayStyle.HORIZON
        if (!wantsGps) LabOverlay.flowDpS = 0f
        OverlayController.wakeView()
        updateTicker()

        if (next != prev) {
            AppLog.i(TAG, if (next.isEmpty()) "выключено" else "включено: ${next.joinToString { it.name }}")
        }
        if (refreshService && wantsGps != prevGps && MotionControl.running.value) {
            runCatching {
                a.startService(Intent(a, MotionService::class.java).setAction(MotionService.ACTION_REFRESH))
            }.onFailure { AppLog.e(TAG, "не удалось обновить GPS-режим сервиса", it) }
        }
    }

    private fun updateTicker() {
        main.removeCallbacks(tick)
        if (!running || !screenOn || features.isEmpty()) return
        val needFast = LabFeature.HAPTIC_CUES in features ||
            LabFeature.SOUND_CUES in features ||
            LabFeature.DIM_ON_SHAKE in features ||
            wantsGps
        val needSlow = LabFeature.FRESH_AIR in features
        if (!needFast && !needSlow) return
        stepMs = if (needFast) STEP_FAST_MS else STEP_SLOW_MS
        main.postDelayed(tick, stepMs)
    }

    fun stop() {
        main.removeCallbacks(tick)
        running = false
        screenOn = true
        app = null
        features = emptySet()
        wantsGps = false
        LabOverlay.clear()
        SoundCue.release()
    }

    private val tick = object : Runnable {
        override fun run() {
            val a = app ?: return
            if (!running || !screenOn) return
            step(a, stepMs / 1000.0)
            main.postDelayed(this, stepMs)
        }
    }

    private fun step(a: Context, dt: Double) {
        val p = MotionEngine.processor
        val dz = SettingsRepository.tuning.value.deadZoneMs2
        val gate = if (p.fresh(SystemClock.elapsedRealtimeNanos())) p.handGate.toDouble() else 0.0
        val lon = CueField.deadZone(p.lon * gate, dz)
        val lat = CueField.deadZone(p.lat * gate, dz)
        val now = SystemClock.elapsedRealtime()

        // Haptic and sound cues: once per manoeuvre, at its start.
        val cues = LabFeature.HAPTIC_CUES in features || LabFeature.SOUND_CUES in features
        if (cues) {
            if (abs(lon) < RESET_MS2) lonArmed = true
            if (abs(lat) < RESET_MS2) latArmed = true
            val gapOk = now - lastCueMs >= CUE_GAP_MS
            if (gapOk && latArmed && abs(lat) >= ONSET_MS2) {
                latArmed = false
                lastCueMs = now
                // lat > 0 = turning right: the body is pushed to the left.
                cue(a, turn = true, pushLeft = lat > 0)
            } else if (gapOk && lonArmed && lon <= -ONSET_MS2) {
                lonArmed = false
                lastCueMs = now
                cue(a, turn = false, pushLeft = false)
            }
        }

        val sumSq = p.dose.snapshot().sumSq
        if (LabFeature.DIM_ON_SHAKE in features) {
            if (!lastSumSq.isNaN()) {
                val inst = ((sumSq - lastSumSq) / dt).coerceAtLeast(0.0) // a² now
                val k = 1.0 - exp(-dt / ROCK_WINDOW_S)
                rockRms = sqrt(rockRms * rockRms + (inst - rockRms * rockRms) * k)
            }
            val target = (((rockRms - DIM_FROM) / (DIM_FULL - DIM_FROM)).coerceIn(0.0, 1.0) * MAX_DIM).toFloat()
            val prev = LabOverlay.dim
            LabOverlay.dim = prev + (target - prev) * 0.05f
            if (abs(LabOverlay.dim - prev) > 0.002f) OverlayController.wakeView()
        }
        lastSumSq = sumSq

        if (LabFeature.FRESH_AIR in features) {
            if (airSumSq.isNaN()) airSumSq = sumSq
            if (sumSq - airSumSq >= AIR_DOSE && now - lastAirMs >= AIR_GAP_MS && !ModuleEngine.busy()) {
                airSumSq = sumSq
                lastAirMs = now
                ModuleEngine.show(a, a.getString(R.string.msg_fresh_air))
                AppLog.i(TAG, "напоминание о свежем воздухе")
            }
        }

        if (wantsGps) {
            val s = MotionEngine.speed
            val flow = if (GpsTracker.isRunning && s.available) (s.speedMs * FLOW_DP_PER_MS).coerceAtMost(FLOW_MAX_DP_S) else 0f
            if (abs(flow - LabOverlay.flowDpS) > 0.2f) {
                LabOverlay.flowDpS = flow
                OverlayController.wakeView()
            }
        }
    }

    private fun cue(a: Context, turn: Boolean, pushLeft: Boolean) {
        if (LabFeature.HAPTIC_CUES in features) {
            if (turn) Haptics.tap(a) else Haptics.doubleTap(a)
        }
        if (LabFeature.SOUND_CUES in features && TonePlayer.headphones(a)) {
            // Braking: both ears; a turn: the ear on the side the body is pushed to.
            SoundCue.play(if (!turn) 0f else if (pushLeft) -1f else 1f)
        }
    }
}
