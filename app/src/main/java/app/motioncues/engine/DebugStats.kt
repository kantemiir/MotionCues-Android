package app.motioncues.engine

import android.os.SystemClock

/** Counters for the debug screen. Written from the sensor and frame threads; read by the UI. */
object DebugStats {
    @Volatile var countersSinceNanos: Long = SystemClock.elapsedRealtimeNanos()
        private set
    /** Set when the dots stop, so rates stay as they were instead of decaying. 0 while running. */
    @Volatile var countersEndNanos: Long = 0L
        private set

    @Volatile var linearEvents = 0L
    @Volatile var gravityEvents = 0L
    @Volatile var gyroEvents = 0L
    @Volatile var accelEvents = 0L

    @Volatile var frames = 0L
    @Volatile var missedFrames = 0L
    /** Smoothed frames per second of the overlay. */
    @Volatile var fps = 0f
    /** Redraws per second of the dots over the last second (paced by their speed). */
    @Volatile var drawHz = 0f
    /** Display refresh rate the overlay sees, Hz. */
    @Volatile var displayHz = 0f
    /** Smoothed age of the newest sensor sample when a frame is drawn, ms. */
    @Volatile var sampleAgeMs = 0f
    /** Window opacity in use and the system maximum for pass-through touches. */
    @Volatile var windowAlpha = 0f
    @Volatile var maxObscuring = 0f
    /** How visible the dots are right now, 0..1. */
    @Volatile var dotsAlpha = 0f
    /** true while the frame loop sleeps because the dots rest. */
    @Volatile var overlayIdle = false
    /** true while the overlay asks for the display's top refresh rate. */
    @Volatile var highRefresh = false
    /** Share of time the frame loop slept since the counters were reset, from [idleNanos]. */
    @Volatile var idleNanos = 0L

    // Battery session: from the moment the dots start until they stop (or until "reset").
    @Volatile var sessionStartNanos = 0L
    @Volatile var sessionEndNanos = 0L
    @Volatile var startChargeUah = Long.MIN_VALUE
    @Volatile var endChargeUah = Long.MIN_VALUE
    @Volatile var startPct = -1
    @Volatile var endPct = -1
    @Volatile var chargingSeen = false

    fun resetCounters() {
        linearEvents = 0; gravityEvents = 0; gyroEvents = 0; accelEvents = 0
        frames = 0; missedFrames = 0; idleNanos = 0
        countersSinceNanos = SystemClock.elapsedRealtimeNanos()
        countersEndNanos = 0L
    }

    fun freezeCounters() {
        countersEndNanos = SystemClock.elapsedRealtimeNanos()
        dotsAlpha = 0f
    }

    fun secondsSinceReset(): Double {
        val end = if (countersEndNanos != 0L) countersEndNanos else SystemClock.elapsedRealtimeNanos()
        return ((end - countersSinceNanos) / 1e9).coerceAtLeast(0.001)
    }
}
