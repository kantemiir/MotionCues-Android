package app.motioncues.engine

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties

data class RecordingInfo(
    val file: File,
    val name: String,
    val startedWallMillis: Long,
    val durationSeconds: Double,
    val sizeBytes: Long,
    val gpsFixes: Int,
    val marks: Int,
)

/** Trip recordings stored in the app's private files: `<id>.mcrec` plus a `<id>.meta` sidecar. */
object Recordings {
    private val nameFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val idFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    fun dir(context: Context): File = File(context.filesDir, "recordings").apply { mkdirs() }

    fun newFile(context: Context, wallMillis: Long): File =
        File(dir(context), "trip-${idFormat.format(Date(wallMillis))}.mcrec")

    fun metaFile(recording: File): File = File(recording.parentFile, recording.nameWithoutExtension + ".meta")

    fun displayName(wallMillis: Long): String = nameFormat.format(Date(wallMillis))

    fun writeMeta(recording: File, props: Map<String, String>) {
        val p = Properties()
        props.forEach { (k, v) -> p.setProperty(k, v) }
        metaFile(recording).outputStream().use { p.store(it, "MotionCues recording") }
    }

    fun readMeta(recording: File): Properties {
        val p = Properties()
        val m = metaFile(recording)
        if (m.exists()) runCatching { m.inputStream().use { p.load(it) } }
        return p
    }

    /** Newest first. Blocking IO. */
    fun list(context: Context): List<RecordingInfo> =
        dir(context).listFiles { f -> f.extension == "mcrec" }.orEmpty()
            .map { f ->
                val meta = readMeta(f)
                val started = meta.getProperty("startWallMillis")?.toLongOrNull() ?: f.lastModified()
                RecordingInfo(
                    file = f,
                    name = displayName(started),
                    startedWallMillis = started,
                    // Without metadata (the app was killed mid-recording) estimate from size: ~21 bytes × ~1000 events/s.
                    durationSeconds = meta.getProperty("durationSeconds")?.toDoubleOrNull() ?: (f.length() / 21_000.0),
                    sizeBytes = f.length(),
                    gpsFixes = meta.getProperty("gpsFixes")?.toIntOrNull() ?: 0,
                    marks = meta.getProperty("marks")?.toIntOrNull() ?: 0,
                )
            }
            .sortedByDescending { it.startedWallMillis }

    fun delete(context: Context, info: RecordingInfo): Boolean {
        val ok = info.file.delete()
        metaFile(info.file).delete()
        AppLog.i("REC", "удалена запись ${info.file.name}: ${if (ok) "ок" else "не удалось"}")
        return ok
    }
}
