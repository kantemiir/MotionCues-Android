package app.motioncues.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.motioncues.R

/** Style A, «Приборная панель»: black, amber accent, instrument-cluster details. */
object Mc {
    val Black = Color(0xFF000000)
    val Panel = Color(0xFF0A0B0C)
    val Line = Color(0xFF1F2125)
    val LineSoft = Color(0xFF1C1E21)
    val Grid = Color(0xFF141518)
    val Tick = Color(0xFF34373C)
    val Ring = Color(0xFF17181B)
    val Text = Color(0xFFECEDEF)
    val Text2 = Color(0xFFA3A8B0)
    val Text3 = Color(0xFF7D838C)
    val Text4 = Color(0xFF5C6168)
    val Amber = Color(0xFFFFB020)
    val AmberLight = Color(0xFFFFC14D)
    val AmberDeep = Color(0xFF0E0900)
    val AmberEdge = Color(0xFF3A2A0A)
    val AmberInk = Color(0xFF1A1000)
    /** Second chart colour: cool grey-blue, distinct from amber in lightness too. */
    val Steel = Color(0xFF8FB4D9)
}

private fun sofia(weight: Int) = Font(
    R.font.sofia_sans,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun sofiaCondensed(weight: Int) = Font(
    R.font.sofia_sans_condensed,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Sofia Sans: a DIN-like grotesque with full Cyrillic (Barlow has none). OFL licence in assets/licenses. */
val Body: FontFamily = FontFamily(sofia(400), sofia(500), sofia(600), sofia(700))

/** Condensed face for numbers and spaced capitals. */
val Condensed: FontFamily = FontFamily(sofiaCondensed(500))
val CondensedBold: FontFamily = FontFamily(sofiaCondensed(650))

private fun Typography.withFamily(f: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = f)
    return Typography(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}

@Composable
fun MotionCuesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mc.Amber,
            onPrimary = Mc.Black,
            secondary = Mc.Text2,
            background = Mc.Black,
            onBackground = Mc.Text,
            surface = Mc.Panel,
            onSurface = Mc.Text,
            surfaceVariant = Mc.Panel,
            onSurfaceVariant = Mc.Text2,
            outline = Mc.Line,
        ),
        typography = Typography().withFamily(Body),
        content = content,
    )
}
