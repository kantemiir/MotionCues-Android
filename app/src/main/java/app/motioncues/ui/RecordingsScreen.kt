package app.motioncues.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.engine.Exporter
import app.motioncues.engine.Player
import app.motioncues.engine.Recorder
import app.motioncues.engine.RecordingInfo
import app.motioncues.engine.Recordings
import app.motioncues.ui.theme.Mc
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RuLocale: Locale = Locale.forLanguageTag("ru")
private val Speeds = listOf(1, 2, 4)

private const val KEY_LOG_SHARE = "log:share"
private const val KEY_LOG_SAVE = "log:save"

private fun formatClock(seconds: Double): String {
    val total = if (seconds.isFinite() && seconds > 0.0) seconds.roundToInt() else 0
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}

private fun formatSize(bytes: Long): String =
    String.format(RuLocale, "%.1f", bytes / 1048576.0) + " МБ"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder by Recorder.state.collectAsState()
    val player by Player.state.collectAsState()

    var reloadKey by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<RecordingInfo>>(emptyList()) }
    var speedIndex by rememberSaveable { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<RecordingInfo?>(null) }

    LaunchedEffect(reloadKey, recorder.recording) {
        items = withContext(Dispatchers.IO) { Recordings.list(context) }
        loaded = true
    }

    fun runExport(key: String, block: suspend () -> String) {
        if (busy != null) return
        busy = key
        scope.launch {
            try {
                message = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не удалось выполнить действие: ${e.message ?: "неизвестная ошибка"}"
            } finally {
                busy = null
            }
        }
    }

    ScreenFrame(title = "ЗАПИСИ", onBack = onBack) {
        if (player.playing) {
            Panel(Modifier.fillMaxWidth(), borderColor = Mc.Amber) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapsText("ВОСПРОИЗВЕДЕНИЕ", color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true)
                    Text(player.name ?: "", color = Mc.Text, fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CapsText(
                            "${formatClock(player.positionSeconds)} / ${formatClock(player.durationSeconds)}",
                            color = Mc.Text2,
                            size = 14.sp,
                            spacing = 0.1.em,
                        )
                        CapsText("×${player.speed}", color = Mc.AmberLight, size = 14.sp, spacing = 0.1.em, bold = true)
                    }
                    AmberButton("ОСТАНОВИТЬ", filled = false, onClick = { Player.stop() })
                }
            }
        }
        val playerError = player.error
        if (playerError != null) {
            Text(playerError, color = Mc.AmberLight, fontSize = 14.sp, lineHeight = 20.sp)
        }

        if (recorder.recording) {
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    "Идёт запись — воспроизведение и удаление недоступны до её конца",
                    color = Mc.Text2,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        Text(
            "Записи поездок для подбора фильтров. «Выгрузить» готовит файлы для чата: датчики 25 раз в секунду, GPS и метки.",
            color = Mc.Text2,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )

        Segmented(
            options = Speeds.map { "×$it" },
            selected = speedIndex,
            onSelect = { speedIndex = it },
        )

        val shownMessage = message
        if (shownMessage != null) {
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    shownMessage,
                    color = Mc.Text2,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        if (loaded && items.isEmpty()) {
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    "Записей пока нет. Начните запись на главном экране кнопкой «Записать поездку».",
                    color = Mc.Text2,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        items.forEach { info ->
            val key = "rec:${info.file.absolutePath}"
            val isBusy = busy == key
            val isPlayingThis = player.playing && player.name == info.name
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(info.name, color = Mc.Text, fontSize = 16.sp)
                    CapsText(
                        listOf(
                            formatClock(info.durationSeconds),
                            formatSize(info.sizeBytes),
                            "GPS: ${info.gpsFixes}",
                            "МЕТОК: ${info.marks}",
                        ).joinToString(" · "),
                        color = Mc.Text3,
                        size = 12.sp,
                        spacing = 0.12.em,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SmallButton("▶ ИГРАТЬ", filled = true, enabled = !recorder.recording) {
                            Player.play(context, info, Speeds[speedIndex])
                        }
                        SmallButton(if (isBusy) "…" else "ВЫГРУЗИТЬ", filled = false) {
                            runExport(key) { Exporter.shareRecording(context, info) }
                        }
                        SmallButton(if (isBusy) "…" else "В ЗАГРУЗКИ", filled = false) {
                            runExport(key) { Exporter.saveRecordingToDownloads(context, info) }
                        }
                        SmallButton(
                            "УДАЛИТЬ",
                            filled = false,
                            enabled = !recorder.recording && !isPlayingThis,
                            textColor = Mc.AmberLight,
                        ) {
                            pendingDelete = info
                        }
                    }
                }
            }
        }

        Column(Modifier.padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CapsText("ЖУРНАЛ СОБЫТИЙ", color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true)
            Text(
                "Что делало приложение: включения, остановки, ошибки и причины, по которым система его закрывала.",
                color = Mc.Text3,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (busy == KEY_LOG_SHARE) "…" else "ВЫГРУЗИТЬ ЖУРНАЛ", filled = true) {
                    runExport(KEY_LOG_SHARE) { Exporter.shareLog(context) }
                }
                SmallButton(if (busy == KEY_LOG_SAVE) "…" else "В ЗАГРУЗКИ", filled = false) {
                    runExport(KEY_LOG_SAVE) { Exporter.saveLogToDownloads(context) }
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = Mc.Panel,
            titleContentColor = Mc.Text,
            textContentColor = Mc.Text2,
            title = { Text("Удалить запись?") },
            text = { Text("«${toDelete.name}» удалится с телефона без возможности восстановления.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        withContext(Dispatchers.IO) { Recordings.delete(context, toDelete) }
                        reloadKey++
                    }
                }) { Text("Удалить", color = Mc.AmberLight) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Отмена", color = Mc.Text2) }
            },
        )
    }
}

@Composable
private fun SmallButton(
    text: String,
    filled: Boolean,
    enabled: Boolean = true,
    textColor: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    var m = Modifier
        .height(40.dp)
        .clip(shape)
    m = when {
        !enabled -> m.background(Mc.Line)
        filled -> m.background(Mc.Amber)
        else -> m.border(1.dp, Mc.Line, shape)
    }
    val color = when {
        !enabled -> Mc.Text4
        filled -> Mc.AmberInk
        else -> textColor ?: Mc.Text
    }
    Box(
        m
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        CapsText(text, color = color, size = 13.sp, spacing = 0.14.em, bold = true)
    }
}
