package app.motioncues.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Binary trip recording (.mcrec). Compact and allocation-free to write at ~1000 events/s.
 *
 * Layout: "MCREC" magic, int version, long startElapsedNanos, long startWallMillis,
 * then events: byte type, long timestamp (elapsedRealtimeNanos clock), payload by type.
 */
object RecordFormat {
    const val MAGIC = "MCREC"
    const val VERSION = 1

    const val LINEAR: Byte = 1
    const val GRAVITY: Byte = 2
    const val GYRO: Byte = 3
    const val ACCEL: Byte = 4
    /** payload: int Surface rotation. */
    const val ROTATION: Byte = 5
    /** payload: double lat, double lon, double altitude m, float speed m/s, float bearing °, float accuracy m. */
    const val GPS: Byte = 6
    /** payload: int mark code. */
    const val MARK: Byte = 7

    const val MARK_SICK = 1
    const val MARK_ODD = 2
    fun markName(code: Int): String = when (code) {
        MARK_SICK -> "мутит"
        MARK_ODD -> "странно"
        else -> "метка $code"
    }
}

/** Writes events from a single thread. Not thread-safe by design. */
class RecordWriter(out: OutputStream, startElapsedNanos: Long, startWallMillis: Long) : Closeable {
    private val d = DataOutputStream(BufferedOutputStream(out, 64 * 1024))

    var events: Long = 0L
        private set

    init {
        d.writeBytes(RecordFormat.MAGIC)
        d.writeInt(RecordFormat.VERSION)
        d.writeLong(startElapsedNanos)
        d.writeLong(startWallMillis)
    }

    fun sensor(type: Byte, tNanos: Long, x: Float, y: Float, z: Float) {
        d.writeByte(type.toInt())
        d.writeLong(tNanos)
        d.writeFloat(x); d.writeFloat(y); d.writeFloat(z)
        events++
    }

    fun rotation(tNanos: Long, rotation: Int) {
        d.writeByte(RecordFormat.ROTATION.toInt())
        d.writeLong(tNanos)
        d.writeInt(rotation)
        events++
    }

    fun gps(tNanos: Long, lat: Double, lon: Double, altitude: Double, speed: Float, bearing: Float, accuracy: Float) {
        d.writeByte(RecordFormat.GPS.toInt())
        d.writeLong(tNanos)
        d.writeDouble(lat); d.writeDouble(lon); d.writeDouble(altitude)
        d.writeFloat(speed); d.writeFloat(bearing); d.writeFloat(accuracy)
        events++
    }

    fun mark(tNanos: Long, code: Int) {
        d.writeByte(RecordFormat.MARK.toInt())
        d.writeLong(tNanos)
        d.writeInt(code)
        events++
    }

    fun flush() = d.flush()

    override fun close() = d.close()
}

/** One decoded event; [RecordReader.next] refills the same instance. */
class RecordEvent {
    var type: Byte = 0
    var t: Long = 0L
    var x = 0f
    var y = 0f
    var z = 0f
    var int = 0
    var lat = 0.0
    var lon = 0.0
    var altitude = 0.0
    var speed = 0f
    var bearing = 0f
    var accuracy = 0f
}

class RecordReader(input: InputStream) : Closeable {
    private val d = DataInputStream(BufferedInputStream(input, 64 * 1024))
    val version: Int
    val startElapsedNanos: Long
    val startWallMillis: Long

    init {
        val magic = ByteArray(RecordFormat.MAGIC.length)
        d.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != RecordFormat.MAGIC) throw IOException("Not a MotionCues recording")
        version = d.readInt()
        if (version != RecordFormat.VERSION) throw IOException("Unsupported recording version $version")
        startElapsedNanos = d.readLong()
        startWallMillis = d.readLong()
    }

    /** Reads the next event into [e]. Returns false at the end of the file (a cut-off last event is ignored). */
    fun next(e: RecordEvent): Boolean {
        return try {
            val type = d.readByte()
            e.type = type
            e.t = d.readLong()
            when (type) {
                RecordFormat.LINEAR, RecordFormat.GRAVITY, RecordFormat.GYRO, RecordFormat.ACCEL -> {
                    e.x = d.readFloat(); e.y = d.readFloat(); e.z = d.readFloat()
                }
                RecordFormat.ROTATION, RecordFormat.MARK -> e.int = d.readInt()
                RecordFormat.GPS -> {
                    e.lat = d.readDouble(); e.lon = d.readDouble(); e.altitude = d.readDouble()
                    e.speed = d.readFloat(); e.bearing = d.readFloat(); e.accuracy = d.readFloat()
                }
                else -> throw IOException("Unknown event type $type")
            }
            true
        } catch (_: EOFException) {
            false
        }
    }

    override fun close() = d.close()
}
