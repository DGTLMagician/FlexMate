package app.flexmate

import app.flexmate.ride.*
import org.junit.Assert.*
import org.junit.Test

class RideTrackerTest {
    private var now = 1_000_000L
    private val events = mutableListOf<RideTracker.Event>()
    private fun RideTracker.ride(sec: Int, kmh: Double, w: Double = 200.0) = repeat(sec * 2) {
        now += 500; add(Reading(now, kmh, w, 80, 30, 40))?.let { events += it }
    }

    @Test fun recordsARide() {
        val t = RideTracker(60_000)
        t.ride(10, 0.0); t.ride(360, 20.0); t.ride(70, 0.0, 0.0)
        assertEquals(2, events.size)
        val r = (events[1] as RideTracker.Event.Ended).totals
        assertEquals(2.0, r.distanceKm, 0.02); assertEquals(20.0, r.avgSpeedKmh, 0.2)
        assertEquals(20.0, r.energyWh, 0.4); assertEquals(360_000.0, (r.end - r.start).toDouble(), 2_000.0)
        assertTrue(r.worthKeeping)
    }

    @Test fun shortStopKeepsOneRide() {
        val t = RideTracker(60_000)
        t.ride(60, 20.0); t.ride(40, 0.0); t.ride(60, 20.0)
        assertEquals(1, events.size); assertNotNull(t.current)
    }

    @Test fun aBumpIsNotARide() { RideTracker().apply { ride(2, 8.0); ride(20, 0.0) }; assertTrue(events.isEmpty()) }

    @Test fun dataGapAddsNoDistance() {
        val t = RideTracker(); t.ride(60, 20.0)
        val before = t.current!!.distanceKm
        now += 120_000; t.ride(1, 20.0)
        assertTrue(t.current!!.distanceKm - before < 0.02)
        now += 400_000; t.ride(1, 0.0)
        assertTrue(events.last() is RideTracker.Event.Ended)
    }

    @Test fun regenOnlyWhileMoving() {
        val t = RideTracker(); t.ride(10, 20.0); t.ride(36, 20.0, -100.0)
        assertEquals(1.0, t.current!!.regenWh, 0.05)
        t.ride(36, 0.0, -100.0); assertEquals(1.0, t.current!!.regenWh, 0.05)
    }

    @Test fun rangeLearnsFromRides() {
        assertFalse(Range.estimate(50, 342, emptyList()).learned)
        val e = Range.estimate(50, 342, listOf(5.0 to 50.0))
        assertTrue(e.learned); assertEquals(17.1, e.km, 0.01)
        assertEquals(25.0, Range.estimate(50, 500, listOf(5.0 to 50.0)).km, 0.01)
    }
}
