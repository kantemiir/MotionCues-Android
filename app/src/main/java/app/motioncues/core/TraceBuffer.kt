package app.motioncues.core

/**
 * Fixed-size ring buffer of rows for the live charts. One thread writes, the UI reads.
 * A reader may see a row that is being written; for a chart that is harmless.
 */
class TraceBuffer(val capacity: Int, val channels: Int) {
    private val data = FloatArray(capacity * channels)

    /** Total rows ever written. */
    @Volatile var written: Long = 0L
        private set

    val size: Int get() = if (written < capacity) written.toInt() else capacity

    fun write(values: FloatArray) {
        val row = (written % capacity).toInt()
        val base = row * channels
        for (c in 0 until channels) data[base + c] = values[c]
        written++
    }

    /** Value of [channel] in the [index]-th row, 0 = oldest kept row, size-1 = newest. */
    operator fun get(index: Int, channel: Int): Float {
        val w = written
        val n = if (w < capacity) w.toInt() else capacity
        val first = if (w < capacity) 0L else w - capacity
        val row = ((first + index.coerceIn(0, maxOf(0, n - 1))) % capacity).toInt()
        return data[row * channels + channel]
    }

    fun clear() {
        written = 0L
    }

    companion object {
        /** Rows per second written by MotionProcessor. */
        const val RATE_HZ = 50
        const val SECONDS = 30

        const val CH_RAW_LON = 0
        const val CH_LON = 1
        const val CH_RAW_LAT = 2
        const val CH_LAT = 3
        const val CH_DOT_X = 4
        const val CH_DOT_Y = 5
        const val CH_GATE = 6
        const val CH_YAW = 7
        const val CHANNELS = 8
    }
}
