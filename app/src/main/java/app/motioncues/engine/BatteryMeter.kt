package app.motioncues.engine

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock

/**
 * Measures how fast the whole phone drains while the dots run. Uses the battery charge
 * counter (µAh) when the phone provides it, so a figure appears after a few minutes;
 * otherwise falls back to whole percents, which needs a longer session.
 */
object BatteryMeter {

    class Reading(
        /** %/h of the full battery, or null while there is not enough data or the phone is charging. */
        val pctPerHour: Double?,
        val minutes: Double,
        /** true = the session is still running; false = result of the last session. */
        val live: Boolean,
        val charging: Boolean,
        /** true = charge counter in µAh; false = whole percents only. */
        val precise: Boolean,
    ) {
        val minMinutes: Int get() = if (precise) PRECISE_MIN_MINUTES else COARSE_MIN_MINUTES
    }

    private fun manager(context: Context): BatteryManager? = context.getSystemService(BatteryManager::class.java)

    private fun chargeUah(context: Context): Long {
        val v = manager(context)?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: Long.MIN_VALUE
        return if (v == Long.MIN_VALUE || v <= 0L) Long.MIN_VALUE else v
    }

    private fun percent(context: Context): Int =
        manager(context)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1

    private fun charging(context: Context): Boolean = manager(context)?.isCharging == true

    fun beginSession(context: Context) {
        DebugStats.sessionStartNanos = SystemClock.elapsedRealtimeNanos()
        DebugStats.sessionEndNanos = 0L
        DebugStats.startChargeUah = chargeUah(context)
        DebugStats.startPct = percent(context)
        DebugStats.endChargeUah = Long.MIN_VALUE
        DebugStats.endPct = -1
        DebugStats.chargingSeen = charging(context)
    }

    fun endSession(context: Context) {
        if (DebugStats.sessionStartNanos == 0L || DebugStats.sessionEndNanos != 0L) return
        DebugStats.sessionEndNanos = SystemClock.elapsedRealtimeNanos()
        DebugStats.endChargeUah = chargeUah(context)
        DebugStats.endPct = percent(context)
        if (charging(context)) DebugStats.chargingSeen = true
    }

    fun read(context: Context): Reading? {
        val start = DebugStats.sessionStartNanos
        if (start == 0L) return null
        val live = DebugStats.sessionEndNanos == 0L
        if (live && charging(context)) DebugStats.chargingSeen = true

        val endNanos = if (live) SystemClock.elapsedRealtimeNanos() else DebugStats.sessionEndNanos
        val endCharge = if (live) chargeUah(context) else DebugStats.endChargeUah
        val endPct = if (live) percent(context) else DebugStats.endPct
        val startCharge = DebugStats.startChargeUah
        val startPct = DebugStats.startPct

        val hours = (endNanos - start) / 3.6e12
        val minutes = hours * 60.0
        val precise = startCharge != Long.MIN_VALUE && endCharge != Long.MIN_VALUE && startPct > 0
        val charging = DebugStats.chargingSeen || (precise && endCharge > startCharge)
        val minMinutes = if (precise) PRECISE_MIN_MINUTES else COARSE_MIN_MINUTES

        val rate = when {
            charging || minutes < minMinutes -> null
            precise -> {
                val fullUah = startCharge / (startPct / 100.0)
                (startCharge - endCharge) / fullUah * 100.0 / hours
            }
            startPct >= 0 && endPct >= 0 -> (startPct - endPct) / hours
            else -> null
        }
        return Reading(rate, minutes, live, charging, precise)
    }

    const val PRECISE_MIN_MINUTES = 5
    const val COARSE_MIN_MINUTES = 15
}
