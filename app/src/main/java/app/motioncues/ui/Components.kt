package app.motioncues.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import app.motioncues.R
import app.motioncues.ui.theme.Condensed
import app.motioncues.ui.theme.CondensedBold
import app.motioncues.ui.theme.Mc

@Composable
fun CapsText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Mc.Text3,
    size: TextUnit = 11.sp,
    spacing: TextUnit = 0.18.em,
    bold: Boolean = false,
    textAlign: TextAlign? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        letterSpacing = spacing,
        fontFamily = if (bold) CondensedBold else Condensed,
        textAlign = textAlign,
    )
}

/** Black scrolling screen with an optional back arrow and a spaced-caps title. */
@Composable
fun ScreenFrame(
    title: String?,
    onBack: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Mc.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onBack != null) {
                    val backText = stringResource(R.string.nav_back)
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClickLabel = backText, role = Role.Button) { onBack() }
                            .semantics { contentDescription = backText },
                        contentAlignment = Alignment.Center,
                    ) { McIcon(IconKind.BACK, Mc.Text, 22.dp) }
                }
                CapsText(title, color = Mc.Text, size = 16.sp, spacing = 0.24.em, bold = true)
            }
        }
        content()
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    borderColor: Color = Mc.Line,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    var m = modifier.clip(shape).background(Mc.Panel).border(1.dp, borderColor, shape)
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Box(m, content = content)
}

@Composable
fun AmberButton(text: String, filled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(30.dp)
    val look = if (filled) Modifier.background(Mc.Amber) else Modifier.background(Mc.AmberDeep).border(1.dp, Mc.Amber, shape)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(shape)
            .then(look)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CapsText(text, color = if (filled) Mc.AmberInk else Mc.AmberLight, size = 17.sp, spacing = 0.24.em, bold = true)
    }
}

/** Two or more tabs with an amber underline under the selected one. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(selected = on, role = Role.Tab) { onSelect(i) }
                    .drawBehind {
                        val h = if (on) 2.dp.toPx() else 1.dp.toPx()
                        drawRect(
                            color = if (on) Mc.Amber else Color(0xFF2A2D31),
                            topLeft = Offset(0f, size.height - h),
                            size = Size(size.width, h),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Mc.Text else Mc.Text3,
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
fun McSwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Mc.Text, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = Mc.Text3, fontSize = 13.sp, lineHeight = 17.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Mc.AmberInk,
                checkedTrackColor = Mc.Amber,
                checkedBorderColor = Mc.Amber,
                uncheckedThumbColor = Mc.Text3,
                uncheckedTrackColor = Mc.Panel,
                uncheckedBorderColor = Mc.Line,
            ),
        )
    }
}

@Composable
fun McSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    note: String? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Mc.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = Mc.AmberLight, fontFamily = CondensedBold, fontSize = 18.sp)
        }
        Slider(
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = valueText
            },
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Mc.Amber,
                activeTrackColor = Mc.Amber,
                inactiveTrackColor = Mc.Line,
                activeTickColor = Mc.AmberInk,
                inactiveTickColor = Mc.Text4,
            ),
        )
        if (note != null) Text(note, color = Mc.Text3, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 20.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Mc.Amber)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("$count", color = Mc.AmberInk, fontFamily = CondensedBold, fontSize = 12.sp)
    }
}

enum class IconKind { DOTS, SHIELD, PULSE, BACK, CHECK, ALERT, REC, BOOK, HELPERS, LAB, INFO }

@Composable
fun McIcon(kind: IconKind, color: Color, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val thin = Stroke(width = 1.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bold = Stroke(width = 2.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            IconKind.DOTS -> {
                for (x in floatArrayOf(6f, 18f)) for (y in floatArrayOf(6f, 12f, 18f)) {
                    drawCircle(color, 1.8f * s, Offset(x * s, y * s), style = thin)
                }
            }
            IconKind.SHIELD -> {
                val p = Path().apply {
                    moveTo(12 * s, 3 * s); lineTo(19 * s, 6 * s); lineTo(19 * s, 11 * s)
                    cubicTo(19 * s, 15.5f * s, 16 * s, 19 * s, 12 * s, 21 * s)
                    cubicTo(8 * s, 19 * s, 5 * s, 15.5f * s, 5 * s, 11 * s)
                    lineTo(5 * s, 6 * s); close()
                }
                drawPath(p, color, style = thin)
            }
            IconKind.PULSE -> {
                val p = Path().apply {
                    moveTo(3 * s, 12 * s); lineTo(7 * s, 12 * s); lineTo(9 * s, 6 * s)
                    lineTo(13 * s, 18 * s); lineTo(15 * s, 12 * s); lineTo(21 * s, 12 * s)
                }
                drawPath(p, color, style = thin)
            }
            IconKind.BACK -> {
                val p = Path().apply { moveTo(15 * s, 6 * s); lineTo(9 * s, 12 * s); lineTo(15 * s, 18 * s) }
                drawPath(p, color, style = Stroke(width = 2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            IconKind.CHECK -> {
                val p = Path().apply { moveTo(5 * s, 12.5f * s); lineTo(9.5f * s, 17 * s); lineTo(19 * s, 7.5f * s) }
                drawPath(p, color, style = bold)
            }
            IconKind.REC -> {
                drawCircle(color, 8f * s, Offset(12 * s, 12 * s), style = thin)
                drawCircle(color, 3.2f * s, Offset(12 * s, 12 * s))
            }
            IconKind.BOOK -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(5 * s, 3.5f * s),
                    size = Size(14 * s, 17 * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2 * s),
                    style = thin,
                )
                for (y in floatArrayOf(8.5f, 12f, 15.5f)) {
                    drawLine(color, Offset(8.5f * s, y * s), Offset(15.5f * s, y * s), strokeWidth = 1.6f * s, cap = StrokeCap.Round)
                }
            }
            IconKind.HELPERS -> {
                // A ring with a small ring inside: a lifebuoy.
                drawCircle(color, 8f * s, Offset(12 * s, 12 * s), style = thin)
                drawCircle(color, 3f * s, Offset(12 * s, 12 * s), style = thin)
                for (a in floatArrayOf(45f, 135f, 225f, 315f)) {
                    val r = Math.toRadians(a.toDouble())
                    val dx = kotlin.math.cos(r).toFloat()
                    val dy = kotlin.math.sin(r).toFloat()
                    drawLine(color, Offset((12 + dx * 3f) * s, (12 + dy * 3f) * s), Offset((12 + dx * 8f) * s, (12 + dy * 8f) * s), strokeWidth = 1.6f * s)
                }
            }
            IconKind.LAB -> {
                val p = Path().apply {
                    moveTo(9.5f * s, 3.5f * s); lineTo(9.5f * s, 10 * s); lineTo(5 * s, 18.5f * s)
                    lineTo(19 * s, 18.5f * s); lineTo(14.5f * s, 10 * s); lineTo(14.5f * s, 3.5f * s)
                }
                drawPath(p, color, style = thin)
                drawLine(color, Offset(8 * s, 3.5f * s), Offset(16 * s, 3.5f * s), strokeWidth = 1.6f * s, cap = StrokeCap.Round)
            }
            IconKind.INFO -> {
                drawCircle(color, 8.5f * s, Offset(12 * s, 12 * s), style = thin)
                drawLine(color, Offset(12 * s, 11 * s), Offset(12 * s, 16.5f * s), strokeWidth = 2f * s, cap = StrokeCap.Round)
                drawCircle(color, 1.2f * s, Offset(12 * s, 7.8f * s))
            }
            IconKind.ALERT -> {
                drawLine(color, Offset(12 * s, 6.5f * s), Offset(12 * s, 13.5f * s), strokeWidth = 2.6f * s, cap = StrokeCap.Round)
                drawCircle(color, 1.6f * s, Offset(12 * s, 17.5f * s))
            }
        }
    }
}
