package app.flexmate

import app.flexmate.ride.ChargeTracker
import org.junit.Assert.*
import org.junit.Test

class ChargeTrackerTest {
    private var now = 0L
    private fun ChargeTracker.run(sec: Int, w: Double, still: Boolean = true): Int? { var r: Int? = null; repeat(sec * 4) { now += 250; r = add(now, still, w) }; return r }

    @Test fun recognisesACharger() {
        val c = ChargeTracker()
        assertNull(c.run(20, 0.0)); assertNull(c.run(3, -73.0)); assertEquals(75, c.run(60, -73.0))
        assertNull(c.run(60, 0.0))
    }

    @Test fun brakingIsNotCharging() {
        val c = ChargeTracker(); assertNull(c.run(30, -300.0, still = false)); assertNull(c.run(2, -300.0))
    }

    @Test fun noiseIsNotCharging() = assertNull(ChargeTracker().run(120, -5.0))

    @Test fun ridingAwayEndsCharging() {
        val c = ChargeTracker(); assertNotNull(c.run(40, -73.0)); assertNull(c.run(1, 200.0, still = false))
    }

    @Test fun timeLeft() {
        assertEquals(274, ChargeTracker.minutesTo(100, 27, 470, 75)!!.toInt())
        assertNull(ChargeTracker.minutesTo(80, 80, 470, 75)); assertNull(ChargeTracker.minutesTo(80, 50, 470, 0))
    }
}
