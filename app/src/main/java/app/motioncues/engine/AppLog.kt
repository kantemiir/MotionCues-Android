package app.motioncues.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Plain-text event log in the app's files: starts, stops, errors and the reasons the
 * system gave for closing the app. Kantemir exports it from the «Записи» screen.
 */
object AppLog {
    private const val MAX_BYTES = 2L * 1024 * 1024
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "app-log").apply { isDaemon = true } }
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var file: File? = null

    val current: File? get() = file
    fun previous(context: Context): File = File(context.filesDir, "events.1.log")

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "events.log")
        installCrashHandler()
        i("PROCESS", "старт pid=${Process.myPid()}, версия ${appVersion(context)}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        logExitReasons(context)
        val prefs = context.getSharedPreferences("motioncues_log", Context.MODE_PRIVATE)
        if (prefs.getBoolean("dots_expected_running", false)) {
            w("PROCESS", "точки были включены, но приложение завершилось без остановки — вероятно, его закрыла система")
            prefs.edit().putBoolean("dots_expected_running", false).apply()
        }
    }

    /** Remembers that the dots should be running, so the next process start can tell a system kill from a normal stop. */
    fun setDotsExpected(context: Context, running: Boolean) {
        context.getSharedPreferences("motioncues_log", Context.MODE_PRIVATE).edit()
            .putBoolean("dots_expected_running", running).apply()
    }

    fun i(tag: String, message: String) = write("I", tag, message)
    fun w(tag: String, message: String) = write("W", tag, message)

    fun e(tag: String, message: String, t: Throwable? = null) =
        write("E", tag, if (t == null) message else "$message\n${stackTrace(t)}")

    private fun write(level: String, tag: String, message: String) {
        val f = file ?: return
        val now = System.currentTimeMillis()
        // SimpleDateFormat is not thread-safe: format only on the single log thread.
        executor.execute { append(f, "${timeFormat.format(Date(now))} $level $tag $message\n") }
    }

    private fun append(f: File, line: String) {
        runCatching {
            if (f.length() > MAX_BYTES) {
                val old = File(f.parentFile, "events.1.log")
                old.delete()
                f.renameTo(old)
            }
            f.appendText(line)
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val f = file
            if (f != null) {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                append(f, "$stamp E CRASH поток ${thread.name}\n${stackTrace(throwable)}\n")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun logExitReasons(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences("motioncues_log", Context.MODE_PRIVATE)
        val seen = prefs.getLong("last_exit_ts", 0L)
        val infos = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 10) }.getOrNull() ?: return
        var newest = seen
        for (info in infos.sortedBy { it.timestamp }) {
            if (info.timestamp <= seen) continue
            newest = maxOf(newest, info.timestamp)
            val description = info.description?.let { ", «$it»" } ?: ""
            val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(info.timestamp))
            i(
                "EXIT",
                "прошлый процесс завершён $whenText: ${reasonName(info.reason)}$description, " +
                    "важность ${info.importance}, статус ${info.status}",
            )
        }
        if (newest > seen) prefs.edit().putLong("last_exit_ts", newest).apply()
    }

    fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "приложение завершилось само"
        ApplicationExitInfo.REASON_SIGNALED -> "убито сигналом (часто — нехватка памяти)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "нехватка памяти"
        ApplicationExitInfo.REASON_CRASH -> "сбой приложения"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "сбой в нативном коде"
        ApplicationExitInfo.REASON_ANR -> "приложение не отвечало (ANR)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "ошибка запуска"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "изменились разрешения"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "слишком большой расход ресурсов"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "закрыто пользователем"
        ApplicationExitInfo.REASON_USER_STOPPED -> "остановлено пользователем"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "завершилась зависимость"
        ApplicationExitInfo.REASON_OTHER -> "другая причина системы"
        ApplicationExitInfo.REASON_FREEZER -> "заморожено системой"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "изменилось состояние пакета"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "приложение обновлено"
        else -> "код $reason"
    }

    private fun appVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

    private fun stackTrace(t: Throwable): String = StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString()
}
