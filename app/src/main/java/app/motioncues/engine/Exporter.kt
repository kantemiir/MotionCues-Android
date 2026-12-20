package app.motioncues.engine

import android.app.ActivityManager
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import app.motioncues.BuildInfo
import app.motioncues.core.RecordCsv
import app.motioncues.core.RecordReader
import app.motioncues.settings.Need
import app.motioncues.settings.Permissions
import app.motioncues.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Prepares files Kantemir can send to the chat: a recording as small CSV files (sensors at
 * 25 Hz with the app's processing, GPS, marks, info) and the event log with diagnostics.
 * Shares them via the system sheet or saves them to Downloads/MotionCues.
 */
object Exporter {
    private val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    private val human = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    suspend fun shareRecording(context: Context, info: RecordingInfo): String = guarded("выгрузить запись") {
        val files = withContext(Dispatchers.IO) { prepareRecording(context, info) }
        share(context, files, "Запись ${info.name}")
        "Файлы готовы (${sizeText(files)}). Выберите Telegram или чат и отправьте их Claude."
    }

    suspend fun saveRecordingToDownloads(context: Context, info: RecordingInfo): String = guarded("сохранить запись") {
        val files = withContext(Dispatchers.IO) { prepareRecording(context, info) }
        val folder = "MotionCues/${info.file.nameWithoutExtension}"
        withContext(Dispatchers.IO) { files.forEach { saveToDownloads(context, it, folder) } }
        "Сохранено в «Загрузки/$folder» (${sizeText(files)})."
    }

    suspend fun shareLog(context: Context): String = guarded("выгрузить журнал") {
        val files = withContext(Dispatchers.IO) { prepareLog(context) }
        share(context, files, "Журнал MotionCues")
        "Журнал готов. Выберите Telegram или чат и отправьте файлы Claude."
    }

    suspend fun saveLogToDownloads(context: Context): String = guarded("сохранить журнал") {
        val files = withContext(Dispatchers.IO) { prepareLog(context) }
        val folder = "MotionCues/log-${stamp.format(Date())}"
        withContext(Dispatchers.IO) { files.forEach { saveToDownloads(context, it, folder) } }
        "Сохранено в «Загрузки/$folder»."
    }

    private suspend fun guarded(what: String, block: suspend () -> String): String =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("EXPORT", "не удалось $what", e)
            "Не получилось $what: ${e.message ?: e.javaClass.simpleName}"
        }

    private fun exportDir(context: Context, name: String): File =
        File(File(context.cacheDir, "export"), name).apply {
            deleteRecursively()
            mkdirs()
        }

    private fun prepareRecording(context: Context, info: RecordingInfo): List<File> {
        val base = info.file.nameWithoutExtension
        val dir = exportDir(context, base)
        val sensors = File(dir, "$base-sensors-25hz.csv")
        val gps = File(dir, "$base-gps.csv")
        val marks = File(dir, "$base-marks.csv")
        val tuning = SettingsRepository.tuning.value
        val summary = RecordReader(info.file.inputStream()).use { reader ->
            sensors.bufferedWriter().use { sw ->
                gps.bufferedWriter().use { gw ->
                    marks.bufferedWriter().use { mw -> RecordCsv.export(reader, tuning, sw, gw, mw, rateHz = 25) }
                }
            }
        }
        val meta = Recordings.readMeta(info.file)
        val text = buildString {
            appendLine("MotionCues — запись поездки")
            appendLine("Начало: ${human.format(Date(info.startedWallMillis))}")
            appendLine("Длительность: ${"%.1f".format(Locale.US, summary.durationSeconds)} с")
            appendLine("Строк датчиков (25 Гц): ${summary.sensorRows}, точек GPS: ${summary.gpsFixes}, меток: ${summary.marks}")
            appendLine("Макс. |продольное| после фильтров: Android ${"%.2f".format(Locale.US, summary.maxAbsLon)}, своя гравитация ${"%.2f".format(Locale.US, summary.maxAbsOwnLon)} м/с²")
            appendLine("Макс. |боковое| после фильтров: Android ${"%.2f".format(Locale.US, summary.maxAbsLat)}, своя гравитация ${"%.2f".format(Locale.US, summary.maxAbsOwnLat)} м/с²")
            appendLine("Обработка в CSV сделана с текущими настройками фильтров: $tuning")
            appendLine("Файл записи: ${info.file.name}, ${info.sizeBytes} байт")
            appendLine("Приложение при выгрузке: ${BuildInfo.VERSION_LABEL}")
            appendLine()
            appendLine("Метаданные записи:")
            meta.stringPropertyNames().sorted().forEach { appendLine("  $it = ${meta.getProperty(it)}") }
            appendLine()
            appendLine("Колонки sensors.csv: ${RecordCsv.SENSORS_HEADER}")
            appendLine("lin = линейное ускорение, grav = гравитация, acc = сырой акселерометр (м/с², оси телефона);")
            appendLine("gyro = гироскоп (рад/с); car_* = оси машины по датчику Android: lon + разгон, lat + вправо; hand_gate 1 = сигналу доверяем;")
            appendLine("own_* = то же по своей гравитации (гироскоп + медленная подстройка, ${"%.0f".format(Locale.US, tuning.gravityTauS)} с). Оба варианта посчитаны на полной частоте датчиков.")
        }
        val infoFile = File(dir, "$base-info.txt").apply { writeText(text) }
        AppLog.i("EXPORT", "подготовлена запись $base: ${summary.sensorRows} строк, GPS ${summary.gpsFixes}, меток ${summary.marks}")
        return listOf(infoFile, sensors, gps, marks)
    }

    private fun prepareLog(context: Context): List<File> {
        val name = "log-${stamp.format(Date())}"
        val dir = exportDir(context, "log")
        val out = mutableListOf<File>()
        AppLog.previous(context).takeIf { it.exists() }?.let { out += it.copyTo(File(dir, "$name-events-old.log"), overwrite = true) }
        AppLog.current?.takeIf { it.exists() }?.let { out += it.copyTo(File(dir, "$name-events.log"), overwrite = true) }
        out += File(dir, "$name-diagnostics.txt").apply { writeText(diagnostics(context)) }
        return out
    }

    private fun diagnostics(context: Context): String = buildString {
        appendLine("MotionCues — диагностика, ${human.format(Date())}")
        appendLine("Приложение: ${BuildInfo.VERSION_LABEL}")
        appendLine("Телефон: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), сборка ${Build.DISPLAY}")
        appendLine("Точки включены: ${MotionControl.running.value}, запись: ${Recorder.state.value.recording}, воспроизведение: ${Player.state.value.playing}")
        appendLine()
        appendLine("Разрешения:")
        Need.entries.forEach { appendLine("  ${it.title}: ${if (Permissions.isGranted(context, it)) "да" else "нет"}") }
        appendLine()
        appendLine("Настройки точек: ${SettingsRepository.dots.value}")
        appendLine("Фильтры: ${SettingsRepository.tuning.value}")
        appendLine()
        appendLine("Отладка: кадры ${DebugStats.frames}, пропущено ${DebugStats.missedFrames}, fps ${DebugStats.fps}, экран ${DebugStats.displayHz} Гц, окно ${DebugStats.windowAlpha}/${DebugStats.maxObscuring}")
        val secs = DebugStats.secondsSinceReset()
        appendLine("Датчики за ${"%.0f".format(Locale.US, secs)} с: линейное ${DebugStats.linearEvents}, гравитация ${DebugStats.gravityEvents}, гироскоп ${DebugStats.gyroEvents}")
        BatteryMeter.read(context)?.let {
            appendLine("Батарея: ${it.pctPerHour?.let { r -> "%.2f %%/ч".format(Locale.US, r) } ?: "нет оценки"}, ${"%.0f".format(Locale.US, it.minutes)} мин, зарядка ${it.charging}, точно ${it.precise}")
        }
        appendLine()
        appendLine("Последние завершения процесса (по данным системы):")
        val am = context.getSystemService(ActivityManager::class.java)
        val exits = runCatching { am?.getHistoricalProcessExitReasons(context.packageName, 0, 15) }.getOrNull().orEmpty()
        if (exits.isEmpty()) appendLine("  нет данных")
        exits.forEach {
            appendLine("  ${human.format(Date(it.timestamp))}: ${AppLog.reasonName(it.reason)}, важность ${it.importance}, статус ${it.status}${it.description?.let { d -> ", «$d»" } ?: ""}")
        }
    }

    private suspend fun share(context: Context, files: List<File>, title: String) = withContext(Dispatchers.Main) {
        val authority = "${context.packageName}.files"
        val uris = ArrayList<Uri>(files.map { FileProvider.getUriForFile(context, authority, it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun saveToDownloads(context: Context, file: File, folder: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (file.extension == "csv") "text/csv" else "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$folder")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("система не дала создать файл в «Загрузках»")
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: error("не удалось открыть файл в «Загрузках»")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    private fun sizeText(files: List<File>): String {
        val mb = files.sumOf { it.length() } / 1_048_576.0
        return if (mb < 0.1) "меньше 0,1 МБ" else "%.1f МБ".format(Locale.forLanguageTag("ru"), mb)
    }
}
