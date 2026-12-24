package app.flexmate.ride

import app.flexmate.data.Ride
import java.time.*
import kotlin.math.cos
import kotlin.math.max

enum class Span { WEEK, MONTH, YEAR, ALL }

/** Everything the statistics screen shows, worked out from the stored rides. */
class Stats(private val rides: List<Ride>, private val today: LocalDate, private val zone: ZoneId) {
    data class Bar(val from: LocalDate, val km: Double)

    private fun Ride.day(): LocalDate = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    private fun first(p: Span): LocalDate? = when (p) {
        Span.WEEK -> today.with(DayOfWeek.MONDAY); Span.MONTH -> today.withDayOfMonth(1); Span.YEAR -> today.withDayOfYear(1); Span.ALL -> null
    }

    fun ridesIn(p: Span): List<Ride> = first(p)?.let { f -> rides.filter { it.day() >= f } } ?: rides

    /** Days of this week, weeks of this month, months of this year, or the last twelve months: never more than twelve bars. */
    fun bars(p: Span): List<Bar> {
        val monthly = p == Span.YEAR || p == Span.ALL
        val starts = when (p) {
            Span.WEEK -> first(p)!!.let { f -> List(7) { f.plusDays(it.toLong()) } }
            Span.MONTH -> first(p)!!.let { f -> (1..f.lengthOfMonth()).map(f::withDayOfMonth).filter { it.dayOfMonth == 1 || it.dayOfWeek == DayOfWeek.MONDAY } }
            Span.YEAR -> List(12) { first(p)!!.plusMonths(it.toLong()) }
            Span.ALL -> List(12) { today.withDayOfMonth(1).minusMonths(11L - it) }
        }
        val km = rides.groupBy { r -> r.day().let { d -> when { monthly -> d.withDayOfMonth(1); p == Span.MONTH -> maxOf(d.with(DayOfWeek.MONDAY), d.withDayOfMonth(1)); else -> d } } }.mapValues { (_, l) -> l.sumOf { it.distanceKm } }
        return starts.map { Bar(it, km[it] ?: 0.0) }
    }

    val totalKm = rides.sumOf { it.distanceKm }
    val ridesToday = rides.filter { it.day() == today }
    val todayKm = ridesToday.sumOf { it.distanceKm }
    val todayMs = ridesToday.sumOf { it.movingMs }
    val longest = rides.maxByOrNull { it.distanceKm }
    val fastest = rides.maxByOrNull { it.maxSpeedKmh }
    /** Short hops say little about consumption. */
    val thriftiest = rides.filter { it.distanceKm >= 2 && it.energyWh > 0 }.minByOrNull { it.whPerKm!! }

    private val days = rides.map { it.day() }.toSortedSet()

    /** Days in a row with a ride. Today still counts as open, so yesterday keeps the streak alive. */
    val streak: Int get() {
        var d = if (today in days) today else today.minusDays(1)
        var n = 0
        while (d in days) { n++; d = d.minusDays(1) }
        return n
    }

    val bestStreak: Int get() {
        var best = 0; var run = 0; var before: LocalDate? = null
        for (d in days) { run = if (before?.plusDays(1) == d) run + 1 else 1; best = max(best, run); before = d }
        return best
    }

    /** Progress per badge from 0 to 1. Nothing here rewards riding fast. */
    fun badges(): Map<Badge, Float> = Badge.entries.associateWith { b ->
        val part = when (b) {
            Badge.FIRST -> rides.size.toDouble()
            Badge.KM50 -> totalKm / 50; Badge.KM100 -> totalKm / 100; Badge.KM500 -> totalKm / 500; Badge.KM1000 -> totalKm / 1000
            Badge.LONG10 -> (longest?.distanceKm ?: 0.0) / 10; Badge.LONG25 -> (longest?.distanceKm ?: 0.0) / 25
            Badge.STREAK5 -> bestStreak / 5.0
            Badge.THRIFTY -> thriftiest?.whPerKm?.let { if (it <= 10) 1.0 else 10 / it * 0.99 } ?: 0.0
            Badge.EARLY -> if (rides.any { Instant.ofEpochMilli(it.start).atZone(zone).hour in 4..6 }) 1.0 else 0.0
        }
        part.coerceIn(0.0, 1.0).toFloat()
    }
}

enum class Badge { FIRST, KM50, KM100, KM500, KM1000, LONG10, LONG25, STREAK5, THRIFTY, EARLY }

/** A route as a drawing: points in a unit square, north up, proportions kept, centred. */
object RouteShape {
    fun normalise(latLon: List<Pair<Double, Double>>): List<Pair<Float, Float>> {
        if (latLon.size < 2) return emptyList()
        val squeeze = cos(Math.toRadians(latLon[0].first))
        val x = latLon.map { it.second * squeeze }; val y = latLon.map { -it.first }
        val left = x.min(); val top = y.min(); val w = x.max() - left; val h = y.max() - top
        val size = max(w, h)
        if (size < 1e-6) return emptyList()
        return x.indices.map { i -> ((x[i] - left + (size - w) / 2) / size).toFloat() to ((y[i] - top + (size - h) / 2) / size).toFloat() }
    }
}
