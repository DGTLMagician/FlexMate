package app.flexmate

import app.flexmate.data.Ride
import app.flexmate.ride.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class StatsTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.of(2026, 12, 24) // a Thursday
    private fun ride(day: LocalDate, km: Double, wh: Double = km * 12, hour: Int = 12): Ride {
        val s = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        return Ride(0, s, s + 600_000, km, 20.0, wh, 0.0, 600_000, 80, 70, 30, 40, false, false)
    }
    private fun stats(vararg r: Ride) = Stats(r.toList(), today, zone)

    @Test fun weekRunsFromMonday() {
        val s = stats(ride(today, 3.0), ride(today, 2.0), ride(today.minusDays(3), 4.0), ride(today.minusDays(4), 9.0))
        assertEquals(listOf(4.0, 0.0, 0.0, 5.0, 0.0, 0.0, 0.0), s.bars(Span.WEEK).map { it.km })
        assertEquals(3, s.ridesIn(Span.WEEK).size); assertEquals(5.0, s.todayKm, 1e-9)
    }

    @Test fun barsAddUpToThePeriod() {
        val s = stats(ride(today, 3.0), ride(today.withDayOfMonth(1), 2.0), ride(today.minusMonths(2), 4.0), ride(today.minusMonths(11), 1.0))
        // Weeks of December 2026: from the 1st (a Tuesday), then every Monday.
        assertEquals(listOf(1, 7, 14, 21, 28), s.bars(Span.MONTH).map { it.from.dayOfMonth })
        assertEquals(listOf(2.0, 0.0, 0.0, 3.0, 0.0), s.bars(Span.MONTH).map { it.km })
        for (p in listOf(Span.WEEK, Span.MONTH, Span.YEAR)) assertEquals(s.ridesIn(p).sumOf { it.distanceKm }, s.bars(p).sumOf { it.km }, 1e-9)
        assertEquals(10.0, s.bars(Span.ALL).sumOf { it.km }, 1e-9)
    }

    @Test fun aRideJustAfterMidnightBelongsToThatLocalDay() = assertEquals(2.0, stats(ride(today, 2.0, hour = 0)).todayKm, 1e-9)

    @Test fun streakSurvivesUntilTheDayIsOver() {
        val y = today.minusDays(1)
        assertEquals(2, stats(ride(y, 1.0), ride(y.minusDays(1), 1.0)).streak)
        assertEquals(3, stats(ride(today, 1.0), ride(y, 1.0), ride(y, 1.0), ride(y.minusDays(1), 1.0)).streak)
        assertEquals(0, stats(ride(today.minusDays(2), 1.0)).streak)
        assertEquals(2, stats(ride(today.minusDays(9), 1.0), ride(today.minusDays(8), 1.0), ride(today, 1.0)).bestStreak)
    }

    @Test fun badges() {
        val none = stats().badges(); assertTrue(none.values.all { it == 0f })
        val b = stats(ride(today, 10.0, 130.0), ride(today, 15.0, 100.0, hour = 5)).badges()
        assertEquals(1f, b[Badge.FIRST]); assertEquals(0.5f, b[Badge.KM50]); assertEquals(1f, b[Badge.LONG10])
        assertEquals(1f, b[Badge.THRIFTY]); assertEquals(1f, b[Badge.EARLY])
        assertTrue(stats(ride(today, 10.0, 130.0)).badges()[Badge.THRIFTY]!! < 1f)
    }

    @Test fun thriftiestIgnoresHops() {
        assertNull(stats(ride(today, 0.5, 1.0)).thriftiest)
    }

    @Test fun routeShapeKeepsProportionsAndNorthUp() {
        // At 60 degrees north a degree of longitude is half as long as one of latitude.
        val p = RouteShape.normalise(listOf(60.0 to 5.0, 60.01 to 5.0, 60.01 to 5.01))
        assertEquals(1f, p[0].second, 0.001f); assertEquals(0f, p[1].second, 0.001f)
        assertEquals(0.5f, p[2].first - p[1].first, 0.001f); assertEquals(0.25f, p[1].first, 0.001f)
        assertTrue(RouteShape.normalise(listOf(60.0 to 5.0, 60.0 to 5.0)).isEmpty())
    }
}
