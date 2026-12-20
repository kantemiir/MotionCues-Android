package app.motioncues.core

import java.io.Writer
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Converts a binary recording into small CSV files that fit in a chat message:
 * sensors resampled to [rateHz] together with the app's own processing, plus GPS and marks.
 */
object RecordCsv {

    class Summary(
        val durationSeconds: Double,
        val sensorRows: Long,
        val gpsFixes: Int,
        val marks: Int,
        val maxAbsLon: Double,
        val maxAbsLat: Double,
        val maxAbsOwnLon: Double,
        val maxAbsOwnLat: Double,
    )

    /**
     * car_* = Android linear acceleration projected on the car axes; own_* = the same from the raw
     * accelerometer minus our own gravity estimate. Both are computed here at the full sensor rate.
     */
    const val SENSORS_HEADER =
        "t_s,lin_x,lin_y,lin_z,grav_x,grav_y,grav_z,gyro_x,gyro_y,gyro_z,acc_x,acc_y,acc_z,rotation," +
            "car_lon_raw,car_lat_raw,car_lon,car_lat,hand_gate," +
            "own_lon_raw,own_lat_raw,own_lon,own_lat"
    const val GPS_HEADER = "t_s,lat,lon,altitude_m,speed_kmh,bearing_deg,accuracy_m"
    const val MARKS_HEADER = "t_s,mark"

    fun export(
        reader: RecordReader,
        tuning: Tuning,
        sensors: Writer,
        gps: Writer,
        marks: Writer,
        rateHz: Int = 25,
    ): Summary {
        val processor = MotionProcessor(tuning.copy(ownGravity = false))
        val own = MotionProcessor(tuning.copy(ownGravity = true))
        var maxOwnLon = 0.0
        var maxOwnLat = 0.0
        val e = RecordEvent()
        val sb = StringBuilder(256)
        val lin = FloatArray(3)
        val grav = FloatArray(3)
        val gyro = FloatArray(3)
        val acc = FloatArray(3)
        var rotation = 0
        val step = 1_000_000_000L / rateHz
        var t0 = Long.MIN_VALUE
        var nextTick = 0L
        var lastT = 0L
        var rows = 0L
        var fixes = 0
        var markCount = 0
        var maxLon = 0.0
        var maxLat = 0.0

        sensors.write(SENSORS_HEADER); sensors.write("\n")
        gps.write(GPS_HEADER); gps.write("\n")
        marks.write(MARKS_HEADER); marks.write("\n")

        while (reader.next(e)) {
            if (t0 == Long.MIN_VALUE) {
                t0 = e.t
                nextTick = t0
            }
            // Emit resampled rows for every tick that passed before this event.
            while (e.t >= nextTick) {
                sb.setLength(0)
                fixed(sb, (nextTick - t0) / 1e9, 3)
                for (v in lin) { sb.append(','); fixed(sb, v.toDouble(), 3) }
                for (v in grav) { sb.append(','); fixed(sb, v.toDouble(), 3) }
                for (v in gyro) { sb.append(','); fixed(sb, v.toDouble(), 4) }
                for (v in acc) { sb.append(','); fixed(sb, v.toDouble(), 3) }
                sb.append(',').append(rotation)
                sb.append(','); fixed(sb, processor.rawLon.toDouble(), 3)
                sb.append(','); fixed(sb, processor.rawLat.toDouble(), 3)
                sb.append(','); fixed(sb, processor.lon.toDouble(), 3)
                sb.append(','); fixed(sb, processor.lat.toDouble(), 3)
                sb.append(','); fixed(sb, processor.handGate.toDouble(), 2)
                sb.append(','); fixed(sb, own.rawLon.toDouble(), 3)
                sb.append(','); fixed(sb, own.rawLat.toDouble(), 3)
                sb.append(','); fixed(sb, own.lon.toDouble(), 3)
                sb.append(','); fixed(sb, own.lat.toDouble(), 3)
                sb.append('\n')
                sensors.append(sb)
                rows++
                maxLon = maxOf(maxLon, abs(processor.lon.toDouble()))
                maxLat = maxOf(maxLat, abs(processor.lat.toDouble()))
                maxOwnLon = maxOf(maxOwnLon, abs(own.lon.toDouble()))
                maxOwnLat = maxOf(maxOwnLat, abs(own.lat.toDouble()))
                nextTick += step
            }
            lastT = e.t
            when (e.type) {
                RecordFormat.LINEAR -> {
                    lin[0] = e.x; lin[1] = e.y; lin[2] = e.z
                    processor.onLinear(e.x, e.y, e.z, e.t)
                }
                RecordFormat.GRAVITY -> {
                    grav[0] = e.x; grav[1] = e.y; grav[2] = e.z
                    processor.onGravity(e.x, e.y, e.z)
                }
                RecordFormat.GYRO -> {
                    gyro[0] = e.x; gyro[1] = e.y; gyro[2] = e.z
                    processor.onGyro(e.x, e.y, e.z, e.t)
                    own.onGyro(e.x, e.y, e.z, e.t)
                }
                RecordFormat.ACCEL -> {
                    acc[0] = e.x; acc[1] = e.y; acc[2] = e.z
                    own.onAccel(e.x, e.y, e.z, e.t)
                }
                RecordFormat.ROTATION -> {
                    rotation = e.int
                    processor.rotation = e.int
                    own.rotation = e.int
                }
                RecordFormat.GPS -> {
                    sb.setLength(0)
                    fixed(sb, (e.t - t0) / 1e9, 3)
                    sb.append(','); fixed(sb, e.lat, 7)
                    sb.append(','); fixed(sb, e.lon, 7)
                    sb.append(','); fixed(sb, e.altitude, 1)
                    sb.append(','); fixed(sb, e.speed * 3.6, 1)
                    sb.append(','); fixed(sb, e.bearing.toDouble(), 1)
                    sb.append(','); fixed(sb, e.accuracy.toDouble(), 1)
                    sb.append('\n')
                    gps.append(sb)
                    fixes++
                }
                RecordFormat.MARK -> {
                    sb.setLength(0)
                    fixed(sb, (e.t - t0) / 1e9, 3)
                    sb.append(',').append(RecordFormat.markName(e.int)).append('\n')
                    marks.append(sb)
                    markCount++
                }
            }
        }
        sensors.flush(); gps.flush(); marks.flush()
        val duration = if (t0 == Long.MIN_VALUE) 0.0 else (lastT - t0) / 1e9
        return Summary(duration, rows, fixes, markCount, maxLon, maxLat, maxOwnLon, maxOwnLat)
    }

    /** Fast fixed-point formatting with a dot as the decimal separator, independent of locale. */
    fun fixed(sb: StringBuilder, v: Double, decimals: Int) {
        if (v.isNaN() || v.isInfinite()) { sb.append('0'); return }
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val scaled = (abs(v) * scale).roundToLong()
        if (v < 0 && scaled != 0L) sb.append('-')
        sb.append(scaled / scale)
        if (decimals > 0) {
            sb.append('.')
            val frac = (scaled % scale).toString()
            repeat(decimals - frac.length) { sb.append('0') }
            sb.append(frac)
        }
    }
}
