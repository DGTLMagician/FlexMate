package app.flexmate.ui

import android.content.Context
import android.content.Intent
import android.graphics.*
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import app.flexmate.Look
import app.flexmate.R
import app.flexmate.R.string as S
import app.flexmate.data.Ride
import app.flexmate.data.Sample
import app.flexmate.ride.RouteShape
import app.flexmate.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private suspend fun send(c: Context, name: String, type: String, write: (File) -> Unit) {
    val f = withContext(Dispatchers.IO) { File(c.cacheDir, "export").apply { mkdirs() }.resolve(name).apply(write) }
    val uri = FileProvider.getUriForFile(c, "app.flexmate.files", f)
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

suspend fun shareText(c: Context, name: String, type: String, text: () -> String) = send(c, name, type) { it.writeText(text()) }
suspend fun shareImage(c: Context, name: String, image: Bitmap) = send(c, name, "image/png") { f -> f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }

/** Pictures to share, in the theme the rider uses. A ride shows the shape of its route but no map, so not where it was. */
class ShareCard private constructor(c: Context, private val p: Palette) {
    private val image = createBitmap(W, H)
    private val g = Canvas(image)
    private val exo = ResourcesCompat.getFont(c, R.font.exo2)
    private val sans = ResourcesCompat.getFont(c, R.font.montserrat)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    init { g.drawColor(p.bg.toArgb()) }

    private fun write(s: String, x: Float, y: Float, size: Float, color: Int = p.textHigh.toArgb(), read: Boolean = false, weight: Int = if (read) 500 else 600, align: Paint.Align = Paint.Align.LEFT, spacing: Float = 0f) {
        ink.reset(); ink.isAntiAlias = true
        ink.typeface = if (read) sans else exo; ink.fontVariationSettings = "'wght' $weight"
        ink.textSize = size; ink.color = color; ink.textAlign = align; ink.letterSpacing = spacing
        while (ink.measureText(s) > W - 2 * M) ink.textSize *= 0.95f
        g.drawText(s, x, y, ink)
    }

    private fun panel(top: Float, bottom: Float) {
        ink.reset(); ink.isAntiAlias = true
        val box = RectF(M, top, W - M, bottom)
        ink.color = p.surface.toArgb(); g.drawRoundRect(box, 44f, 44f, ink)
        ink.style = Paint.Style.STROKE; ink.strokeWidth = 3f; ink.color = p.border.toArgb(); g.drawRoundRect(box, 44f, 44f, ink)
    }

    private fun head(title: String) {
        write("FLEXMATE", M, 130f, 44f, spacing = 0.5f)
        write(title, W - M, 128f, 36f, p.textMedium.toArgb(), read = true, align = Paint.Align.RIGHT)
    }

    private fun figures(items: List<Figure>) {
        panel(1040f, 1270f)
        val w = (W - 2 * M) / items.size
        items.forEachIndexed { i, f ->
            val x = M + w * (i + 0.5f)
            if (i > 0) { ink.reset(); ink.color = p.border.toArgb(); ink.strokeWidth = 3f; g.drawLine(M + w * i, 1090f, M + w * i, 1220f, ink) }
            write("${f.value} ${f.unit}".trim(), x, 1158f, 52f, align = Paint.Align.CENTER)
            write(f.label, x, 1212f, 32f, p.textMedium.toArgb(), read = true, align = Paint.Align.CENTER)
        }
    }

    private fun lit(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    private fun route(ride: Ride, samples: List<Sample>) {
        panel(200f, 1000f)
        val track = samples.filter { it.lat != null && it.lon != null }
        val shape = RouteShape.normalise(track.map { it.lat!! to it.lon!! })
        val box = RectF(230f, 290f, 850f, 910f)
        if (shape.isEmpty()) { write(km1(ride.distanceKm), W / 2f, 660f, 180f, align = Paint.Align.CENTER, weight = 700); return }
        val top = ride.maxSpeedKmh.coerceAtLeast(5.0)
        fun x(i: Int) = box.left + shape[i].first * box.width()
        fun y(i: Int) = box.top + shape[i].second * box.height()
        fun joined(i: Int) = track[i].time - track[i - 1].time <= 30_000
        // One path for the glow: overlapping see-through pieces would show as rings.
        val whole = Path().apply { moveTo(x(0), y(0)); for (i in 1..shape.lastIndex) if (joined(i)) lineTo(x(i), y(i)) else moveTo(x(i), y(i)) }
        g.drawPath(whole, lit().apply { strokeWidth = 14f; color = p.teal.toArgb(); maskFilter = BlurMaskFilter(26f, BlurMaskFilter.Blur.NORMAL); alpha = if (p.light) 90 else 150 })
        val line = lit().apply { strokeWidth = 14f }
        for (i in 1..shape.lastIndex) if (joined(i)) { line.color = tone((track[i].speedKmh / top).toFloat()); g.drawLine(x(i - 1), y(i - 1), x(i), y(i), line) }
        ink.reset(); ink.isAntiAlias = true
        ink.color = p.bg.toArgb(); g.drawCircle(x(0), y(0), 16f, ink)
        g.drawCircle(x(0), y(0), 16f, lit().apply { strokeWidth = 9f; color = p.teal.toArgb() })
    }

    private fun chart(bars: List<Pair<String, Double>>) {
        panel(200f, 1000f)
        val top = bars.maxOf { it.second }.coerceAtLeast(0.001); val best = bars.indices.maxBy { bars[it].second }
        val left = M + 50; val w = (W - 2 * left) / bars.size
        val base = 890f; val high = 560f
        ink.reset(); ink.color = p.border.toArgb(); ink.strokeWidth = 3f
        for (i in 0..3) (base - high * i / 3).let { g.drawLine(left, it, W - left, it, ink) }
        bars.forEachIndexed { i, (label, v) ->
            val x = left + w * (i + 0.5f); val half = minOf(w * 0.36f, 42f); val y = base - (v / top * high).toFloat().coerceAtLeast(8f)
            val bar = Path().apply { addRoundRect(RectF(x - half, y, x + half, base), floatArrayOf(20f, 20f, 20f, 20f, 0f, 0f, 0f, 0f), Path.Direction.CW) }
            ink.reset(); ink.isAntiAlias = true; ink.color = (if (i == best && v > 0) p.teal else p.tealDark).toArgb(); g.drawPath(bar, ink)
            if (i == best && v > 0) write(n1(v), x, y - 22f, 34f, align = Paint.Align.CENTER)
            write(label, x, base + 58f, 30f, (if (i == best) p.textHigh else p.textMedium).toArgb(), read = true, align = Paint.Align.CENTER)
        }
    }

    private fun tone(f: Float): Int {
        val (a, b, u) = if (f < 0.5f) Triple(p.borderStrong, p.tealDark, f * 2) else Triple(p.tealDark, p.teal, f * 2 - 1)
        return androidx.compose.ui.graphics.lerp(a, b, u.coerceIn(0f, 1f)).toArgb()
    }

    companion object {
        private const val W = 1080
        private const val H = 1350
        private const val M = 80f
        private fun new(c: Context) = ShareCard(c, if (Look.light) Light else Dark)

        fun ride(c: Context, ride: Ride, samples: List<Sample>): Bitmap = new(c).run {
            head(moment(ride.start)); route(ride, samples); figures(rideFigures(ride.distanceKm, ride.movingMs, t(S.data_distance))); image
        }
        fun period(c: Context, title: String, items: List<Figure>, bars: List<Pair<String, Double>>): Bitmap = new(c).run { head(title); chart(bars); figures(items); image }
    }
}
