package app.motioncues.core

/** All timestamps use elapsedRealtimeNanos within a single boot. */
data class TripEvent(val time: Long, val enter: Boolean, val source: String)

class TripEvents(var last: Long = -1L) {
    var sawExit = false
        private set

    /** Coalesce a delivery, retaining an intervening exit for manual suppression. */
    fun accept(now: Long, events: List<TripEvent>): TripEvent? {
        sawExit = false
        var result: TripEvent? = null
        for (e in events.sortedBy { it.time }) {
            if (e.time <= last || e.time > now) continue
            last = e.time
            // A delayed exit still ends the current ride unless superseded by a newer event.
            val maxAge = if (e.enter) MAX_ENTER_AGE_NS else MAX_EXIT_AGE_NS
            if (now - e.time > maxAge) continue
            if (!e.enter) sawExit = true
            result = e
        }
        return result
    }

    companion object {
        private const val MAX_ENTER_AGE_NS = 120_000_000_000L
        private const val MAX_EXIT_AGE_NS = 600_000_000_000L
    }
}

/** Ignore stale batches and implausibly close duplicates. Step time, not delivery time. */
class WalkWindow(private val started: Long) {
    private val steps = LongArray(12)
    private var count = 0
    private var next = 0
    private var last = -1L

    fun add(time: Long, now: Long): Boolean {
        if (time < started || now - time !in 0L..15_000_000_000L) return false
        if (last >= 0L && time - last < 220_000_000L) return false
        last = time
        steps[next] = time
        next = (next + 1) % steps.size
        if (count < steps.size) count++
        return count == steps.size && time - steps[next] <= 15_000_000_000L
    }
}
