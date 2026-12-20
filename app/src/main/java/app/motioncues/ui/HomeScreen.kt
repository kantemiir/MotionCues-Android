package app.motioncues.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.heightIn
import app.motioncues.core.PeripheryLattice
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.BuildConfig
import app.motioncues.BuildInfo
import app.motioncues.R
import app.motioncues.core.Module
import app.motioncues.core.RecordFormat
import app.motioncues.engine.MotionEngine
import app.motioncues.engine.ModuleEngine
import app.motioncues.engine.RecorderState
import app.motioncues.engine.TripState
import app.motioncues.engine.VehicleDetector
import app.motioncues.settings.CueParams
import app.motioncues.settings.CueStrength
import app.motioncues.settings.CustomCues
import app.motioncues.settings.DotSettings
import app.motioncues.settings.OverlayStyle
import app.motioncues.ui.theme.Condensed
import app.motioncues.ui.theme.Mc
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun HomeScreen(
    running: Boolean,
    overlayGranted: Boolean,
    missingPermissions: Int,
    settings: DotSettings,
    trip: TripState,
    autoStatus: VehicleDetector.Status,
    autoSuppressed: Boolean,
    onUpdate: ((DotSettings) -> DotSettings) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAutoStart: (Boolean) -> Unit,
    onGrantActivity: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenHelpers: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenRecordings: () -> Unit,
    recorder: RecorderState,
    playing: Boolean,
    onRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onMark: (Int) -> Unit,
) {
    ScreenFrame(title = null, onBack = null) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CapsText(stringResource(R.string.home_title), color = Mc.Text2, size = 15.sp, spacing = 0.32.em, bold = true, modifier = Modifier.weight(1f))
            StatusPill(running)
        }

        when {
            running -> AmberButton(stringResource(R.string.home_btn_stop), filled = false, onClick = onStop)
            !overlayGranted -> AmberButton(stringResource(R.string.home_btn_grant), filled = true, onClick = onOpenPermissions)
            else -> AmberButton(stringResource(R.string.home_btn_start), filled = true, onClick = onStart)
        }
        if (!running && settings.autoStart && autoSuppressed) {
            Text(
                stringResource(R.string.home_suppressed_hint),
                color = Mc.Text3, fontSize = 13.sp, lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (running) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                GMeter(running = true, modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().height(248.dp))
            }
            ManeuverLabel(true)
            StatsStrip(settings, true)
        }
        if (trip.active) TripBlock(trip)

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CapsText(stringResource(R.string.home_section_strength), color = Mc.Text3, size = 11.sp, spacing = 0.18.em)
            val titles = CueStrength.entries.map { strengthTitle(it) }
            Segmented(
                options = titles,
                selected = settings.strength.ordinal,
                onSelect = { i -> onUpdate { it.copy(strength = CueStrength.entries[i]) } },
            )
        }
        if (settings.strength == CueStrength.CUSTOM) CustomSliders(settings.custom, onUpdate)

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CapsText(stringResource(R.string.home_section_look), color = Mc.Text3, size = 11.sp, spacing = 0.18.em)
            val looks = OverlayStyle.entries.map { lookTitle(it) }
            Segmented(
                options = looks,
                selected = settings.style.ordinal,
                onSelect = { i -> onUpdate { it.copy(style = OverlayStyle.entries[i]) } },
            )
        }
        if (!running) LookPreview(settings.style, settings.cue)

        AutoStartRow(settings.autoStart, autoStatus, onAutoStart, onGrantActivity)

        if (BuildConfig.DEBUG) RecordBlock(recorder, playing, onRecord, onStopRecord, onMark)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NavTile(stringResource(R.string.home_tile_helpers), IconKind.HELPERS, 0, onOpenHelpers, Modifier.weight(1f))
            NavTile(stringResource(R.string.home_tile_lab), IconKind.LAB, 0, onOpenLab, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NavTile(stringResource(R.string.home_tile_permissions), IconKind.SHIELD, missingPermissions, onOpenPermissions, Modifier.weight(1f))
            NavTile(stringResource(R.string.home_tile_about), IconKind.INFO, 0, onOpenAbout, Modifier.weight(1f))
        }
        if (BuildConfig.DEBUG) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NavTile(stringResource(R.string.home_tile_recordings), IconKind.REC, 0, onOpenRecordings, Modifier.weight(1f))
                NavTile(stringResource(R.string.home_tile_debug), IconKind.PULSE, 0, onOpenDebug, Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(8.dp))
        CapsText(
            BuildInfo.VERSION_LABEL.uppercase(),
            color = Mc.Text4,
            size = 11.sp,
            spacing = 0.16.em,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun strengthTitle(s: CueStrength): String = stringResource(
    when (s) {
        CueStrength.QUIET -> R.string.home_strength_quiet
        CueStrength.NORMAL -> R.string.home_strength_normal
        CueStrength.STRONG -> R.string.home_strength_strong
        CueStrength.CUSTOM -> R.string.home_strength_custom
    },
)

@Composable
private fun lookTitle(s: OverlayStyle): String = stringResource(
    when (s) {
        OverlayStyle.DOTS -> R.string.home_look_dots
        OverlayStyle.HORIZON -> R.string.home_look_horizon
        OverlayStyle.MARKING -> R.string.home_look_marking
    },
)

@Composable
private fun StatusPill(running: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (running) Mc.AmberDeep else Mc.Panel)
            .border(1.dp, if (running) Mc.AmberEdge else Mc.Line, shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (running) Mc.Amber else Mc.Text4),
        )
        CapsText(
            stringResource(if (running) R.string.home_status_on else R.string.home_status_off),
            color = if (running) Mc.AmberLight else Mc.Text3,
            size = 13.sp,
            spacing = 0.14.em,
            bold = true,
        )
    }
}

private fun app.motioncues.core.MotionProcessor.displayGate(): Float =
    if (app.motioncues.engine.Player.isPlaying || fresh(android.os.SystemClock.elapsedRealtimeNanos())) handGate else 0f

/** Instrument-style force meter. The puck shows where the body is pulled right now. */
@Composable
fun GMeter(running: Boolean, modifier: Modifier = Modifier) {
    var pull by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(running) {
        if (!running) {
            pull = Offset.Zero
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { }
            val p = MotionEngine.processor
            val g = p.displayGate()
            pull = Offset(-p.lat * g, p.lon * g)
        }
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Mc.Text4, fontSize = 10.sp, fontFamily = Condensed, letterSpacing = 0.1.em)
    val half = stringResource(R.string.home_gauge_half)
    val quarter = stringResource(R.string.home_gauge_quarter)
    val desc = stringResource(R.string.home_gauge_desc)

    Canvas(modifier.semantics { contentDescription = desc }) {
        val s = size.minDimension
        val c = center
        val k = s / 320f

        drawCircle(Mc.Ring, radius = 156f * k, center = c, style = Stroke(1f * k))
        for (i in 0 until 72) {
            val major = i % 9 == 0
            val a = (i * 5f - 90f) * (PI.toFloat() / 180f)
            val r0 = (if (major) 134.5f else 137.5f) * k
            val r1 = (if (major) 149.5f else 146.5f) * k
            val dx = cos(a)
            val dy = sin(a)
            drawLine(
                color = if (major) Mc.Text2 else Mc.Tick,
                start = Offset(c.x + dx * r0, c.y + dy * r0),
                end = Offset(c.x + dx * r1, c.y + dy * r1),
                strokeWidth = (if (major) 2.4f else 1.2f) * k,
            )
        }
        drawCircle(Mc.LineSoft, radius = 100f * k, center = c, style = Stroke(1f * k))
        drawCircle(Mc.LineSoft, radius = 50f * k, center = c, style = Stroke(1f * k))
        drawLine(Mc.Grid, Offset(c.x, c.y - 130f * k), Offset(c.x, c.y + 130f * k), strokeWidth = 1f * k)
        drawLine(Mc.Grid, Offset(c.x - 130f * k, c.y), Offset(c.x + 130f * k, c.y), strokeWidth = 1f * k)
        drawText(measurer, half, Offset(c.x + 5f * k, c.y - 98f * k), labelStyle)
        drawText(measurer, quarter, Offset(c.x + 5f * k, c.y - 48f * k), labelStyle)

        // 100 units of radius = 0.5 g = 4.9 m/s².
        val scale = 100f * k / 4.9f
        var px = pull.x * scale
        var py = pull.y * scale
        val r = sqrt(px * px + py * py)
        val maxR = 128f * k
        if (r > maxR) { px *= maxR / r; py *= maxR / r }
        val pc = Offset(c.x + px, c.y + py)
        if (running) {
            drawCircle(Mc.Amber.copy(alpha = 0.10f), radius = 22f * k, center = pc)
            drawCircle(Mc.Amber, radius = 9f * k, center = pc)
            drawCircle(Color(0xFF2A1A00), radius = 3f * k, center = pc)
        } else {
            drawCircle(Mc.Text4, radius = 7f * k, center = c, style = Stroke(1.5f * k))
        }
    }
}

private const val MANEUVER_OFF = 0
private const val MANEUVER_BRAKE = 1
private const val MANEUVER_ACCEL = 2
private const val MANEUVER_LEFT = 3
private const val MANEUVER_RIGHT = 4
private const val MANEUVER_STEADY = 5

@Composable
private fun ManeuverLabel(running: Boolean) {
    var kind by remember { mutableIntStateOf(MANEUVER_OFF) }
    LaunchedEffect(running) {
        if (!running) {
            kind = MANEUVER_OFF
            return@LaunchedEffect
        }
        while (true) {
            val p = MotionEngine.processor
            val lon = p.lon * p.displayGate()
            val lat = p.lat * p.displayGate()
            kind = when {
                abs(lon) >= abs(lat) && abs(lon) > 0.8f -> if (lon < 0f) MANEUVER_BRAKE else MANEUVER_ACCEL
                abs(lat) > 0.8f -> if (lat < 0f) MANEUVER_LEFT else MANEUVER_RIGHT
                else -> MANEUVER_STEADY
            }
            delay(150)
        }
    }
    CapsText(
        stringResource(
            when (kind) {
                MANEUVER_BRAKE -> R.string.home_maneuver_brake
                MANEUVER_ACCEL -> R.string.home_maneuver_accel
                MANEUVER_LEFT -> R.string.home_maneuver_left
                MANEUVER_RIGHT -> R.string.home_maneuver_right
                MANEUVER_STEADY -> R.string.home_maneuver_steady
                else -> R.string.home_maneuver_off
            },
        ),
        color = if (running) Mc.AmberLight else Mc.Text4,
        size = 14.sp,
        spacing = 0.2.em,
        bold = true,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Live readouts like an instrument cluster: longitudinal force, turn rate, and the chosen strength. */
@Composable
private fun StatsStrip(s: DotSettings, running: Boolean) {
    var lonText by remember { mutableStateOf("—") }
    var turnText by remember { mutableStateOf("—") }
    LaunchedEffect(running) {
        if (!running) {
            lonText = "—"
            turnText = "—"
            return@LaunchedEffect
        }
        val loc = Locale.getDefault()
        while (true) {
            val p = MotionEngine.processor
            lonText = String.format(loc, "%+.1f", p.lon * p.displayGate())
            turnText = Math.round(Math.toDegrees((p.yaw * p.displayGate()).toDouble())).toString()
            delay(200)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val w = 1.dp.toPx()
                drawRect(Mc.LineSoft, Offset.Zero, Size(size.width, w))
                drawRect(Mc.LineSoft, Offset(0f, size.height - w), Size(size.width, w))
            },
    ) {
        StatCell(stringResource(R.string.home_stat_forward), lonText, Modifier.weight(1f), divider = false)
        StatCell(stringResource(R.string.home_stat_turn), turnText, Modifier.weight(1f), divider = true)
        StatCell(stringResource(R.string.home_stat_strength), strengthTitle(s.strength), Modifier.weight(1f), divider = true)
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier, divider: Boolean) {
    Column(
        modifier
            .drawBehind {
                if (divider) drawRect(Mc.LineSoft, Offset.Zero, Size(1.dp.toPx(), size.height))
            }
            .padding(start = if (divider) 14.dp else 0.dp, top = 12.dp, bottom = 12.dp),
    ) {
        CapsText(label, color = Mc.Text3, size = 11.sp, spacing = 0.18.em)
        CapsText(value, color = Mc.Text, size = 24.sp, spacing = 0.02.em, bold = true)
    }
}

/** The trip in progress: duration, shakiness so far and the helpers that are on. */
@Composable
private fun TripBlock(trip: TripState) {
    val context = LocalContext.current
    var minutes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(trip.startMs) {
        while (true) {
            minutes = ((System.currentTimeMillis() - trip.startMs) / 60_000L).coerceAtLeast(0L)
            delay(15_000)
        }
    }
    val shaky = String.format(LocalConfiguration.current.locales[0], "%.2f", trip.msdv)
    val status by ModuleEngine.status.collectAsState()
    val breathing = Module.BREATHING in status.modules
    val audio = Module.AUDIO_TASK in status.modules
    Panel(Modifier.fillMaxWidth(), borderColor = Mc.AmberEdge) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CapsText(
                stringResource(if (trip.auto) R.string.home_trip_auto else R.string.home_trip),
                color = Mc.AmberLight, size = 14.sp, spacing = 0.2.em, bold = true,
            )
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    CapsText(stringResource(R.string.home_trip_duration).uppercase(), color = Mc.Text3, size = 11.sp, spacing = 0.18.em)
                    CapsText(stringResource(R.string.home_trip_min_long, minutes.toInt()), color = Mc.Text, size = 24.sp, spacing = 0.02.em, bold = true)
                }
                Column(Modifier.weight(1f)) {
                    CapsText(stringResource(R.string.home_trip_shaky).uppercase(), color = Mc.Text3, size = 11.sp, spacing = 0.18.em)
                    CapsText(shaky, color = Mc.Text, size = 24.sp, spacing = 0.02.em, bold = true)
                }
            }
            if (breathing || audio) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (breathing) {
                        ManualButton(
                            stringResource(if (status.breathing) R.string.home_breathing_stop else R.string.home_breathing_start),
                            Modifier.weight(1f),
                        ) {
                            if (status.breathing) ModuleEngine.stopBreathing() else ModuleEngine.startBreathing(context)
                        }
                    }
                    if (audio) {
                        ManualButton(stringResource(R.string.home_audio_task), Modifier.weight(1f)) { ModuleEngine.openAudioTask(context) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .border(1.dp, Mc.Line, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Mc.Text, fontSize = 14.sp, maxLines = 1)
    }
}

/** Five sliders for the «Custom» strength. */
@Composable
private fun CustomSliders(c: CustomCues, onUpdate: ((DotSettings) -> DotSettings) -> Unit) {
    val loc = LocalConfiguration.current.locales[0]
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            McSlider(
                stringResource(R.string.home_custom_gain),
                stringResource(R.string.home_value_gain, c.gain.roundToInt()),
                c.gain.coerceIn(CustomCues.MIN_GAIN, CustomCues.MAX_GAIN),
                CustomCues.MIN_GAIN..CustomCues.MAX_GAIN, 0,
                { v -> onUpdate { it.copy(custom = it.custom.copy(gain = v)) } },
            )
            McSlider(
                stringResource(R.string.home_custom_size),
                stringResource(R.string.home_value_dp, c.dotSizeDp),
                c.dotSizeDp.coerceIn(CustomCues.MIN_SIZE, CustomCues.MAX_SIZE),
                CustomCues.MIN_SIZE..CustomCues.MAX_SIZE, 0,
                { v -> onUpdate { it.copy(custom = it.custom.copy(dotSizeDp = v)) } },
            )
            McSlider(
                stringResource(R.string.home_custom_opacity),
                stringResource(R.string.home_value_percent, (c.opacity * 100).roundToInt()),
                c.opacity.coerceIn(CustomCues.MIN_OPACITY, CueParams.MAX_WINDOW_ALPHA),
                CustomCues.MIN_OPACITY..CueParams.MAX_WINDOW_ALPHA, 0,
                { v -> onUpdate { it.copy(custom = it.custom.copy(opacity = v)) } },
            )
            McSlider(
                stringResource(R.string.home_custom_depth),
                stringResource(R.string.home_value_times, c.depth),
                c.depth.coerceIn(0f, CustomCues.MAX_DEPTH),
                0f..CustomCues.MAX_DEPTH, 0,
                { v -> onUpdate { it.copy(custom = it.custom.copy(depth = v)) } },
            )
            McSlider(
                stringResource(R.string.home_custom_trail),
                stringResource(R.string.home_value_times, c.trail),
                c.trail.coerceIn(0f, CustomCues.MAX_TRAIL),
                0f..CustomCues.MAX_TRAIL, 0,
                { v -> onUpdate { it.copy(custom = it.custom.copy(trail = v)) } },
            )
        }
    }
}

/** No simulated manoeuvres during a ride. Off-trip, animate once on request. */
@Composable
private fun LookPreview(style: OverlayStyle, cue: CueParams) {
    val progress = remember(style) { Animatable(0f) }
    var play by remember(style) { mutableIntStateOf(0) }
    LaunchedEffect(play, style) {
        if (play > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(4800, easing = LinearEasing))
        }
    }
    val dots = remember { FloatArray(PeripheryLattice.MAX_FLOATS) }
    val desc = stringResource(R.string.home_preview_desc)
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth()
            .height(132.dp)
            .clip(shape)
            .background(Mc.Black)
            .border(1.dp, Mc.Line, shape)
            .clickable(role = Role.Button, onClickLabel = desc) { play++ },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val phase = (progress.value * 4f).coerceAtMost(3.99999f)
            val k = phase.toInt()
            val u = phase - k
            when (style) {
                OverlayStyle.DOTS -> drawDotsDemo(k, u, cue, dots)
                OverlayStyle.HORIZON -> drawHorizonDemo(k, u)
                OverlayStyle.MARKING -> drawMarkingDemo(k, u)
            }
        }
        if (!progress.isRunning) Text(desc, color = Mc.AmberLight, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp))
    }
}

private fun bump(u: Float): Float = sin(PI.toFloat() * u.coerceIn(0f, 1f))

/** The demo's push in phase [k] (0 braking, 1 speeding up, 2 left turn, 3 right turn): longitudinal, lateral; signs as in CueField. */
private fun demoLon(k: Int): Float = when (k) { 0 -> -1f; 1 -> 1f; else -> 0f }
private fun demoLat(k: Int): Float = when (k) { 2 -> -1f; 3 -> 1f; else -> 0f }

/** Band and strokes of the preview, close to the overlay's at phone scale. */
private val DemoBand = 24.dp
private val DemoStroke = 2.4.dp

/** Dots on a lattice in the edge band, shifted along the motion with short fading trails — as DotsOverlayView. */
private fun DrawScope.drawDotsDemo(k: Int, u: Float, cue: CueParams, dots: FloatArray) {
    val scale = 0.68f
    val step = 22.dp.toPx() * scale
    val radius = cue.dotSizeDp.dp.toPx() * scale / 2
    val strength = (cue.accelGain / 60).toFloat()
    val speed = bump(u)
    val progress = (1f - cos(PI.toFloat() * u)) / 2f
    val dx = if (k < 2) 0f else if (k == 2) progress else 1f - progress
    val dy = if (k >= 2) 0f else if (k == 0) -progress else progress - 1f
    val travel = 2 * step * strength
    val band = 14.dp.toPx()
    val depth = speed * cue.depth
    val n = PeripheryLattice.compute(size.width, size.height,
        if (k >= 2) band * (1 + depth * 0.40f) else band, if (k < 2) band * (1 + depth) else band,
        step, dx * travel + PeripheryLattice.initialPhase(size.width, step / 2),
        dy * travel + PeripheryLattice.initialPhase(size.height, step), dots)
    val tail = Offset(demoLat(k), -demoLon(k)) * (speed * cue.trail * travel * 0.22f)
    for (i in 0 until n) {
        val pos = Offset(dots[3*i], dots[3*i+1])
        val alpha = dots[3*i+2] * cue.windowAlpha
        if (tail != Offset.Zero) drawLine(Color.White.copy(alpha = alpha * 0.24f), pos, pos + tail, radius * 1.5f, StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = alpha), radius, pos)
    }
}

/**
 * As DotsOverlayView.drawHorizon: one straight line through the middle with two fainter ones
 * above and below, drawn only in the left and right bands. Braking lifts it, speeding up lowers
 * it; in a turn the whole line tilts about the centre, its outer end rising.
 */
private fun DrawScope.drawHorizonDemo(k: Int, u: Float) {
    val band = DemoBand.toPx()
    val w = size.width
    val b = bump(u)
    val base = size.height / 2f + demoLon(k) * b * 14.dp.toPx()
    val rightUp = -demoLat(k) * b * 40.dp.toPx() // how much the right end is higher, px
    val slope = -2f * rightUp / w
    val ladder = 26.dp.toPx()
    for (i in -1..1) {
        val c = Color.White.copy(alpha = if (i == 0) 0.95f else 0.43f)
        val yMid = base + i * ladder
        fun y(x: Float) = yMid + slope * (x - w / 2f)
        drawLine(c, Offset(0f, y(0f)), Offset(band, y(band)), strokeWidth = DemoStroke.toPx(), cap = StrokeCap.Round)
        drawLine(c, Offset(w - band, y(w - band)), Offset(w, y(w)), strokeWidth = DemoStroke.toPx(), cap = StrokeCap.Round)
    }
}

/**
 * As DotsOverlayView.drawMarking: dashes along all four edges. The side ones slide up and down
 * with braking and speeding up, the top and bottom ones sideways in turns.
 */
private fun DrawScope.drawMarkingDemo(k: Int, u: Float) {
    val band = DemoBand.toPx()
    val period = 22.dp.toPx()
    val dash = period * 0.5f
    val b = (1f - cos(PI.toFloat() * u)) / 2f
    val offY = demoLon(k) * b * period
    val offX = -demoLat(k) * b * period
    val w = size.width
    val h = size.height
    val c = Color.White.copy(alpha = 0.95f)
    val sw = DemoStroke.toPx()
    var y = ((offY % period) + period) % period - period
    while (y < h) {
        if (y + dash > band && y < h - band) {
            drawLine(c, Offset(band / 2f, y), Offset(band / 2f, y + dash), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(c, Offset(w - band / 2f, y), Offset(w - band / 2f, y + dash), strokeWidth = sw, cap = StrokeCap.Round)
        }
        y += period
    }
    var x = ((offX % period) + period) % period - period
    while (x < w) {
        if (x + dash > band && x < w - band) {
            drawLine(c, Offset(x, band / 2f), Offset(x + dash, band / 2f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(c, Offset(x, h - band / 2f), Offset(x + dash, h - band / 2f), strokeWidth = sw, cap = StrokeCap.Round)
        }
        x += period
    }
}

/** Auto start on/off with what the detection is doing right now. */
@Composable
private fun AutoStartRow(
    enabled: Boolean,
    status: VehicleDetector.Status,
    onChange: (Boolean) -> Unit,
    onGrant: () -> Unit,
) {
    val needsPermission = enabled && status == VehicleDetector.Status.NO_PERMISSION
    val note = stringResource(
        when {
            !enabled -> R.string.home_auto_off
            needsPermission -> R.string.home_auto_need_permission
            status == VehicleDetector.Status.FAILED -> R.string.home_auto_failed
            status == VehicleDetector.Status.ON -> R.string.home_auto_on
            else -> R.string.home_auto_starting
        },
    )
    Panel(Modifier.fillMaxWidth(), borderColor = if (enabled && status != VehicleDetector.Status.ON) Mc.AmberEdge else Mc.Line) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (needsPermission) 14.dp else 4.dp)) {
            McSwitchRow(title = stringResource(R.string.home_auto_title), checked = enabled, onChange = onChange, subtitle = note)
            if (needsPermission) AmberButton(stringResource(R.string.home_btn_grant), filled = true, onClick = onGrant)
        }
    }
}

/** Debug only: «Record a ride», or the live recording with marks and stop while it runs. */
@Composable
private fun RecordBlock(
    recorder: RecorderState,
    playing: Boolean,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onMark: (Int) -> Unit,
) {
    if (!recorder.recording) {
        Panel(
            Modifier.fillMaxWidth(),
            onClick = if (playing) null else onRecord,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(if (playing) Mc.Text4 else Mc.Amber))
                Column(Modifier.weight(1f)) {
                    CapsText(stringResource(R.string.home_rec_title), color = if (playing) Mc.Text4 else Mc.Text, size = 15.sp, spacing = 0.16.em, bold = true)
                    Text(
                        stringResource(if (playing) R.string.home_rec_unavailable else R.string.home_rec_hint),
                        color = Mc.Text3,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
        return
    }

    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recorder.startedElapsedNanos) {
        while (true) {
            elapsed = (android.os.SystemClock.elapsedRealtimeNanos() - recorder.startedElapsedNanos) / 1_000_000_000L
            delay(500)
        }
    }
    val clock = if (elapsed >= 3600) "%d:%02d:%02d".format(elapsed / 3600, elapsed % 3600 / 60, elapsed % 60)
    else "%d:%02d".format(elapsed / 60, elapsed % 60)
    val gps = if (recorder.gps) stringResource(R.string.home_rec_gps_fixes, recorder.gpsFixes) else stringResource(R.string.home_rec_gps_wait)

    Panel(Modifier.fillMaxWidth(), borderColor = Mc.Amber) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Mc.Amber))
                CapsText(stringResource(R.string.home_rec_live), color = Mc.AmberLight, size = 14.sp, spacing = 0.2.em, bold = true)
                Spacer(Modifier.weight(1f))
                CapsText(clock, color = Mc.Text, size = 22.sp, spacing = 0.04.em, bold = true)
            }
            CapsText(
                stringResource(R.string.home_rec_status, gps, recorder.marks),
                color = Mc.Text3, size = 12.sp, spacing = 0.12.em,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MarkButton(stringResource(R.string.home_rec_mark_sick), Modifier.weight(1f)) { onMark(RecordFormat.MARK_SICK) }
                MarkButton(stringResource(R.string.home_rec_mark_odd), Modifier.weight(1f)) { onMark(RecordFormat.MARK_ODD) }
                MarkButton(stringResource(R.string.home_rec_stop), Modifier.weight(1f), stop = true, onClick = onStop)
            }
        }
    }
}

@Composable
private fun MarkButton(text: String, modifier: Modifier, stop: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (stop) Mc.Panel else Mc.AmberDeep)
            .border(1.dp, if (stop) Mc.Line else Mc.Amber, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CapsText(text, color = if (stop) Mc.Text else Mc.AmberLight, size = 14.sp, spacing = 0.14.em, bold = true)
    }
}

@Composable
private fun NavTile(label: String, icon: IconKind, badge: Int, onClick: () -> Unit, modifier: Modifier) {
    Panel(modifier.heightIn(min = 92.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.SpaceBetween) {
            McIcon(icon, Mc.Text2, 22.dp)
            Spacer(Modifier.height(18.dp))
            Text(label, color = Mc.Text, fontSize = 14.sp)
        }
        if (badge > 0) CountBadge(badge, Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp))
    }
}
