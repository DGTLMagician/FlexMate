package app.flexmate.ride

import kotlin.math.exp
import kotlin.math.roundToInt

/** Recognises charging: current flowing into the battery while the scooter stands still. */
class ChargeTracker {
    private var smooth: Double? = null
    private var last = 0L
    private var since: Long? = null
    private var lapsed: Long? = null

    /** Charging power in watts, or null when not charging. */
    var watts: Int? = null; private set

    fun reset() { smooth = null; since = null; lapsed = null; watts = null }

    fun add(now: Long, still: Boolean, powerW: Double): Int? {
        if (!still) { reset(); return null } // braking also feeds the battery
        val v = smooth?.let { it + (powerW - it) * (1 - exp(-(now - last) / 8_000.0)) } ?: powerW
        smooth = v; last = now
        if (v <= -ON_W) { since = since ?: now; lapsed = null }
        else if (v > -OFF_W) { since = null; lapsed = lapsed ?: now }
        if (watts == null) { if (since?.let { now - it >= SETTLE_MS } == true) watts = round5(-v) }
        else if (lapsed?.let { now - it >= SETTLE_MS } == true) watts = null
        else watts = round5(-v)
        return watts
    }

    private fun round5(w: Double) = ((w / 5).roundToInt() * 5).coerceAtLeast(5)

    companion object {
        const val ON_W = 15.0
        const val OFF_W = 6.0
        const val SETTLE_MS = 8_000L

        /** Minutes until [target] percent. A charger slows down near full, so treat it as a rough guess. */
        fun minutesTo(target: Int, battery: Int, capacityWh: Int, watts: Int): Int? =
            if (battery >= target || watts <= 0) null else (capacityWh * (target - battery) / 100.0 / watts * 60).roundToInt()
    }
}
