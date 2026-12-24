package app.flexmate.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.*
import app.flexmate.ride.*
import app.flexmate.ride.Badge as Milestone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

private const val PAGE = 20
enum class ExportAs { IMAGE, GPX, CSV }

private fun Span.title() = t(when (this) { Span.WEEK -> S.data_this_week; Span.MONTH -> S.data_this_month; Span.YEAR -> S.data_this_year; Span.ALL -> S.data_all_rides })

/** Labels under the bars: weekdays, the first day of each week, or months. */
private fun labels(bars: List<Stats.Bar>, span: Span) = bars.map { b ->
    when (span) {
        Span.WEEK -> t(S.data_days).split(" ")[b.from.dayOfWeek.value - 1]
        Span.MONTH -> "${b.from.dayOfMonth}–${minOf(b.from.lengthOfMonth(), b.from.dayOfMonth + 7 - b.from.dayOfWeek.value)}"
        else -> DateTimeFormatter.ofPattern("LLLLL", Look.locale).format(b.from).uppercase(Look.locale)
    } to Look.distance(b.km)
}

@Composable
fun RidesScreen(step: ScooterController, rides: List<Ride>, stats: Stats, open: (Long) -> Unit, milestones: () -> Unit) {
    val context = LocalContext.current
    val dao = (context.applicationContext as App).db.rides()
    val scope = rememberCoroutineScope()
    var span by rememberSaveable { mutableStateOf(Span.WEEK) }
    var export by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable(span) { mutableIntStateOf(PAGE) }
    val inSpan = remember(stats, span) { stats.ridesIn(span) }
    val bars = stats.bars(span)
    val figures = rideFigures(inSpan.sumOf { it.distanceKm }, inSpan.sumOf { it.movingMs }, t(S.data_distance))

    Page({ TopBar(t(S.nav_rides)) { IconButton(Glyph.SHARE_2, t(S.action_export), rank = IconRank.GHOST, enabled = inSpan.isNotEmpty()) { export = true } } }) {
        Segmented(listOf(Span.WEEK to t(S.data_week), Span.MONTH to t(S.data_month), Span.YEAR to t(S.data_year), Span.ALL to t(S.data_all)), span, t(S.nav_rides)) { span = it }
        StatsCard(span.title(), figures)
        Card { BarChart(labels(bars, span), Look.distanceUnit, t(when (span) { Span.WEEK -> S.data_distance_per_day; Span.MONTH -> S.data_distance_per_week; else -> S.data_distance_per_month })) }
        if (stats.streak > 0 || stats.longest != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            if (stats.streak > 0) Badge(if (stats.streak == 1) t(S.data_streak_one) else t(S.data_streak, stats.streak), Tone.TEAL, Glyph.FLAME)
            stats.longest?.let { Badge(t(S.data_record, km1(it.distanceKm)), icon = Glyph.TROPHY) }
        }

        Section(t(S.data_recent_rides)) {
            if (inSpan.isEmpty()) ListGroup { ListRow(Glyph.ROUTE, t(S.data_no_rides), t(S.data_no_rides_sub)) }
            else {
                // A handful of rides is found by looking; a longer list gets a search field.
                if (inSpan.size > PAGE / 2) Field(search, t(S.data_search), Glyph.SEARCH) { search = it; show = PAGE }
                val hits = if (inSpan.size > PAGE / 2 && search.isNotBlank()) inSpan.filter { r -> "${moment(r.start)} ${line(r)}".contains(search.trim(), ignoreCase = true) } else inSpan
                ListGroup {
                    if (hits.isEmpty()) ListRow(Glyph.SEARCH, t(S.data_no_match))
                    hits.take(show).forEach { r -> ListRow(Glyph.CLOCK, moment(r.start), line(r)) { open(r.id) } }
                }
                if (hits.size > show) Button(t(S.data_more_rides), Modifier.fillMaxWidth(), Rank.TERTIARY) { show += PAGE }
            }
        }

        if (rides.isNotEmpty()) {
            Section(t(S.data_records)) {
                ListGroup {
                    stats.longest?.let { r -> ListRow(Glyph.ROUTE, t(S.data_longest), value = km1(r.distanceKm)) { open(r.id) } }
                    stats.fastest?.let { r -> ListRow(Glyph.GAUGE, t(S.data_fastest), value = speed1(r.maxSpeedKmh)) { open(r.id) } }
                    stats.thriftiest?.let { r -> ListRow(Glyph.LEAF, t(S.data_thriftiest), value = "${n1(usage(r.whPerKm!!))} $usageUnit") { open(r.id) } }
                    val done = remember(stats) { stats.badges().values }
                    ListRow(Glyph.TROPHY, t(S.milestones), value = "${done.count { it >= 1f }}/${done.size}", onClick = milestones)
                }
            }
            Section(span.title()) {
                ListGroup {
                    ListRow(Glyph.HASH, t(S.data_count), value = "${inSpan.size}")
                    val km = inSpan.sumOf { it.distanceKm }
                    if (km >= 0.1) ListRow(Glyph.ZAP, t(S.data_usage), value = "${n1(usage(inSpan.sumOf { it.energyWh } / km))} $usageUnit")
                }
            }
        }
    }

    if (export) ChoiceSheet(t(S.export_title), t(S.export_period_text), listOf(
        Choice(ExportAs.IMAGE, t(S.export_image), t(S.export_image_period_sub), Glyph.IMAGE), Choice(ExportAs.GPX, t(S.export_gpx), t(S.export_gpx_sub), Glyph.ROUTE), Choice(ExportAs.CSV, t(S.export_csv), t(S.export_csv_sub), Glyph.CHART_COLUMN),
    ), ExportAs.IMAGE, { export = false }, action = t(S.action_share)) { kind ->
        // Outlives this sheet; the drawing and the reading happen off the main thread.
        scope.launch {
            when (kind) {
                ExportAs.IMAGE -> shareImage(context, "rides.png", withContext(Dispatchers.Default) { ShareCard.period(context, span.title(), figures, labels(bars, span)) })
                ExportAs.GPX -> {
                    val tracks = inSpan.map { it to dao.samples(it.id) }.filter { (_, s) -> s.any { it.lat != null } }
                    if (tracks.isEmpty()) step.show(t(S.ride_no_route)) else shareText(context, "rides.gpx", "application/gpx+xml") { Export.gpx(tracks) }
                }
                ExportAs.CSV -> shareText(context, "rides.csv", "text/csv") { Export.csv(inSpan) }
            }
        }
    }
}

private fun line(r: Ride) = "${km1(r.distanceKm)} · ${hm(r.movingMs)} h" + if (r.demo) " · ${t(S.ride_demo)}" else ""

@Composable
fun MilestonesScreen(stats: Stats, back: () -> Unit) = Page({ TopBar(t(S.milestones), back = back) }) {
    ListGroup {
        stats.badges().entries.sortedByDescending { it.value }.forEach { (m, part) ->
            val (icon, name) = when (m) {
                Milestone.FIRST -> Glyph.SCOOTER to t(S.ms_first)
                Milestone.KM50 -> Glyph.ROAD to t(S.ms_total, km0(50.0)); Milestone.KM100 -> Glyph.ROAD to t(S.ms_total, km0(100.0))
                Milestone.KM500 -> Glyph.ROAD to t(S.ms_total, km0(500.0)); Milestone.KM1000 -> Glyph.ROAD to t(S.ms_total, km0(1000.0))
                Milestone.LONG10 -> Glyph.ROUTE to t(S.ms_long, km0(10.0)); Milestone.LONG25 -> Glyph.ROUTE to t(S.ms_long, km0(25.0))
                Milestone.STREAK5 -> Glyph.FLAME to t(S.ms_streak)
                Milestone.THRIFTY -> Glyph.LEAF to t(S.ms_thrifty, "${n0(usage(10.0))} $usageUnit")
                Milestone.EARLY -> Glyph.SUN to t(S.ms_early)
            }
            val done = part >= 1f
            ListRow(if (done) Glyph.TROPHY else icon, name, value = if (done) t(S.ms_done) else "${(part * 100).toInt()}%", tone = if (done) Tone.GREEN else Tone.TEAL, bar = if (done) null else ({ ProgressBar(part, name) }))
        }
    }
}
