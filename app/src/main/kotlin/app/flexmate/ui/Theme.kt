package app.flexmate.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.flexmate.Look
import app.flexmate.R

/** The colour tokens of the FlexMate design system, by their own names. */
@Immutable
class Palette(
    val light: Boolean, val bg: Color, val surface: Color, val elevated: Color, val border: Color, val borderStrong: Color,
    val textHigh: Color, val textMedium: Color, val textLow: Color, val textDisabled: Color,
    val teal: Color, val tealPressed: Color, val tealDark: Color, val tealTint: Color, val onTeal: Color, val tealGlow: Color,
    val green: Color, val greenTint: Color, val orange: Color, val orangeTint: Color, val scrim: Color,
    /** glow-teal and glow-teal-soft: the light that comes from something that is on. */
    val glow: Color, val glowSoft: Color,
)

val Dark = Palette(
    light = false, bg = Color(0xFF0A0F11), surface = Color(0xFF111A1F), elevated = Color(0xFF15242B), border = Color(0xFF23343C), borderStrong = Color(0xFF5F7480),
    textHigh = Color(0xFFFFFFFF), textMedium = Color(0xFFA9B4BC), textLow = Color(0xFF8A97A3), textDisabled = Color(0xFF6B7A83),
    teal = Color(0xFF00E5D2), tealPressed = Color(0xFF00C9B9), tealDark = Color(0xFF00A89E), tealTint = Color(0xFF00E5D2).copy(alpha = 0.12f), onTeal = Color(0xFF04181A), tealGlow = Color(0xFF00E5D2).copy(alpha = 0.55f),
    green = Color(0xFF22E47A), greenTint = Color(0xFF22E47A).copy(alpha = 0.14f), orange = Color(0xFFFF8A00), orangeTint = Color(0xFFFF8A00).copy(alpha = 0.16f), scrim = Color(0xFF04080A).copy(alpha = 0.72f),
    glow = Color(0xFF00E5D2).copy(alpha = 0.35f), glowSoft = Color(0xFF00E5D2).copy(alpha = 0.18f),
)

val Light = Palette(
    light = true, bg = Color(0xFFF3F6F7), surface = Color(0xFFFFFFFF), elevated = Color(0xFFE9EEF0), border = Color(0xFFD5DDE1), borderStrong = Color(0xFF6B7D87),
    textHigh = Color(0xFF0A0F11), textMedium = Color(0xFF44535B), textLow = Color(0xFF5D6C75), textDisabled = Color(0xFF9AA7AE),
    teal = Color(0xFF00746D), tealPressed = Color(0xFF005F59), tealDark = Color(0xFF3F9C96), tealTint = Color(0xFF00746D).copy(alpha = 0.10f), onTeal = Color(0xFFFFFFFF), tealGlow = Color(0xFF00746D).copy(alpha = 0.30f),
    green = Color(0xFF0C8040), greenTint = Color(0xFF0C8040).copy(alpha = 0.12f), orange = Color(0xFF9C4E00), orangeTint = Color(0xFF9C4E00).copy(alpha = 0.12f), scrim = Color(0xFF0A0F11).copy(alpha = 0.48f),
    glow = Color(0xFF00746D).copy(alpha = 0.25f), glowSoft = Color(0xFF00746D).copy(alpha = 0.14f),
)

private val LocalPalette = staticCompositionLocalOf { Dark }
/** The colours of the current theme. */
val c: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

/** One corner for everything that stands on its own: cards, tiles, buttons, fields, sheets and the navigation. [inner] is only for what lies inside one of those. */
object Radius { val outer = 16.dp; val inner = 8.dp; val pill = 999.dp }

@OptIn(ExperimentalTextApi::class)
private fun family(id: Int, style: FontStyle, vararg weights: Int) = weights.map { Font(id, FontWeight(it), style, variationSettings = FontVariation.Settings(FontVariation.weight(it))) }
/** Exo 2 for what the rider scans, Montserrat for what the rider reads. */
val Display = FontFamily(family(R.font.exo2, FontStyle.Normal, 500, 600, 700) + family(R.font.exo2_italic, FontStyle.Italic, 700))
val Sans = FontFamily(family(R.font.montserrat, FontStyle.Normal, 400, 500))

/**
 * The only distances used between and inside things.
 * Everything that stands on its own is [m] apart, above and beside each other, and [m] from the edge of the screen. Sections are [l] apart.
 * The smaller ones are only for what belongs together inside such a thing.
 */
object Space {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 24.dp
    /** From the edge of a ghost icon button to its icon: shifted by this, the icon itself lines up with the cards. */
    val ghost = 12.dp
}

/** The type styles of the design system. */
object Type {
    private fun display(size: Int, line: Int, weight: Int) = TextStyle(fontFamily = Display, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))
    private fun sans(size: Int, line: Int, weight: Int) = TextStyle(fontFamily = Sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))
    /** Digits of equal width, so changing figures do not wobble. */
    private fun TextStyle.live() = copy(fontFeatureSettings = "tnum")
    val speed = display(72, 72, 700).copy(fontStyle = FontStyle.Italic).live()
    val product = display(36, 40, 700).copy(fontStyle = FontStyle.Italic)
    val h1 = display(32, 40, 700)
    val h2 = display(24, 32, 600)
    val h3 = display(20, 28, 600)
    val stat = display(22, 28, 600).live()
    val statUnit = display(14, 20, 500)
    val label = display(16, 24, 600).copy(letterSpacing = 0.01.em)
    val labelS = display(13, 16, 500)
    val badge = display(14, 20, 500)
    val wordmark = display(20, 24, 600).copy(letterSpacing = 0.5.em)
    val body = sans(16, 24, 400)
    val row = sans(16, 24, 500)
    val bodyS = sans(14, 20, 400).live()
    val caption = sans(12, 16, 500).live()
}

private val typography = Typography(
    displayLarge = Type.speed, displaySmall = Type.product, headlineLarge = Type.h1, headlineMedium = Type.h2, titleLarge = Type.h3, titleMedium = Type.stat,
    bodyLarge = Type.body, bodyMedium = Type.bodyS, bodySmall = Type.caption, labelLarge = Type.label, labelMedium = Type.labelS, labelSmall = Type.caption,
)
private val shapes = RoundedCornerShape(Radius.outer).let { Shapes(RoundedCornerShape(Radius.inner), it, it, it, it) }

private fun scheme(p: Palette) = (if (p.light) lightColorScheme() else darkColorScheme()).copy(
    primary = p.teal, onPrimary = p.onTeal, primaryContainer = p.tealTint, onPrimaryContainer = p.textHigh, secondary = p.tealDark, onSecondary = p.onTeal,
    tertiary = p.orange, error = p.orange, background = p.bg, onBackground = p.textHigh, surface = p.surface, onSurface = p.textHigh,
    surfaceVariant = p.elevated, onSurfaceVariant = p.textMedium, outline = p.borderStrong, outlineVariant = p.border, scrim = p.scrim,
    surfaceContainerLowest = p.bg, surfaceContainerLow = p.elevated, surfaceContainer = p.surface, surfaceContainerHigh = p.elevated, surfaceContainerHighest = p.elevated,
)

@Composable
fun Theme(content: @Composable () -> Unit) {
    val p = if (Look.light) Light else Dark
    val activity = LocalActivity.current
    // Status bar icons follow the app's theme, not the phone's.
    LaunchedEffect(p) { (activity as? ComponentActivity)?.bars(p.light) }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(scheme(p), shapes, typography) {
            Box(Modifier.fillMaxSize().background(p.bg)) { CompositionLocalProvider(LocalContentColor provides p.textHigh, LocalTextStyle provides Type.body, content = content) }
        }
    }
}

fun ComponentActivity.bars(light: Boolean) {
    val clear = android.graphics.Color.TRANSPARENT
    val style = if (light) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
    enableEdgeToEdge(style, style)
}
