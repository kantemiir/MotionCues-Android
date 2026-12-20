package app.motioncues.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import app.motioncues.core.TraceBuffer
import app.motioncues.core.Tuning
import app.motioncues.engine.BatteryMeter
import app.motioncues.engine.DebugStats
import app.motioncues.core.LiftDetector
import app.motioncues.engine.ModuleEngine
import app.motioncues.engine.MotionEngine
import app.motioncues.engine.TonePlayer
import app.motioncues.engine.Player
import app.motioncues.engine.TripManager
import app.motioncues.engine.VehicleDetector
import app.motioncues.settings.SettingsRepository
import kotlin.math.roundToInt
import app.motioncues.ui.theme.CondensedBold
import app.motioncues.ui.theme.Mc
import kotlinx.coroutines.delay
import java.util.Locale

private val RU: Locale = Locale.forLanguageTag("ru")
private fun f(v: Double, digits: Int = 1): String = String.format(RU, "%.${digits}f", v)

@Composable
fun DebugScreen(running: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            tick++
        }
    }
    check(tick >= 0) // reading tick makes this screen refresh four times a second

    val secs = DebugStats.secondsSinceReset()
    val frames = DebugStats.frames
    val missedPct = if (frames > 0) DebugStats.missedFrames * 100.0 / frames else 0.0
    val p = MotionEngine.processor

    val battery = BatteryMeter.read(context)

    val player by Player.state.collectAsState()
    val tuning by SettingsRepository.tuning.collectAsState()

    ScreenFrame(title = "ОТЛАДКА", onBack = onBack) {
        Text(
            when {
                player.playing -> "Идёт воспроизведение записи «${player.name}» ×${player.speed}: графики и точки показывают её, а не живые датчики."
                running -> "Живые цифры, пока идёт поездка. Под названием — цель из ТЗ."
                else -> "Поездки нет. Ниже — цифры последнего сеанса."
            },
            color = if (player.playing) Mc.AmberLight else Mc.Text2, fontSize = 14.sp, lineHeight = 20.sp,
        )

        TraceChart(
            buffer = p.trace,
            series = listOf(
                TraceSeries(TraceBuffer.CH_RAW_LON, Mc.Steel.copy(alpha = 0.55f), "СЫРОЕ", 1f),
                TraceSeries(TraceBuffer.CH_LON, Mc.Amber, "ФИЛЬТР", 2f),
            ),
            rangeAbs = 4f, unit = "м/с²", title = "ПРОДОЛЬНОЕ", live = running,
        )
        TraceChart(
            buffer = p.trace,
            series = listOf(
                TraceSeries(TraceBuffer.CH_RAW_LAT, Mc.Steel.copy(alpha = 0.55f), "СЫРОЕ", 1f),
                TraceSeries(TraceBuffer.CH_LAT, Mc.Amber, "ФИЛЬТР", 2f),
            ),
            rangeAbs = 4f, unit = "м/с²", title = "БОКОВОЕ", live = running,
        )
        TraceChart(
            buffer = p.trace,
            series = listOf(TraceSeries(TraceBuffer.CH_YAW, Mc.Amber, "ВЛЕВО +", 2f)),
            rangeAbs = 0.5f, unit = "рад/с", title = "ПОВОРОТ", live = running,
        )
        TraceChart(
            buffer = p.trace,
            series = listOf(
                TraceSeries(TraceBuffer.CH_DOT_X, Mc.Steel, "ВБОК", 1.6f),
                TraceSeries(TraceBuffer.CH_DOT_Y, Mc.Amber, "ВВЕРХ-ВНИЗ", 2f),
            ),
            rangeAbs = 100f, unit = "dp/с", title = "СКОРОСТЬ ТОЧЕК", live = running,
        )
        Text(
            "Сырое — ускорение машины до фильтров, фильтр — то, что двигает точки. Точки едут вниз при разгоне, вверх при торможении, вбок в поворотах и стоят на ровной дороге.",
            color = Mc.Text4, fontSize = 12.sp, lineHeight = 16.sp,
        )
        Section("КАДРЫ И ЭКОНОМИЯ") {
            val idleNow = if (DebugStats.overlayIdle && running) 1 else 0
            val idlePct = (DebugStats.idleNanos / 1e9 / secs * 100).coerceIn(0.0, 100.0)
            Line(
                "Перерисовка точек",
                if (idleNow == 1) "спит" else "${f(DebugStats.drawHz.toDouble(), 0)} в с",
                "30 при медленном движении, 60 при среднем; спит, пока точки стоят",
            )
            Line("Спала за время счётчиков", "${f(idlePct, 0)} %", "чем больше, тем холоднее телефон")
            Line(
                "Частота экрана",
                "${f(DebugStats.displayHz.toDouble(), 0)} Гц${if (DebugStats.highRefresh) ", просим максимум" else ""}",
                "максимум только при быстром движении точек",
            )
            Line("Пропущено кадров", "${f(missedPct, 2)} %", "меньше 1%")
            Line("Возраст данных в кадре", "${f(DebugStats.sampleAgeMs.toDouble())} мс", "без задержки")
        }
        Section("ДАТЧИКИ") {
            Line("Акселерометр", "${f(DebugStats.accelEvents / secs, 0)} Гц", "100 Гц, пакетами")
            Line("Гироскоп", "${f(DebugStats.gyroEvents / secs, 0)} Гц", "100 Гц, пакетами")
            Line(
                "Линейное ускорение и гравитация Android",
                if (DebugStats.linearEvents == 0L) "выкл" else "${f(DebugStats.linearEvents / secs, 0)} Гц",
                "только во время записи",
            )
        }
        Section("СКОРОСТЬ") {
            val sp = MotionEngine.speed
            Line("Скорость машины", if (sp.available) "${f(sp.speedMs * 3.6, 0)} км/ч" else "—", "по GPS, только во время записи")
        }
        Section("СИГНАЛ") {
            Line("Продольное", "${f(p.lon.toDouble(), 2)} м/с²", "+ разгон")
            Line("Боковое", "${f(p.lat.toDouble(), 2)} м/с²", "+ вправо")
            Line("Доверие к сигналу", "${f(p.handGate * 100.0, 0)} %", "падает, если вертеть телефон")
            Line("Видимость точек", "${f(DebugStats.dotsAlpha * 100.0, 0)} %", "")
        }
        Section("ПОЕЗДКА И АВТОЗАПУСК") {
            val trip by TripManager.state.collectAsState()
            val auto by VehicleDetector.status.collectAsState()
            Line(
                "Распознавание «в машине»",
                when (auto) {
                    VehicleDetector.Status.ON -> "работает"
                    VehicleDetector.Status.STARTING -> "включается"
                    VehicleDetector.Status.NO_PERMISSION -> "нет разрешения"
                    VehicleDetector.Status.FAILED -> "ошибка"
                    VehicleDetector.Status.OFF -> "выключено"
                },
                "работает",
            )
            Line(
                "Поездка",
                if (trip.active) "идёт${if (trip.auto) ", авто" else ""}, доза ${f(trip.msdv, 2)}" else "нет",
                "доза растёт в манёврах 0,1–0,5 Гц",
            )
            Text(
                "Проверка без машины: «В машине» делает то же, что сигнал распознавания, «Вышел» — выключает точки, если их включил автозапуск.",
                color = Mc.Text3, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AmberButton("В МАШИНЕ", filled = false, onClick = { VehicleDetector.onTransition(context, true, "отладка") }, modifier = Modifier.weight(1f))
                AmberButton("ВЫШЕЛ", filled = false, onClick = { VehicleDetector.onTransition(context, false, "отладка") }, modifier = Modifier.weight(1f))
            }
        }
        ModulesSection()
        TuningSection(tuning)
        Section("ОКНО") {
            Line("Прозрачность окна", "${f(DebugStats.windowAlpha * 100.0, 0)} %", "≤ ${f(DebugStats.maxObscuring * 100.0, 0)} % для касаний")
        }
        Section("БАТАРЕЯ") {
            when {
                battery == null ->
                    Line("Расход телефона", "—", "включите точки и подождите ${BatteryMeter.PRECISE_MIN_MINUTES} мин")
                battery.charging ->
                    Line("Расход телефона", "на зарядке", "отключите зарядку и сбросьте счётчики")
                battery.pctPerHour == null ->
                    Line("Расход телефона", "копим данные", "нужно не меньше ${battery.minMinutes} мин")
                else ->
                    Line("Расход телефона", "${f(battery.pctPerHour)} %/ч", "цель: до 5% в час")
            }
            if (battery != null) {
                Line(
                    if (battery.live) "Замер идёт" else "Последний сеанс",
                    "${f(battery.minutes, 0)} мин",
                    if (battery.precise) "по счётчику заряда" else "по процентам — грубо",
                )
            }
            Text(
                "Это расход всего телефона вместе с экраном. Долю самого MotionCues HyperOS показывает в «Настройки → Батарея».",
                color = Mc.Text4,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        AmberButton(
            "СБРОСИТЬ СЧЁТЧИКИ",
            filled = false,
            onClick = {
                DebugStats.resetCounters()
                if (running) BatteryMeter.beginSession(context)
            },
        )
    }
}

@Composable
private fun ModulesSection() {
    val context = LocalContext.current
    val dots by SettingsRepository.dots.collectAsState()
    val status by ModuleEngine.status.collectAsState()
    val playing by TonePlayer.playing.collectAsState()
    var elevation by remember { mutableStateOf<Double?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val g = FloatArray(3)
        while (true) {
            MotionEngine.processor.gravityVector(g)
            elevation = LiftDetector.elevationDeg(g[0].toDouble(), g[1].toDouble(), g[2].toDouble())
            delay(500)
        }
    }
    Section("МОДУЛИ") {
        Line("Наклон экрана", elevation?.let { "${it.roundToInt()}°" } ?: "—", "")
        Line("Событий модулей в поездке", "${status.events}", "")
        McSwitchRow(
            title = "Дыхание — вибрацией",
            subtitle = "Вместо свечения края экрана: вибрация нарастает на вдох и спадает на выдох",
            checked = dots.breathVibration,
            onChange = { v -> SettingsRepository.update { it.copy(breathVibration = v) } },
        )
        AmberButton(
            if (playing) "СТОП ТОН" else "ПРОВЕРИТЬ ТОН 100 ГЦ",
            filled = false,
            onClick = { if (playing) TonePlayer.stop(context) else confirm = true },
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            text = {
                Text("60 секунд ровного низкого гула в обоих наушниках. Убавьте громкость и проверьте аудиовыход. Если неприятно — снимите наушники или нажмите «Стоп».")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    if (!TonePlayer.headphones(context)) {
                        Toast.makeText(context, "Подключите наушники — тон играет только в них", Toast.LENGTH_LONG).show()
                    } else {
                        TonePlayer.play(context)
                    }
                }) { Text("Включить") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
        )
    }
}

/** Sliders for the filters and the spring. Changes apply at once, also to a recording being played back. */
@Composable
private fun TuningSection(t: Tuning) {
    val d = Tuning.DEFAULT
    Section("ДЛЯ РАЗРАБОТЧИКА: ФИЛЬТРЫ") {
        Text(
            "Трогать не нужно: значения подобраны по исследованиям и вашим записям. Меняется сразу, в том числе при воспроизведении.",
            color = Mc.Text3, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        val dots by SettingsRepository.dots.collectAsState()
        McSwitchRow(
            title = "Инверсия сдвига",
            subtitle = "Только если в машине сдвиг точек покажется «наоборот»",
            checked = dots.invert,
            onChange = { v -> SettingsRepository.update { it.copy(invert = v) } },
        )
        McSwitchRow(
            title = "Своя гравитация (гироскоп)",
            subtitle = "Держит затяжной разгон и торможение. Датчик Android теряет их за 1–2 с",
            checked = t.ownGravity,
            onChange = { v ->
                SettingsRepository.updateTuning { it.copy(ownGravity = v) }
                MotionEngine.refreshSensors()
            },
        )
        if (t.ownGravity) {
            TuneSlider("Подстройка гравитации", "${f(t.gravityTauS, 0)} с", t.gravityTauS, Tuning.GRAVITY_TAU_RANGE, 1.0, "больше — дольше держит манёвр, но медленнее забывает наклон") { v ->
                SettingsRepository.updateTuning { it.copy(gravityTauS = v) }
            }
        }
        TuneSlider("Срез от тряски руки", "${f(t.lowPassHz)} Гц", t.lowPassHz, Tuning.LOW_PASS_RANGE, 0.1, "ниже — плавнее, но позже; ТЗ: 1–2 Гц") { v ->
            SettingsRepository.updateTuning { it.copy(lowPassHz = v) }
        }
        TuneSlider("Срез от дрейфа", "${f(t.highPassHz, 2)} Гц", t.highPassHz, Tuning.HIGH_PASS_RANGE, 0.01, "выше — быстрее забывает долгий разгон; ТЗ: ≈ 0,03") { v ->
            SettingsRepository.updateTuning { it.copy(highPassHz = v) }
        }
        TuneSlider("Затухание поля", "${f(t.fieldDamping)} 1/с", t.fieldDamping, Tuning.DAMPING_RANGE, 0.1, "выше — точки быстрее останавливаются после манёвра") { v ->
            SettingsRepository.updateTuning { it.copy(fieldDamping = v) }
        }
        TuneSlider("Мёртвая зона", "${f(t.deadZoneMs2, 2)} м/с²", t.deadZoneMs2, Tuning.DEAD_ZONE_RANGE, 0.05, "слабее этого — шум, точки стоят") { v ->
            SettingsRepository.updateTuning { it.copy(deadZoneMs2 = v) }
        }
        TuneSlider("Подавление руки с", "${f(t.handGateRadS)} рад/с", t.handGateRadS, Tuning.HAND_GATE_RANGE, 0.1, "вращение телефона, с которого сигнал глушится") { v ->
            SettingsRepository.updateTuning { it.copy(handGateRadS = v) }
        }
        if (t != d) {
            AmberButton(
                "ВЕРНУТЬ СТАРТОВЫЕ",
                filled = false,
                onClick = { SettingsRepository.updateTuning { d } },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun TuneSlider(
    label: String,
    valueText: String,
    value: Double,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    note: String,
    onChange: (Double) -> Unit,
) {
    val steps = (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0)
    McSlider(
        label = label,
        valueText = valueText,
        value = value.toFloat(),
        range = range.start.toFloat()..range.endInclusive.toFloat(),
        steps = steps,
        onChange = { v ->
            val snapped = range.start + ((v - range.start) / step).roundToInt() * step
            onChange(snapped.coerceIn(range.start, range.endInclusive))
        },
        note = note,
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CapsText(title, color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true, modifier = Modifier.padding(bottom = 4.dp))
            content()
        }
    }
}

/** Name on the left with the target in small type under it, value on the right. */
@Composable
private fun Line(name: String, value: String, goal: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = Mc.Text, fontSize = 15.sp, lineHeight = 19.sp)
            if (goal.isNotEmpty()) {
                Text(goal, color = Mc.Text4, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.01.em)
            }
        }
        Text(
            value,
            color = Mc.Text,
            fontSize = 17.sp,
            fontFamily = CondensedBold,
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
