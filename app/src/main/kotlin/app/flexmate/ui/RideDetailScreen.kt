package app.flexmate.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.*
import app.flexmate.protocol.Gear
import kotlinx.coroutines.*

@Composable
fun RideDetailScreen(id: Long, close: () -> Unit) {
    val context = LocalContext.current
    val dao = (context.applicationContext as App).db.rides()
    val scope = rememberCoroutineScope()
    val data by produceState<Pair<Ride, List<Sample>>?>(null, id) { dao.ride(id)?.let { value = it to dao.samples(id) } ?: close() }
    var confirm by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    val (ride, samples) = data ?: return
    val track = remember(samples) { samples.filter { it.lat != null && it.lon != null } }
    val focus = remember(track) { Focus(track.map { LatLon(it.lat!!, it.lon!!) }, animate = false) }
    var at by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    // The whole ride in about fifteen seconds, however long it was.
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        if (at >= samples.lastIndex) at = 0
        val first = at; val t0 = withFrameMillis { it }
        while (at < samples.lastIndex) at = (first + withFrameMillis { it - t0 } * samples.size / 15_000).toInt().coerceAtMost(samples.lastIndex)
        playing = false
    }

    Page({ TopBar(moment(ride.start), back = close) { IconButton(Glyph.SHARE_2, t(S.action_export), rank = IconRank.GHOST) { export = true } } }) {
        StatsCard(t(S.data_ride_stats), rideFigures(ride.distanceKm, ride.movingMs, t(S.data_distance)))
        val here = samples.getOrNull(at)
        val shape = RoundedCornerShape(Radius.outer)
        if (track.size >= 2) Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            val spot = here?.let { h -> track.lastOrNull { it.time <= h.time } ?: track.first() }
            MapBox(MapContent(track = track, topSpeed = ride.maxSpeedKmh, start = track.first().run { LatLon(lat!!, lon!!) }, here = spot?.run { LatLon(lat!!, lon!!) }), focus, Modifier.fillMaxWidth().height(320.dp).clip(shape).border(1.dp, c.border, shape))
            // What the colours of the route mean.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.xs), Alignment.CenterVertically) {
                Text("0", color = c.textMedium, style = Type.caption)
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(c.borderStrong, c.tealDark, c.teal))))
                Text(speed0(ride.maxSpeedKmh), color = c.textMedium, style = Type.caption)
            }
        } else ListGroup { ListRow(Glyph.ROUTE, t(S.ride_no_route), t(S.ride_no_route_sub)) }

        if (here != null && samples.size >= 3) Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(if (playing) Glyph.PAUSE else Glyph.PLAY, t(if (playing) S.ride_pause else S.ride_replay), rank = IconRank.FILLED) { playing = !playing }
                Stat(Figure(null, n0(Look.distance(here.speedKmh)), Look.speedUnit, t(S.data_speed)), Modifier.weight(1f))
                Stat(Figure(null, n0(here.powerW), "W", t(S.data_power)), Modifier.weight(1f))
                Stat(Figure(null, "${here.battery}%", "", t(S.data_battery)), Modifier.weight(1f))
            }
            Spacer(Modifier.height(Space.m))
            Slider(at.toFloat(), 0f..samples.lastIndex.toFloat(), t(S.ride_moment)) { playing = false; at = it.toInt() }
        }
        Chart(t(S.data_speed), Look.speedUnit, samples, at, { playing = false; at = it }) { Look.distance(it.speedKmh) }
        Chart(t(S.data_power), "W", samples, at, { playing = false; at = it }) { it.powerW }

        Section(t(S.ride_numbers)) {
            ListGroup {
                ride.gear?.let { g -> Gear.entries.getOrNull(g) }?.let { ListRow(Glyph.SLIDERS_HORIZONTAL, t(S.mode_title), value = gearName(it)) }
                ListRow(Glyph.GAUGE, t(S.data_fastest), value = speed1(ride.maxSpeedKmh))
                ListRow(Glyph.CLOCK, t(S.ride_total_time), value = "${hm(ride.end - ride.start)} h")
                ListRow(Glyph.BATTERY_MEDIUM, t(S.data_battery), value = "${ride.batteryStart}% – ${ride.batteryEnd}%")
                ListRow(Glyph.ZAP, t(S.ride_energy), value = "${n0(ride.energyWh)} Wh")
                ride.whPerKm?.let { ListRow(Glyph.LEAF, t(S.data_usage), value = "${n1(usage(it))} $usageUnit") }
                ListRow(Glyph.RECYCLE, t(S.ride_recovered), value = "${n1(ride.regenWh)} Wh")
                ListRow(Glyph.THERMOMETER, t(S.ride_controller_max), value = "${ride.maxControllerTemp} °C")
                ListRow(Glyph.THERMOMETER, t(S.ride_motor_max), value = "${ride.maxMotorTemp} °C")
            }
            Button(t(S.ride_delete), Modifier.fillMaxWidth(), Rank.TERTIARY, Glyph.TRASH_2) { confirm = true }
        }
    }

    if (confirm) Sheet(t(S.ride_delete), { confirm = false }, t(S.ride_delete_text), t(S.action_remove), icon = Glyph.TRASH_2, onAction = { scope.launch { dao.delete(id); close() } })
    if (export) ChoiceSheet(t(S.export_title), t(S.export_ride_text), listOfNotNull(
        Choice(ExportAs.IMAGE, t(S.export_image), t(S.export_image_sub), Glyph.IMAGE), Choice(ExportAs.GPX, t(S.export_gpx), t(S.export_gpx_sub), Glyph.ROUTE).takeIf { track.isNotEmpty() },
        Choice(ExportAs.CSV, t(S.export_csv), t(S.export_csv_sub), Glyph.CHART_COLUMN)), ExportAs.IMAGE, { export = false }, action = t(S.action_share)) { kind ->
        scope.launch {
            when (kind) {
                ExportAs.IMAGE -> shareImage(context, "ride-$id.png", withContext(Dispatchers.Default) { ShareCard.ride(context, ride, samples) })
                ExportAs.GPX -> shareText(context, "ride-$id.gpx", "application/gpx+xml") { Export.gpx(listOf(ride to samples)) }
                ExportAs.CSV -> shareText(context, "ride-$id.csv", "text/csv") { Export.csv(listOf(ride)) }
            }
        }
    }
}

/** Touch or drag to pick a moment; the map and the figures follow. */
@Composable
private fun Chart(title: String, unit: String, samples: List<Sample>, at: Int, pick: (Int) -> Unit, value: (Sample) -> Double) {
    if (samples.size < 3) return
    val color = c.teal
    val grid = c.border; val cursor = c.textHigh
    val v = remember(samples) { samples.map(value) }
    val top = maxOf(v.max(), 1.0); val low = minOf(v.min(), 0.0)
    val t0 = samples.first().time; val span = (samples.last().time - t0).coerceAtLeast(1).toFloat()
    val picked by rememberUpdatedState(pick)
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = Type.h3)
            Text(t(S.ride_max, "${n0(top)} $unit"), color = c.textMedium, style = Type.caption)
        }
        Canvas(Modifier.fillMaxWidth().height(130.dp).padding(top = Space.s).pointerInput(samples) {
            fun find(x: Float) { val time = t0 + (x / size.width * span).toLong(); picked(samples.binarySearchBy(time) { it.time }.let { if (it < 0) -it - 1 else it }.coerceIn(0, samples.lastIndex)) }
            detectHorizontalDragGestures(onDragStart = { find(it.x) }) { change, _ -> find(change.position.x) }
        }.pointerInput(samples) {
            detectTapGestures { o -> val time = t0 + (o.x / size.width * span).toLong(); picked(samples.binarySearchBy(time) { it.time }.let { if (it < 0) -it - 1 else it }.coerceIn(0, samples.lastIndex)) }
        }) {
            fun y(d: Double) = (size.height * (1 - (d - low) / (top - low))).toFloat()
            fun x(i: Int) = size.width * (samples[i].time - t0) / span
            drawLine(grid, Offset(0f, y(0.0)), Offset(size.width, y(0.0)))
            val line = Path(); val area = Path()
            samples.indices.forEach { i ->
                // A gap in the data is a gap in the line.
                val gap = i == 0 || samples[i].time - samples[i - 1].time > 10_000
                if (gap) {
                    if (i > 0) { area.lineTo(x(i - 1), y(0.0)); area.close() }
                    line.moveTo(x(i), y(v[i])); area.moveTo(x(i), y(0.0)); area.lineTo(x(i), y(v[i]))
                } else { line.lineTo(x(i), y(v[i])); area.lineTo(x(i), y(v[i])) }
            }
            area.lineTo(x(samples.lastIndex), y(0.0)); area.close()
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.03f))))
            drawPath(line, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
            val i = at.coerceIn(0, samples.lastIndex)
            drawLine(cursor.copy(alpha = 0.5f), Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx())
            drawCircle(cursor, 5.dp.toPx(), Offset(x(i), y(v[i]))); drawCircle(color, 3.dp.toPx(), Offset(x(i), y(v[i])))
        }
    }
}
