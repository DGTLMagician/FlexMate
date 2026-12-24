package app.flexmate.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.flexmate.data.LatLon
import app.flexmate.data.Sample
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.*
import org.maplibre.android.maps.*
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*

/** What the map shows on top of the streets. Anything can be left out. */
data class MapContent(
    val routes: List<List<LatLon>> = emptyList(),
    /** A ride coloured by speed: quiet where it was slow, bright teal where it was fast. */
    val track: List<Sample> = emptyList(), val topSpeed: Double = 25.0,
    val start: LatLon? = null, val parked: LatLon? = null, val here: LatLon? = null, val me: LatLon? = null,
)

/** Moves the map: to one point, or so that all [points] fit. A new object is a new move. */
class Focus(val points: List<LatLon>, val animate: Boolean = true)

/**
 * Streets from OpenFreeMap in the colours of the theme: surface land, border roads, names no brighter than text-low.
 * The style itself is in the app, so without internet the route still shows, on an empty background.
 */
private fun style(p: Palette): String {
    fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
    val land = hex(p.surface); val road = hex(p.border); val name = hex(p.textLow); val water = hex(p.bg); val green = hex(p.elevated)
    fun width(a: Double, b: Double) = """{"line-color":"$road","line-width":["interpolate",["exponential",1.5],["zoom"],8,$a,18,$b]}"""
    fun roads(id: String, classes: String, from: Int, paint: String) =
        """{"id":"$id","type":"line","source":"m","source-layer":"transportation","minzoom":$from,"filter":["match",["get","class"],[$classes],true,false],"layout":{"line-cap":"round","line-join":"round"},"paint":$paint}"""
    fun names(id: String, layer: String, from: Int, filter: String, layout: String) =
        """{"id":"$id","type":"symbol","source":"m","source-layer":"$layer","minzoom":$from,"filter":$filter,"layout":{"text-font":["Noto Sans Regular"],"text-field":["coalesce",["get","name:latin"],["get","name"]],$layout},"paint":{"text-color":"$name","text-halo-color":"$land","text-halo-width":1.5}}"""
    return """{"version":8,"glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf","sources":{"m":{"type":"vector","url":"https://tiles.openfreemap.org/planet"}},"layers":[""" + listOf(
        """{"id":"land","type":"background","paint":{"background-color":"$land"}}""",
        """{"id":"green","type":"fill","source":"m","source-layer":"landcover","filter":["match",["get","class"],["wood","grass"],true,false],"paint":{"fill-color":"$green"}}""",
        """{"id":"park","type":"fill","source":"m","source-layer":"park","paint":{"fill-color":"$green"}}""",
        """{"id":"water","type":"fill","source":"m","source-layer":"water","paint":{"fill-color":"$water"}}""",
        """{"id":"stream","type":"line","source":"m","source-layer":"waterway","paint":{"line-color":"$water","line-width":2}}""",
        """{"id":"building","type":"fill","source":"m","source-layer":"building","minzoom":14,"paint":{"fill-color":"$green"}}""",
        roads("path", "\"path\",\"track\",\"service\"", 13, width(0.3, 5.0)), roads("rail", "\"rail\",\"transit\"", 11, """{"line-color":"$road","line-width":1,"line-dasharray":[4,3]}"""),
        roads("minor", "\"minor\",\"tertiary\"", 11, width(0.5, 14.0)), roads("major", "\"secondary\",\"primary\",\"trunk\",\"motorway\"", 5, width(1.0, 24.0)),
        names("street", "transportation_name", 14, "[\"has\",\"name\"]", "\"symbol-placement\":\"line\",\"text-size\":12"),
        names("place", "place", 4, "[\"match\",[\"get\",\"class\"],[\"city\",\"town\",\"village\",\"suburb\",\"neighbourhood\"],true,false]", "\"text-size\":[\"match\",[\"get\",\"class\"],\"city\",16,\"town\",14,12]"),
    ).joinToString(",") + "]}"
}

private fun point(l: LatLon) = Point.fromLngLat(l.lon, l.lat)
private fun one(l: LatLon?) = FeatureCollection.fromFeatures(listOfNotNull(l?.let { Feature.fromGeometry(point(it)) }))

/** The parking pin: teal with an eye in on-teal. */
private fun pin(p: Palette, density: Float): Bitmap {
    val b = createBitmap((32 * density).toInt(), (44 * density).toInt())
    Canvas(b).apply {
        scale(density, density)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.teal.toArgb() }
        drawPath(PathParser.createPathFromPathData("M16 43C-3 20-1 1 16 1S35 20 16 43Z"), paint)
        drawCircle(16f, 17f, 6f, paint.apply { color = p.onTeal.toArgb() })
    }
    return b
}

private fun prepare(s: Style, p: Palette, density: Float) {
    fun circle(id: String, r: Float, fill: Color, edge: Color) {
        s.addSource(GeoJsonSource(id, one(null)))
        s.addLayer(CircleLayer(id, id).withProperties(circleRadius(r), circleColor(fill.toArgb()), circleStrokeWidth(4f), circleStrokeColor(edge.toArgb())))
    }
    val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    s.addSource(GeoJsonSource("routes", FeatureCollection.fromFeatures(emptyList()))); s.addSource(GeoJsonSource("track", FeatureCollection.fromFeatures(emptyList())))
    s.addSource(GeoJsonSource("trail", FeatureCollection.fromFeatures(emptyList())))
    for (id in listOf("routes", "trail")) s.addLayer(LineLayer("$id-glow", id).withProperties(*round, lineWidth(16f), lineBlur(12f), lineColor(p.teal.toArgb()), lineOpacity(if (p.light) 0.22f else 0.38f)))
    s.addLayer(LineLayer("routes", "routes").withProperties(*round, lineWidth(5f), lineColor(p.teal.toArgb())))
    s.addLayer(LineLayer("track", "track").withProperties(*round, lineWidth(5f), lineColor(interpolate(linear(), get("part"),
        stop(0f, color(p.borderStrong.toArgb())), stop(0.5f, color(p.tealDark.toArgb())), stop(1f, color(p.teal.toArgb()))))))
    circle("start", 5f, p.bg, p.teal)
    circle("me", 7f, p.teal, p.textHigh)
    s.addImage("pin", pin(p, density))
    s.addSource(GeoJsonSource("parked", one(null)))
    s.addLayer(SymbolLayer("parked", "parked").withProperties(iconImage("pin"), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
    circle("here", 7f, p.textHigh, p.onTeal)
}

private fun fill(s: Style, m: MapContent) {
    fun set(id: String, f: FeatureCollection) = s.getSourceAs<GeoJsonSource>(id)?.setGeoJson(f)
    set("routes", FeatureCollection.fromFeatures(m.routes.filter { it.size >= 2 }.map { r -> Feature.fromGeometry(LineString.fromLngLats(r.map(::point))) }))
    val top = m.topSpeed.coerceAtLeast(5.0)
    // A gap in the recording is a gap in the line.
    val joined = m.track.zipWithNext().filter { (a, b) -> b.time - a.time <= 30_000 }
    // The glow is one shape: overlapping see-through pieces would show as beads.
    val pieces = mutableListOf<MutableList<Point>>()
    joined.forEachIndexed { i, (a, b) ->
        if (i == 0 || joined[i - 1].second !== a) pieces += mutableListOf(Point.fromLngLat(a.lon!!, a.lat!!))
        pieces.last() += Point.fromLngLat(b.lon!!, b.lat!!)
    }
    set("trail", FeatureCollection.fromFeatures(pieces.map { Feature.fromGeometry(LineString.fromLngLats(it)) }))
    set("track", FeatureCollection.fromFeatures(joined.map { (a, b) ->
        Feature.fromGeometry(LineString.fromLngLats(listOf(Point.fromLngLat(a.lon!!, a.lat!!), Point.fromLngLat(b.lon!!, b.lat!!)))).apply { addNumberProperty("part", (b.speedKmh / top).coerceIn(0.0, 1.0)) }
    }))
}

@Composable
fun MapBox(content: MapContent, look: Focus?, modifier: Modifier, padding: PaddingValues = PaddingValues(40.dp), credit: PaddingValues = PaddingValues(Space.xs)) {
    val context = LocalContext.current
    val p = c
    val density = context.resources.displayMetrics.density
    // Drawn as a texture, so the rounded corners of the card apply to the map as well.
    val view = remember { MapLibre.getInstance(context); MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).attributionEnabled(false).logoEnabled(false).compassEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false).foregroundLoadColor(p.surface.toArgb())).apply { onCreate(null) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart(); Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause(); Lifecycle.Event.ON_STOP -> view.onStop(); else -> Unit
            }
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o); view.onPause(); view.onStop(); view.onDestroy() }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var ready by remember { mutableStateOf<Style?>(null) }
    LaunchedEffect(view) { view.getMapAsync { map = it } }
    LaunchedEffect(map, p) { ready = null; map?.setStyle(Style.Builder().fromJson(style(p))) { prepare(it, p, density); ready = it } }
    LaunchedEffect(ready, content.routes, content.track) { ready?.takeIf { it.isFullyLoaded }?.let { fill(it, content) } }
    LaunchedEffect(ready, content.start, content.parked, content.here, content.me) {
        val s = ready?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        listOf("start" to content.start, "parked" to content.parked, "here" to content.here, "me" to content.me).forEach { (id, at) -> s.getSourceAs<GeoJsonSource>(id)?.setGeoJson(one(at)) }
    }
    LaunchedEffect(map, look) {
        val m = map ?: return@LaunchedEffect
        val to = look?.points?.map { LatLng(it.lat, it.lon) }?.ifEmpty { null } ?: return@LaunchedEffect
        fun px(d: androidx.compose.ui.unit.Dp) = (d.value * density).toInt()
        val dir = androidx.compose.ui.unit.LayoutDirection.Ltr
        val l = px(padding.calculateLeftPadding(dir)); val t = px(padding.calculateTopPadding()); val r = px(padding.calculateRightPadding(dir)); val b = px(padding.calculateBottomPadding())
        val move = if (to.distinct().size >= 2) CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(to).build(), l, t, r, b)
            else CameraUpdateFactory.newCameraPosition(org.maplibre.android.camera.CameraPosition.Builder().target(to[0]).zoom(15.0).padding(0.0, 0.0, 0.0, (b - t).coerceAtLeast(0).toDouble()).build())
        // The view needs its size before a route can be fitted into it.
        view.post { if (look.animate) m.easeCamera(move, 180) else m.moveCamera(move) }
    }
    val links = LocalUriHandler.current
    Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        Text("OpenFreeMap © OpenMapTiles © OpenStreetMap", Modifier.align(Alignment.BottomStart).padding(credit).clip(RoundedCornerShape(Radius.inner)).background(c.surface.copy(alpha = 0.8f))
            .clickable { runCatching { links.openUri("https://www.openstreetmap.org/copyright") } }.padding(Space.xs, Space.xxs), c.textMedium, style = Type.caption.fixed())
    }
}
