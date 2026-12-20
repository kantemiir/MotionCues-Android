package app.motioncues.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringWriter

class RecordingTest {

    private fun sampleTrip(): ByteArray {
        val bytes = ByteArrayOutputStream()
        val w = RecordWriter(bytes, startElapsedNanos = 5_000_000_000L, startWallMillis = 1_790_000_000_000L)
        var t = 5_000_000_000L
        w.rotation(t, 0)
        // 2 s steady, then 3 s of braking at 2 m/s², phone flat with the top forward. 200 Hz.
        for (i in 0 until 1000) {
            val braking = i >= 400
            w.sensor(RecordFormat.GRAVITY, t, 0f, 0f, 9.81f)
            w.sensor(RecordFormat.LINEAR, t, 0f, if (braking) -2f else 0f, 0f)
            w.sensor(RecordFormat.GYRO, t, 0f, 0f, 0f)
            w.sensor(RecordFormat.ACCEL, t, 0f, if (braking) -2f else 0f, 9.81f)
            if (i % 200 == 0) w.gps(t, 55.7558, 37.6173, 150.0, 12.5f, 90f, 4f)
            if (i == 700) w.mark(t, RecordFormat.MARK_SICK)
            t += 5_000_000L
        }
        w.close()
        return bytes.toByteArray()
    }

    @Test
    fun writeThenReadRoundTrip() {
        val data = sampleTrip()
        val r = RecordReader(ByteArrayInputStream(data))
        assertEquals(5_000_000_000L, r.startElapsedNanos)
        assertEquals(1_790_000_000_000L, r.startWallMillis)
        val e = RecordEvent()
        var linear = 0
        var gps = 0
        var marks = 0
        var lastGps: Double = 0.0
        while (r.next(e)) {
            when (e.type) {
                RecordFormat.LINEAR -> linear++
                RecordFormat.GPS -> { gps++; lastGps = e.lat }
                RecordFormat.MARK -> { marks++; assertEquals(RecordFormat.MARK_SICK, e.int) }
            }
        }
        assertEquals(1000, linear)
        assertEquals(5, gps)
        assertEquals(1, marks)
        assertEquals(55.7558, lastGps, 1e-9)
    }

    @Test
    fun truncatedFileStopsCleanly() {
        val data = sampleTrip()
        val cut = data.copyOf(data.size - 7) // power loss in the middle of the last event
        val r = RecordReader(ByteArrayInputStream(cut))
        val e = RecordEvent()
        var n = 0
        while (r.next(e)) n++
        assertTrue(n > 3000)
        assertFalse(r.next(e))
    }

    @Test
    fun csvExportResamplesAndShowsBraking() {
        val sensors = StringWriter()
        val gps = StringWriter()
        val marks = StringWriter()
        val summary = RecordCsv.export(RecordReader(ByteArrayInputStream(sampleTrip())), Tuning.DEFAULT, sensors, gps, marks, rateHz = 25)

        val lines = sensors.toString().trim().lines()
        assertEquals(RecordCsv.SENSORS_HEADER, lines.first())
        // 5 s at 25 Hz.
        assertTrue("rows=${summary.sensorRows}", summary.sensorRows in 124..126)
        assertEquals(5, summary.gpsFixes)
        assertEquals(1, summary.marks)
        assertTrue("braking must show as negative longitudinal", summary.maxAbsLon > 0.8)

        val last = lines.last().split(',')
        assertEquals(23, last.size)
        assertTrue(last[16].toDouble() < -0.5) // car_lon during braking
        assertTrue(last[21].toDouble() < -0.5) // own_lon during braking
        assertTrue(summary.maxAbsOwnLon > 0.8)
        assertTrue(gps.toString().contains("55.7558000,37.6173000"))
        assertTrue(gps.toString().contains(",45.0,")) // 12.5 m/s = 45 km/h
        assertTrue(marks.toString().contains("мутит"))
    }

    @Test
    fun fixedFormattingIsLocaleFree() {
        val sb = StringBuilder()
        RecordCsv.fixed(sb, -1.23456, 3); sb.append('|')
        RecordCsv.fixed(sb, 0.0004, 3); sb.append('|')
        RecordCsv.fixed(sb, -0.0004, 3); sb.append('|')
        RecordCsv.fixed(sb, 12.0, 1)
        assertEquals("-1.235|0.000|0.000|12.0", sb.toString())
    }

    @Test
    fun traceBufferKeepsTheNewestRows() {
        val b = TraceBuffer(capacity = 4, channels = 2)
        for (i in 1..6) b.write(floatArrayOf(i.toFloat(), -i.toFloat()))
        assertEquals(4, b.size)
        assertEquals(3f, b[0, 0], 0f)
        assertEquals(6f, b[3, 0], 0f)
        assertEquals(-6f, b[3, 1], 0f)
    }

    @Test
    fun processorPicksUpNewTuning() {
        val android = Tuning.DEFAULT.copy(ownGravity = false)
        val p = MotionProcessor(android)
        p.onGravity(0f, 0f, 9.81f)
        var t = 1_000_000_000L
        repeat(200) { p.onLinear(0f, 0f, 0f, t); t += 5_000_000L }
        p.tuning = android.copy(lowPassHz = 0.5)
        repeat(100) { p.onLinear(0f, -2f, 0f, t); t += 5_000_000L } // 0.5 s of braking
        val slow = p.lon

        val q = MotionProcessor(android)
        q.onGravity(0f, 0f, 9.81f)
        t = 1_000_000_000L
        repeat(200) { q.onLinear(0f, 0f, 0f, t); t += 5_000_000L }
        repeat(100) { q.onLinear(0f, -2f, 0f, t); t += 5_000_000L }
        val fast = q.lon
        assertTrue("lower cut-off reacts slower: slow=$slow fast=$fast", slow > fast)
        assertTrue(p.trace.size > 0)
    }
}
