package app.motioncues.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.core.TraceBuffer
import app.motioncues.ui.theme.Condensed
import app.motioncues.ui.theme.Mc
import kotlin.math.roundToInt

/** One plotted line: which [TraceBuffer] channel to read and how to draw and label it. */
data class TraceSeries(
    val channel: Int,
    val color: Color,
    val label: String,
    val strokeWidthDp: Float = 1.6f,
)

/**
 * Scrolling line chart over the whole [TraceBuffer] window, newest sample at the right edge.
 * With [live] it redraws every frame; otherwise it draws a single snapshot.
 */
@Composable
fun TraceChart(
    buffer: TraceBuffer,
    series: List<TraceSeries>,
    rangeAbs: Float,
    unit: String,
    title: String,
    live: Boolean,
    modifier: Modifier = Modifier,
) {
    var frame by remember { mutableLongStateOf(0L) }
    if (live) {
        LaunchedEffect(Unit) {
            while (true) androidx.compose.runtime.withFrameNanos { frame = it }
        }
    }

    val paths = remember(series.size) { List(series.size) { Path() } }
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(color = Mc.Text4, fontSize = 10.sp, fontFamily = Condensed) }
    val emptyStyle = remember {
        TextStyle(color = Mc.Text4, fontSize = 11.sp, fontFamily = Condensed, letterSpacing = 0.18.em)
    }
    val rangeText = formatRange(rangeAbs)
    val topLabel = remember(rangeText, unit, labelStyle) { measurer.measure("+$rangeText $unit", labelStyle) }
    val bottomLabel = remember(rangeText, unit, labelStyle) { measurer.measure("−$rangeText $unit", labelStyle) }
    val emptyLabel = remember(emptyStyle) { measurer.measure("НЕТ ДАННЫХ", emptyStyle) }
    val pad = with(LocalDensity.current) { 6.dp.toPx() }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CapsText(title, color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                series.forEach { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 10.dp, height = 2.dp).background(s.color))
                        CapsText(s.label, color = Mc.Text3, size = 11.sp)
                    }
                }
            }
        }

        val shape = RoundedCornerShape(12.dp)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(shape)
                .background(Mc.Panel)
                .border(1.dp, Mc.Line, shape)
                .semantics { contentDescription = "График: $title" },
        ) {
            if (frame < 0L) return@Canvas
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val amp = h / 2f - pad
            val px = 1.dp.toPx()
            val capacity = buffer.capacity
            val step = w / (capacity - 1)

            for (k in 1..5) {
                val x = w - k * (capacity / 6) * step
                drawLine(Mc.Grid, Offset(x, 0f), Offset(x, h), strokeWidth = px)
            }
            drawLine(Mc.Grid, Offset(0f, cy - amp / 2f), Offset(w, cy - amp / 2f), strokeWidth = px)
            drawLine(Mc.Grid, Offset(0f, cy + amp / 2f), Offset(w, cy + amp / 2f), strokeWidth = px)
            drawLine(Mc.Tick, Offset(0f, cy), Offset(w, cy), strokeWidth = px)
            drawText(topLabel, topLeft = Offset(pad, 4.dp.toPx()))
            drawText(bottomLabel, topLeft = Offset(pad, h - bottomLabel.size.height - 4.dp.toPx()))

            val n = buffer.size
            if (n < 2 || rangeAbs <= 0f) {
                drawText(
                    emptyLabel,
                    topLeft = Offset((w - emptyLabel.size.width) / 2f, (h - emptyLabel.size.height) / 2f),
                )
                return@Canvas
            }

            val stroke = HashMap<Float, Stroke>(2)
            series.forEachIndexed { index, s ->
                val path = paths[index]
                path.reset()
                for (i in 0 until n) {
                    val v = buffer[i, s.channel].coerceIn(-rangeAbs, rangeAbs)
                    val x = w - (n - 1 - i) * step
                    val y = cy - v / rangeAbs * amp
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val style = stroke.getOrPut(s.strokeWidthDp) {
                    Stroke(width = s.strokeWidthDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                }
                drawPath(path, s.color, style = style)
            }
        }

        Row(Modifier.fillMaxWidth()) {
            CapsText("−30 с", color = Mc.Text4, size = 10.sp, modifier = Modifier.weight(1f))
            CapsText("сейчас", color = Mc.Text4, size = 10.sp)
        }
    }
}

private fun formatRange(value: Float): String {
    val hundredths = (value * 100f).roundToInt()
    val whole = hundredths / 100
    val frac = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
    return if (frac.isEmpty()) "$whole" else "$whole,$frac"
}
