@file:OptIn(ExperimentalMaterial3Api::class)

package app.flexmate.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import app.flexmate.R.string as S
import app.flexmate.t

// The components of the FlexMate design system. Screens are put together from these.

/** State changes take 150 ms. With animations switched off in Android they are instant. */
private fun <T> quick() = tween<T>(150, easing = EaseInOut)

private val vectors = HashMap<Triple<Glyph, Float, Boolean>, ImageVector>()
private fun vector(g: Glyph, stroke: Float, level: Boolean) = vectors.getOrPut(Triple(g, stroke, level)) {
    fun ImageVector.Builder.draw(width: Float) = g.paths.forEach { addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    ImageVector.Builder(g.name, 24.dp, 24.dp, 24f, 24f).apply {
        if (!level) draw(stroke)
        else {
            val ink = g.ink(); val k = LEVEL / ink.height(); val x = ink.centerX(); val y = ink.centerY()
            group(scaleX = k, scaleY = k, pivotX = x, pivotY = y, translationX = 12 - x, translationY = 12 - y) { draw(stroke / k) }
        }
    }.build()
}

/** Height of the drawing of a level icon, on the grid of 24. The widest one, the scooter, still fits. */
private const val LEVEL = 16f
/** What is really drawn: Lucide icons fill their grid from 15 to 20 high. */
private fun Glyph.ink() = android.graphics.RectF().also { box ->
    paths.forEach { d ->
        val p = PathParser().parsePathString(d).toPath().asAndroidPath().approximate(0.05f)
        for (n in p.indices step 3) if (n == 0 && box.isEmpty && box.left == 0f) box.set(p[1], p[2], p[1], p[2]) else box.union(p[n + 1], p[n + 2])
    }
}

/** For icons beside each other: all exactly as high, so they stand on one line. */
@Composable
fun LevelIcon(g: Glyph, tint: Color, stroke: Float = 2f) = androidx.compose.material3.Icon(remember(g, stroke) { vector(g, stroke, true) }, null, Modifier.size(26.dp), tint)

/** Without [label] the icon is decoration and screen readers skip it. */
@Composable
fun Icon(g: Glyph, size: Dp = 24.dp, tint: Color = LocalContentColor.current, label: String? = null, modifier: Modifier = Modifier, stroke: Float = if (size >= 28.dp) 1.75f else 2f) =
    androidx.compose.material3.Icon(remember(g, stroke) { vector(g, stroke, false) }, label, modifier.size(size), tint)

// --- surfaces ---

fun Modifier.glow(color: Color, radius: Dp, r: Dp) = dropShadow(RoundedCornerShape(r), Shadow(radius, color))
private fun Modifier.lift(offset: Dp, blur: Dp, light: Boolean, r: Dp) =
    dropShadow(RoundedCornerShape(r), Shadow(blur, Color.Black.copy(alpha = if (light) 0.12f else 0.4f), offset = DpOffset(0.dp, offset)))
@Composable fun Modifier.elevation2(r: Dp) = lift(8.dp, 20.dp, c.light, r)
@Composable fun Modifier.elevation3(r: Dp) = lift(12.dp, 32.dp, c.light, r)

/** Two pixels of background and a solid teal ring. Rows inside a card draw it inside their own edge. */
@Composable
private fun Modifier.focusRing(on: Boolean, r: Dp, inside: Boolean = false): Modifier {
    if (!on) return this
    val gap = c.bg; val ring = c.teal
    return drawWithContent {
        drawContent()
        fun ring(color: Color, out: Dp) { val o = if (inside) -4.dp.toPx() + out.toPx() else out.toPx()
            drawRoundRect(color, Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o), CornerRadius(minOf(r.toPx(), size.minDimension / 2) + o), Stroke(2.dp.toPx())) }
        ring(gap, 1.dp); ring(ring, 3.dp)
    }
}

/** Anything the rider can press: [fill] becomes [pressed] under the finger, no ripple. */
@Composable
fun Press(
    onClick: () -> Unit, modifier: Modifier = Modifier, r: Dp = Radius.outer, fill: Color = Color.Transparent, pressed: Color = c.elevated,
    edge: Color = Color.Transparent, edgeWidth: Dp = 1.dp, light: Pair<Color, Dp>? = null, enabled: Boolean = true, role: Role? = Role.Button,
    selected: Boolean? = null, insideRing: Boolean = false, align: Alignment = Alignment.Center, content: @Composable BoxScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState(); val focus by src.collectIsFocusedAsState()
    val back by animateColorAsState(if (down) pressed else fill, quick(), label = "fill")
    val line by animateColorAsState(edge, quick(), label = "edge")
    val shape = RoundedCornerShape(r)
    Box(
        modifier.focusRing(focus, r, insideRing).then(if (light != null) Modifier.glow(light.first, light.second, r) else Modifier)
            .clip(shape).background(back).border(edgeWidth, line, shape)
            .then(if (selected != null) Modifier.selectable(selected, src, null, enabled, role, onClick) else Modifier.clickable(src, null, enabled, role = role, onClick = onClick)),
        align, content = content,
    )
}

/** Selected is always three things together: teal outline, teal tint and a soft glow. */
@Composable private fun selectedFill() = c.tealTint.compositeOver(c.surface)

@Composable
fun Card(modifier: Modifier = Modifier, elevated: Boolean = false, padding: Dp = Space.m, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().then(if (elevated) Modifier.elevation2(Radius.outer) else Modifier).clip(RoundedCornerShape(Radius.outer))
        .background(if (elevated) c.elevated else c.surface).border(1.dp, c.border, RoundedCornerShape(Radius.outer)).padding(padding), content = content)

// --- buttons ---

enum class Rank { PRIMARY, SECONDARY, TERTIARY }

@Composable
fun Button(label: String, modifier: Modifier = Modifier, rank: Rank = Rank.PRIMARY, icon: Glyph? = null, large: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = c
    val (fill, pressed, edge) = when {
        !enabled -> Triple(p.elevated, p.elevated, p.border)
        rank == Rank.PRIMARY -> Triple(p.teal, p.tealPressed, Color.Transparent)
        rank == Rank.SECONDARY -> Triple(Color.Transparent, p.tealTint, p.teal)
        else -> Triple(p.surface, p.elevated, p.borderStrong)
    }
    val ink = when { !enabled -> p.textDisabled; rank == Rank.PRIMARY -> p.onTeal; rank == Rank.SECONDARY -> p.teal; else -> p.textHigh }
    Press(onClick, modifier.heightIn(min = if (large) 56.dp else 48.dp), Radius.outer, fill, pressed, edge, 1.5.dp,
        if (enabled && rank == Rank.PRIMARY) p.glowSoft to (if (p.light) 16.dp else 20.dp) else null, enabled) {
        Row(Modifier.padding(horizontal = Space.l, vertical = Space.xs), Arrangement.spacedBy(Space.xs), Alignment.CenterVertically) {
            icon?.let { Icon(it, 20.dp, ink) }
            Text(label, color = ink, style = if (large) Type.label.copy(fontSize = 18.sp) else Type.label, textAlign = TextAlign.Center)
        }
    }
}

enum class IconRank { OUTLINE, GHOST, FILLED }

@Composable
fun IconButton(icon: Glyph, label: String, modifier: Modifier = Modifier, rank: IconRank = IconRank.OUTLINE, enabled: Boolean = true, onClick: () -> Unit) {
    val p = c
    val filled = rank == IconRank.FILLED && enabled
    Press(onClick, modifier.size(48.dp), if (rank == IconRank.FILLED) Radius.pill else Radius.outer,
        when { filled -> p.teal; rank == IconRank.GHOST -> Color.Transparent; !enabled -> p.elevated; else -> p.surface }, if (filled) p.tealPressed else p.elevated,
        if (rank == IconRank.OUTLINE && enabled) p.borderStrong else Color.Transparent, 1.5.dp, if (filled) p.glow to 24.dp else null, enabled) {
        Icon(icon, tint = when { !enabled -> p.textDisabled; filled -> p.onTeal; else -> p.textHigh }, label = label)
    }
}

/** On: teal with the thumb right. Off: an outline with the thumb left. The state never rests on colour alone. */
@Composable
fun Switch(on: Boolean, label: String, enabled: Boolean = true, set: (Boolean) -> Unit) {
    val p = c
    val src = remember { MutableInteractionSource() }
    val focus by src.collectIsFocusedAsState()
    val x by animateDpAsState(if (on) 26.dp else 6.dp, tween(180, easing = EaseInOut), label = "thumb")
    val back by animateColorAsState(if (on) p.teal else p.elevated, quick(), label = "track")
    Box(Modifier.size(52.dp, 48.dp).toggleable(on, src, null, enabled, Role.Switch, set).semantics { contentDescription = label }.alpha(if (enabled) 1f else 0.45f), Alignment.Center) {
        Box(Modifier.size(52.dp, 32.dp).focusRing(focus, Radius.pill).then(if (on && enabled) Modifier.glow(p.glowSoft, 20.dp, Radius.pill) else Modifier)
            .clip(CircleShape).background(back).border(1.5.dp, if (on) p.teal else p.borderStrong, CircleShape)) {
            Box(Modifier.align(Alignment.CenterStart).offset { IntOffset(x.roundToPx(), 0) }.size(20.dp).clip(CircleShape).background(if (on) p.onTeal else p.textMedium))
        }
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, chosen: T, label: String, choose: (T) -> Unit) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(Radius.outer)).background(c.surface).border(1.dp, c.borderStrong, RoundedCornerShape(Radius.outer)).padding(Space.xxs)
        .selectableGroup().semantics { contentDescription = label }, Arrangement.spacedBy(Space.xxs)) {
    options.forEach { (value, text) ->
        val on = value == chosen
        Press({ choose(value) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), Radius.outer - Space.xxs, if (on) c.teal else Color.Transparent, if (on) c.tealPressed else c.elevated, role = Role.RadioButton, selected = on, insideRing = true) {
            Text(text, Modifier.padding(horizontal = Space.xxs), if (on) c.onTeal else c.textMedium, style = Type.badge.copy(fontWeight = Type.label.fontWeight), textAlign = TextAlign.Center)
        }
    }
}

enum class Tone { NEUTRAL, TEAL, GREEN, ORANGE }
@Composable private fun Tone.ink() = when (this) { Tone.NEUTRAL -> c.textHigh; Tone.TEAL -> c.teal; Tone.GREEN -> c.green; Tone.ORANGE -> c.orange }
@Composable private fun Tone.tint() = when (this) { Tone.NEUTRAL -> c.elevated; Tone.TEAL -> c.tealTint; Tone.GREEN -> c.greenTint; Tone.ORANGE -> c.orangeTint }

/** One or two words of status, with an icon or a dot. */
@Composable
fun Badge(text: String, tone: Tone = Tone.NEUTRAL, icon: Glyph? = null, modifier: Modifier = Modifier) {
    val edge = when (tone) { Tone.NEUTRAL -> c.borderStrong; Tone.TEAL -> c.tealDark; else -> tone.ink() }
    val shape = RoundedCornerShape(Radius.outer)
    Row(modifier.heightIn(min = 32.dp).clip(shape).background(if (tone == Tone.NEUTRAL) c.surface else tone.tint().compositeOver(c.surface)).border(1.dp, edge, shape).padding(horizontal = Space.s, vertical = Space.xxs),
        Arrangement.spacedBy(Space.xs), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, 16.dp, tone.ink()) else Box(Modifier.size(10.dp).clip(CircleShape).background(tone.ink()))
        Text(text, color = if (tone == Tone.ORANGE) c.orange else c.textHigh, style = Type.badge)
    }
}

// --- progress and values ---

@Composable
fun ProgressBar(part: Float, label: String, tone: Tone = Tone.TEAL, modifier: Modifier = Modifier) {
    val f = part.coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(c.border).clearAndSetSemantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f) }) {
        if (f > 0) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(tone.ink()))
    }
}

/** The dial and the ring share this shape: 270 degrees, open at the bottom. */
private const val FROM = 135f
private const val SWEEP = 270f

/** These arcs are open at the bottom: they take the room of what is drawn, not of the full circle. [edge] is the empty part around them. */
private fun Modifier.openRing(size: Dp, edge: Float, height: Dp) = layout { m, _ ->
    val full = size.roundToPx(); val p = m.measure(Constraints.fixed(full, full))
    val e = (full * edge).toInt()
    layout(full - 2 * e, height.roundToPx()) { p.place(-e, -e) }
}

@Composable
fun ProgressRing(percent: Int, label: String, tone: Tone = Tone.TEAL, size: Dp = 112.dp) {
    val ink = tone.ink(); val track = c.border
    Box(Modifier.openRing(size, 0f, size * 0.865f).clearAndSetSemantics { contentDescription = "$label: $percent%" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(Space.xxs)) {
            val s = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
            drawArc(track, FROM, SWEEP, false, style = s)
            if (percent > 0) drawArc(ink, FROM, SWEEP * percent.coerceAtMost(100) / 100f, false, style = s)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$percent%", style = Type.h2.copy(lineHeight = 28.sp)); Text(label, color = c.textMedium, style = Type.caption)
        }
    }
}

fun dialHeight(size: Dp) = size * (174f / 216f)

/** The dial: fills with the speed, reads 0 with an empty arc at rest. Its text is part of the drawing, so it scales with the dial. */
@Composable
fun Speedometer(speed: Int, max: Int, unit: String, label: String, size: Dp) {
    val p = c
    val shown by animateFloatAsState((speed.toFloat() / max).coerceIn(0f, 1f), quick(), label = "speed")
    val k = size.value / 216f
    val d = LocalDensity.current
    fun TextStyle.fit(px: Float) = with(d) { copy(fontSize = (px * k).dp.toSp(), lineHeight = (px * k * 1.2f).dp.toSp()) }
    val halo = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND } }
    Box(Modifier.openRing(size, 7f / 216, dialHeight(size)).clearAndSetSemantics { contentDescription = "$label: $speed $unit" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u = this.size.minDimension / 216f
            fun arc(r: Float) = Rect(center, r * u)
            fun ring(color: Color, r: Float, sweep: Float, style: Stroke, alpha: Float = 1f) = arc(r).let { drawArc(color, FROM, sweep, false, it.topLeft, it.size, alpha, style) }
            val round = Stroke(10 * u, cap = StrokeCap.Round)
            ring(p.border, 96f, SWEEP, round)
            ring(p.tealDark, 81f, SWEEP, Stroke(9 * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5f * u, 5 * u))), 0.7f)
            if (shown > 0.004f) {
                val a = arc(96f)
                halo.strokeWidth = 10 * u; halo.color = p.teal.toArgb(); halo.setShadowLayer(8 * u, 0f, 0f, p.tealGlow.toArgb())
                drawContext.canvas.nativeCanvas.drawArc(a.left, a.top, a.right, a.bottom, FROM, SWEEP * shown, false, halo)
            }
        }
        Column(Modifier.padding(top = Space.xs * k), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = p.textMedium, style = Type.bodyS.fit(14f), maxLines = 1)
            Text("$speed", style = Type.speed.fit(72f).let { it.copy(lineHeight = it.fontSize) }, maxLines = 1)
            Text(unit, style = Type.badge.fit(20f), maxLines = 1)
        }
    }
}

/** One line of text that takes the room of its capitals only, without the empty part of the line above and below. */
fun Modifier.capHeight(size: TextUnit) = layout { m, k ->
    val p = m.measure(k); val cap = (size.toPx() * 0.7f).roundToInt()
    layout(p.width, cap) { p.place(0, cap - p[FirstBaseline]) }
}

/** Takes the room of what is visible, while the part that can be touched stays 48 dp. */
fun Modifier.countsAs(visible: Dp) = layout { m, k ->
    val p = m.measure(k.copy(minHeight = 0, maxHeight = Constraints.Infinity)); val h = visible.roundToPx()
    layout(p.width, h) { p.place(0, (h - p.height) / 2) }
}

@Composable
fun Slider(value: Float, range: ClosedFloatingPointRange<Float>, label: String, set: (Float) -> Unit) {
    val p = c
    val src = remember { MutableInteractionSource() }
    val focus by src.collectIsFocusedAsState()
    androidx.compose.material3.Slider(value, set, Modifier.fillMaxWidth().countsAs(24.dp).height(48.dp).focusRing(focus, Radius.inner).semantics { contentDescription = label }, valueRange = range, interactionSource = src,
        thumb = { Box(Modifier.size(24.dp).dropShadow(CircleShape, Shadow(8.dp, Color.Black.copy(alpha = if (p.light) 0.12f else 0.4f), offset = DpOffset(0.dp, 2.dp))).clip(CircleShape).background(p.textHigh)) },
        track = {
            val f = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val r = CornerRadius(3.dp.toPx())
                drawRoundRect(p.borderStrong, cornerRadius = r)
                drawRoundRect(p.teal, size = Size(size.width * f, size.height), cornerRadius = r)
            }
        })
}

/** Text input: 48 dp, border-strong on surface. [label] is the placeholder and the accessible name. */
@Composable
fun Field(value: String, label: String, icon: Glyph? = null, prefix: String = "", keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, attention: Boolean = false, set: (String) -> Unit) {
    val p = c
    val src = remember { MutableInteractionSource() }
    val focus by src.collectIsFocusedAsState()
    BasicTextField(value, set, Modifier.fillMaxWidth().focusRing(focus, Radius.outer).semantics { contentDescription = label }, textStyle = Type.body.copy(color = p.textHigh), singleLine = true, cursorBrush = SolidColor(p.teal), interactionSource = src,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None) { inner ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.outer)).background(p.surface).border(1.5.dp, if (attention) p.orange else p.borderStrong, RoundedCornerShape(Radius.outer)).padding(horizontal = Space.m, vertical = Space.xs),
            Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
            icon?.let { Icon(it, 20.dp, p.textMedium) }
            Row(Modifier.weight(1f)) {
                if (prefix.isNotEmpty()) Text(prefix, color = p.textMedium)
                Box { if (value.isEmpty()) Text(label, color = p.textLow); inner() }
            }
            if (attention) Icon(Glyph.TRIANGLE_ALERT, 20.dp, p.orange)
        }
    }
}

// --- tiles ---

@Composable
fun QuickAction(icon: Glyph, label: String, modifier: Modifier, on: Boolean = false, enabled: Boolean = true, toggles: Boolean = true, press: () -> Unit) {
    val p = c
    Press(press, modifier.heightIn(min = 88.dp), Radius.outer, if (on) selectedFill() else p.surface, p.elevated, if (on) p.teal else p.border, light = if (on) p.glowSoft to 20.dp else null, enabled = enabled) {
        Column(Modifier.semantics { if (toggles) stateDescription = t(if (on) S.value_on else S.value_off) }.padding(Space.xxs, Space.s), Arrangement.spacedBy(Space.xs), Alignment.CenterHorizontally) {
            LevelIcon(icon, when { on -> p.teal; !enabled -> p.textDisabled; else -> p.textHigh })
            OneLine(label, Type.labelS.copy(letterSpacing = (-0.01).em), if (enabled || on) p.textHigh else p.textDisabled)
        }
    }
}

/** Text so large that things side by side need to go under each other. */
val largeText @Composable get() = LocalDensity.current.fontScale > 1.15f
/** For places of a fixed size: the same size at every text setting. */
@Composable fun TextStyle.fixed() = LocalDensity.current.fontScale.coerceAtLeast(1f).let { copy(fontSize = fontSize / it, lineHeight = lineHeight / it) }

/** For the few labels that have one fixed place: shrinks a little before it would break, never below caption size. */
@Composable
fun OneLine(text: String, style: TextStyle, color: Color = LocalContentColor.current, modifier: Modifier = Modifier) =
    Text(text, modifier, color, style = style.copy(textAlign = TextAlign.Center), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minOf(12f, style.fontSize.value).sp / LocalDensity.current.fontScale.coerceAtLeast(1f), style.fontSize, 0.5.sp))

@Composable
private fun Tile(onClick: () -> Unit, label: String, modifier: Modifier, edge: Color, enabled: Boolean, content: @Composable ColumnScope.() -> Unit) =
    Press(onClick, modifier.heightIn(min = 124.dp).semantics { contentDescription = label }, Radius.outer, c.surface, c.elevated, edge, enabled = enabled) {
        Column(Modifier.clearAndSetSemantics {}.padding(Space.xs, Space.s), Arrangement.spacedBy(Space.xxs), Alignment.CenterHorizontally, content)
    }

/** Icon, value and explanation have their own height, so tiles beside each other read as one line. */
@Composable private fun Slot(height: Dp, content: @Composable BoxScope.() -> Unit) = Box(Modifier.heightIn(min = height), Alignment.Center, content = content)

const val BATTERY_LOW = 20

@Composable
fun BatteryTile(percent: Int?, range: String?, modifier: Modifier, onClick: () -> Unit) {
    val low = percent != null && percent <= BATTERY_LOW
    val ink = when { percent == null -> c.textLow; low -> c.orange; else -> c.green }
    val value = percent?.let { "$it%" } ?: "–"
    Tile(onClick, "${t(S.data_battery)} $value${range?.let { ", $it ${t(S.data_range)}" }.orEmpty()}", modifier, if (low) c.orange else c.border, percent != null) {
        Slot(32.dp) { Canvas(Modifier.size(36.dp, 18.dp)) {
            val u = size.width / 36
            drawRoundRect(ink, Offset(u, u), Size(30 * u, 16 * u), CornerRadius(4 * u), Stroke(2 * u))
            drawRoundRect(ink, Offset(32.5f * u, 6 * u), Size(2.5f * u, 6 * u), CornerRadius(1.25f * u))
            percent?.let { drawRoundRect(ink, Offset(4 * u, 4 * u), Size(maxOf(2f, 24f * it.coerceIn(0, 100) / 100) * u, 10 * u), CornerRadius(2 * u)) }
        } }
        Slot(32.dp) { OneLine(value, Type.h2) }
        Slot(32.dp) { if (range != null) Column(horizontalAlignment = Alignment.CenterHorizontally) { OneLine(range, Type.caption, c.textMedium); OneLine(t(S.data_range), Type.caption, c.textMedium) } }
    }
}

@Composable
fun ModeTile(name: String?, icon: Glyph, tint: Color, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) =
    Tile(onClick, "${t(S.mode_title)}: ${name ?: "–"}", modifier, c.border, enabled) {
        Slot(32.dp) { Icon(icon, 32.dp, tint) }
        Slot(32.dp) { OneLine(name ?: "–", Type.h2) }
        Slot(32.dp) { Icon(Glyph.CHEVRON_DOWN, 20.dp, if (enabled) c.teal else c.textDisabled) }
    }

// --- cards ---

@Composable
fun ActionCard(icon: Glyph, title: String, subtitle: String?, tone: Tone = Tone.TEAL, onClick: () -> Unit) = Press(onClick, Modifier.fillMaxWidth().heightIn(min = 80.dp), Radius.outer, c.surface, c.elevated, c.border) {
    Row(Modifier.fillMaxWidth().padding(Space.m), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(Radius.inner)).background(tone.tint()), Alignment.Center) { Icon(icon, 28.dp, tone.ink()) }
        Column(Modifier.weight(1f)) { Text(title, style = Type.h3); subtitle?.let { Text(it, color = c.textMedium, style = Type.bodyS) } }
        Icon(Glyph.CHEVRON_RIGHT, 20.dp, c.textLow)
    }
}

/** A plain fact that needs attention: what is wrong and what follows. */
@Composable
fun Notice(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radius.outer)
    Row(modifier.fillMaxWidth().clip(shape).background(c.orangeTint.compositeOver(c.surface)).border(1.dp, c.orange, shape).padding(Space.m, Space.s).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        Icon(Glyph.TRIANGLE_ALERT, tint = c.orange); Text(text, style = Type.row)
    }
}

data class Figure(val icon: Glyph?, val value: String, val unit: String, val label: String)

@Composable
fun Stat(f: Figure, modifier: Modifier = Modifier) = Column(modifier.padding(horizontal = Space.xs).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(Space.xxs), Alignment.CenterHorizontally) {
    f.icon?.let { LevelIcon(it, c.textMedium, 1.75f) }
    Text(buildAnnotatedString {
        append(f.value)
        if (f.unit.isNotEmpty()) withStyle(Type.statUnit.toSpanStyle().copy(color = c.textMedium)) { append(" " + f.unit.replace("/", "\u2060/\u2060")) }
    }, style = Type.stat, textAlign = TextAlign.Center)
    Text(f.label, color = c.textMedium, style = Type.caption, textAlign = TextAlign.Center)
}

@Composable
fun Figures(items: List<Figure>, modifier: Modifier = Modifier) {
    val line = c.border
    Row(modifier.fillMaxWidth().padding(vertical = Space.m)) {
        items.forEachIndexed { i, f -> Stat(f, Modifier.weight(1f).drawBehind { if (i > 0) drawLine(line, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }) }
    }
}

/** Three figures under a header; the chevron is only there when the header leads somewhere. */
@Composable
fun StatsCard(title: String, items: List<Figure>, icon: Glyph = Glyph.CHART_COLUMN, onMore: (() -> Unit)? = null) = Card(padding = 0.dp) {
    val head: @Composable BoxScope.() -> Unit = {
        Row(Modifier.fillMaxWidth().padding(Space.m, Space.xs), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
            Icon(icon, tint = c.teal); Text(title, Modifier.weight(1f), style = Type.h3)
            if (onMore != null) Icon(Glyph.CHEVRON_RIGHT, 20.dp, c.textLow)
        }
    }
    val m = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (onMore != null) Press(onMore, m, 0.dp, insideRing = true, content = head) else Box(m, Alignment.Center, content = head)
    HorizontalDivider(color = c.border)
    Figures(items)
}

@Composable
fun BarChart(bars: List<Pair<String, Double>>, unit: String, label: String, height: Dp = 132.dp) {
    val top = bars.maxOf { it.second }.coerceAtLeast(0.001)
    val best = bars.indices.maxBy { bars[it].second }.takeIf { bars[it].second > 0 }
    val line = c.border
    val spoken = "$label: " + bars.filter { it.second > 0 }.joinToString { "${it.first} ${n1(it.second)} $unit" }.ifEmpty { "0 $unit" }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(Space.xs)) {
        Row(Modifier.fillMaxWidth().height(height + 24.dp).drawBehind {
            val from = 24.dp.toPx()
            for (i in 0..3) { val y = from + (size.height - from) * i / 3; drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
        }, Arrangement.spacedBy(Space.xs), Alignment.Bottom) {
            bars.forEachIndexed { i, (_, v) ->
                val lit = i == best
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (lit) Text(n1(v), Modifier.wrapContentWidth(unbounded = true).padding(bottom = Space.xxs), style = Type.labelS.copy(fontSize = 12.sp, fontWeight = Type.label.fontWeight), maxLines = 1, softWrap = false)
                    val round = RoundedCornerShape(topStart = Radius.inner, topEnd = Radius.inner)
                    Box(Modifier.widthIn(max = 28.dp).fillMaxWidth().height((height * (v / top).toFloat()).coerceAtLeast(3.dp))
                        .then(if (lit) Modifier.dropShadow(round, Shadow(24.dp, c.glow)) else Modifier).clip(round).background(if (lit) c.teal else c.tealDark))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.xs)) {
            bars.forEachIndexed { i, (l, _) -> Text(l, Modifier.weight(1f).wrapContentWidth(unbounded = true), if (i == best) c.textHigh else c.textMedium, style = Type.caption, maxLines = 1, softWrap = false) }
        }
    }
}

// --- lists ---

/** A title with what belongs to it. Further from what is above than from its own content, so it is clear what it heads. */
@Composable
fun Section(title: String, note: String? = null, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(top = if (first) 0.dp else Space.l - Space.m), Arrangement.spacedBy(Space.xs)) {
        Text(title, Modifier.semantics { heading() }, style = Type.h3)
        Column(verticalArrangement = Arrangement.spacedBy(Space.m), content = content)
        note?.let { Text(it, color = c.textMedium, style = Type.caption) }
    }

/** Every row draws its own top line; the one of the first row falls together with the edge of the card. */
@Composable
fun ListGroup(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.outer)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(Radius.outer)), content = content)

@Composable
private fun RowBody(icon: Glyph?, title: String, subtitle: String?, value: String?, tone: Tone, faded: Boolean, bar: (@Composable () -> Unit)?, end: @Composable () -> Unit) {
    val below = largeText && (value?.length ?: 0) > 8
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(Space.m, Space.xs), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        icon?.let { Box(Modifier.size(36.dp).clip(RoundedCornerShape(Radius.inner)).background(c.elevated), Alignment.Center) { Icon(it, 20.dp, if (faded) c.textDisabled else tone.ink()) } }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (faded) c.textDisabled else c.textHigh, style = Type.row)
            subtitle?.let { Text(it, color = if (tone == Tone.ORANGE) c.orange else c.textMedium, style = Type.caption) }
            if (below) Text(value!!, color = c.textMedium, style = Type.bodyS)
            bar?.let { Box(Modifier.padding(top = Space.xs, bottom = Space.xxs)) { it() } }
        }
        if (value != null && !below) Text(value, Modifier.widthIn(max = 168.dp), c.textMedium, style = Type.bodyS, textAlign = TextAlign.End)
        end()
    }
}

@Composable private fun Modifier.topLine(): Modifier { val line = c.border; return drawWithContent { drawContent(); drawLine(line, Offset(0f, 0.5.dp.toPx()), Offset(size.width, 0.5.dp.toPx()), 1.dp.toPx()) } }

/** A setting, a destination or a fact. Without [onClick] it is a fact: no chevron, nothing to press. */
@Composable
fun ListRow(icon: Glyph?, title: String, subtitle: String? = null, value: String? = null, tone: Tone = Tone.TEAL, enabled: Boolean = true, bar: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    if (onClick == null) Box(Modifier.topLine().semantics(mergeDescendants = true) {}) { RowBody(icon, title, subtitle, value, tone, false, bar) {} }
    else Press(onClick, Modifier.fillMaxWidth().topLine(), 0.dp, enabled = enabled, insideRing = true) { RowBody(icon, title, subtitle, value, tone, !enabled, bar) { Icon(Glyph.CHEVRON_RIGHT, 20.dp, if (enabled) c.textLow else c.textDisabled) } }
}

/** Only the switch can be pressed, not the row. It counts for its visible height, so the row is as high as any other; it can be touched over 48 dp. */
@Composable
fun SwitchRow(icon: Glyph?, title: String, on: Boolean, subtitle: String? = null, enabled: Boolean = true, set: (Boolean) -> Unit) =
    Box(Modifier.topLine()) { RowBody(icon, title, subtitle, null, Tone.TEAL, false, null) { Box(Modifier.countsAs(32.dp)) { Switch(on, title, enabled, set) } } }

@Composable
fun OptionCard(icon: Glyph?, title: String, description: String?, on: Boolean, enabled: Boolean = true, choose: () -> Unit) =
    Press(choose, Modifier.fillMaxWidth().heightIn(min = 72.dp), Radius.outer, if (on) selectedFill() else c.surface, c.elevated, if (on) c.teal else c.border, 1.5.dp, if (on) c.glowSoft to 20.dp else null, enabled, Role.RadioButton, on) {
        Row(Modifier.fillMaxWidth().padding(Space.m, Space.s), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
            icon?.let { Icon(it, tint = if (on) c.teal else c.textMedium) }
            Column(Modifier.weight(1f)) { Text(title, style = Type.label); description?.let { Text(it, color = c.textMedium, style = Type.caption) } }
            Box(Modifier.size(22.dp).border(2.dp, if (on) c.teal else c.borderStrong, CircleShape), Alignment.Center) { if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(c.teal)) }
        }
    }

// --- bars and sheets ---

/** Title centred, one action at most on each side; their icons line up with the edges of the cards. [wordmark] is the app name in tracked capitals; half of the tracking after the last letter is taken back. */
@Composable
fun TopBar(title: String, wordmark: Boolean = false, back: (() -> Unit)? = null, close: Boolean = false, action: (@Composable () -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.offset(x = -Space.ghost).size(48.dp)) { back?.let { IconButton(if (close) Glyph.X else Glyph.ARROW_LEFT, t(if (close) S.action_close else S.action_back), rank = IconRank.GHOST, onClick = it) } }
        if (wordmark) Text(title.uppercase(), Modifier.weight(1f).offset(x = 5.dp).semantics { heading(); contentDescription = title }, style = Type.wordmark, textAlign = TextAlign.Center, maxLines = 1, autoSize = TextAutoSize.StepBased(12.sp, 20.sp, 0.5.sp))
        else Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.h3, textAlign = TextAlign.Center)
        Box(Modifier.offset(x = Space.ghost).size(48.dp)) { action?.invoke() }
    }

data class Destination<T>(val value: T, val icon: Glyph, val label: String)

@Composable
fun <T> BottomNav(items: List<Destination<T>>, now: T, modifier: Modifier = Modifier, go: (T) -> Unit) {
    val name = t(S.nav_main)
    val shape = RoundedCornerShape(Radius.outer)
    Row(modifier.fillMaxWidth().height(72.dp).elevation3(Radius.outer).clip(shape).background(c.elevated).border(1.dp, c.border, shape).padding(horizontal = Space.xs).selectableGroup().semantics { contentDescription = name }) {
        items.forEach { d ->
            val on = d.value == now
            val ink by animateColorAsState(if (on) c.teal else c.textMedium, quick(), label = "tab")
            Press({ go(d.value) }, Modifier.weight(1f).fillMaxHeight(), Radius.outer, pressed = Color.Transparent, role = Role.Tab, selected = on, insideRing = true) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                    LevelIcon(d.icon, ink); OneLine(d.label, (if (on) Type.labelS.copy(fontWeight = Type.label.fontWeight) else Type.labelS).fixed(), ink)
                }
            }
        }
    }
}

/** Every sheet is built the same: title and close, at most a line of text, the choice, one action. */
@Composable
fun Sheet(title: String, close: () -> Unit, text: String? = null, action: String? = null, enabled: Boolean = true, icon: Glyph? = null, onAction: () -> Unit = {}, content: (@Composable ColumnScope.() -> Unit)? = null) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(close, sheetState = state, shape = RoundedCornerShape(topStart = Radius.outer, topEnd = Radius.outer), containerColor = c.elevated, contentColor = c.textHigh, scrimColor = c.scrim, tonalElevation = 0.dp, dragHandle = null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Space.m, end = Space.m, top = Space.xs, bottom = Space.l), Arrangement.spacedBy(Space.m)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.h2)
                    IconButton(Glyph.X, t(S.action_close), Modifier.offset(x = Space.ghost), IconRank.GHOST, onClick = close)
                }
                text?.let { Text(it, color = c.textMedium, style = Type.bodyS) }
            }
            content?.invoke(this)
            action?.let { Button(it, Modifier.fillMaxWidth(), icon = icon, large = true, enabled = enabled, onClick = onAction) }
        }
    }
}

data class Choice<T>(val value: T, val title: String, val description: String? = null, val icon: Glyph? = null)

/** A sheet with options that take effect on "Apply". */
@Composable
fun <T> ChoiceSheet(title: String, text: String?, options: List<Choice<T>>, now: T?, close: () -> Unit, enabled: Boolean = true, action: String = t(S.action_apply), apply: (T) -> Unit) {
    var chosen by remember { mutableStateOf(now) }
    Sheet(title, close, text, action, enabled && chosen != null, onAction = { chosen?.let(apply); close() }) {
        Column(Modifier.selectableGroup().semantics { contentDescription = title }, Arrangement.spacedBy(Space.m)) {
            options.forEach { o -> OptionCard(o.icon, o.title, o.description, chosen == o.value) { chosen = o.value } }
        }
    }
}

/** A screen under the status bar: bar on top, then a column that scrolls behind the floating navigation. */
@Composable
fun Page(bar: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = Space.m)) {
    bar()
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = Space.xs, bottom = LocalBottom.current), Arrangement.spacedBy(Space.m), content = content)
}

/** Space at the end of a screen, so its last card can scroll clear of the navigation. */
val LocalBottom = compositionLocalOf { 24.dp }

/** The scooter with its light under it. As large as what is drawn, without the empty edge an icon has, so it lines up like everything else. */
@Composable fun Art(width: Dp, modifier: Modifier = Modifier) {
    val teal = c.teal; val glow = c.glow
    // The drawing covers 1.55 to 22.45 by 3.55 to 20.45 of the 24 units of the icon.
    val u = width / 20.9f
    Box(modifier.size(width, u * 16.9f + 11.dp)) {
        Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(u * -1.55f, u * -3.55f)) { Icon(Glyph.SCOOTER, u * 24, c.borderStrong, stroke = 0.9f) }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.87f).height(3.dp).glow(glow, 24.dp, 2.dp).background(teal, RoundedCornerShape(2.dp)))
    }
}
