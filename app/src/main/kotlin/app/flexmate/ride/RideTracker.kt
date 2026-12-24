package app.flexmate.ride

import kotlin.math.max

data class Reading(
    val time: Long, val speedKmh: Double, val powerW: Double, val battery: Int,
    val controllerTemp: Int, val motorTemp: Int,
)

data class RideTotals(
    val start: Long, val end: Long, val distanceKm: Double, val maxSpeedKmh: Double,
    val energyWh: Double, val regenWh: Double, val movingMs: Long,
    val batteryStart: Int, val batteryEnd: Int, val maxControllerTemp: Int, val maxMotorTemp: Int,
) {
    val avgSpeedKmh get() = if (movingMs > 0) distanceKm / (movingMs / 3_600_000.0) else 0.0
    val whPerKm get() = if (distanceKm >= 0.1) energyWh / distanceKm else null
    val worthKeeping get() = distanceKm >= 0.05 && end - start >= 15_000
}

/** Detects rides from telemetry. Detection rules ported from Erup's RideDetector (GPL-3.0). */
class RideTracker(var stationaryTimeoutMs: Long = 5 * 60_000L) {
    sealed interface Event {
        data class Started(val totals: RideTotals) : Event
        data class Ended(val totals: RideTotals) : Event
    }

    var current: RideTotals? = null; private set
    private var last: Reading? = null
    private var movingSince: Reading? = null
    private var stoppedAt: Long? = null

    fun add(r: Reading): Event? {
        val prev = last
        last = r
        val ride = current ?: return detectStart(prev, r)
        if (prev != null && r.time - ride.end > MAX_GAP_MS) {
            val ended = finish()
            last = r
            return ended
        }
        current = integrate(ride, prev, r)
        if (r.speedKmh >= STOP_KMH) stoppedAt = null
        else {
            val since = stoppedAt ?: r.time.also { stoppedAt = it }
            if (r.time - since >= stationaryTimeoutMs) return finish()
        }
        return null
    }

    /** Ends the ride now (locked, or gone too long). A stop at the end is not counted as riding. */
    fun finish(): Event.Ended? {
        val ride = current ?: return null
        val end = stoppedAt ?: ride.end
        current = null; movingSince = null; stoppedAt = null
        return Event.Ended(ride.copy(end = max(ride.start, end)))
    }

    private fun detectStart(prev: Reading?, r: Reading): Event? {
        if (r.speedKmh <= START_KMH) { movingSince = null; return null }
        val first = movingSince
        if (first == null || prev == null || r.time - prev.time > INTEGRATION_LIMIT_MS) { movingSince = r; return null }
        if (r.time - first.time < START_MS) return null
        movingSince = null
        val km = (first.speedKmh + r.speedKmh) / 2 * (r.time - first.time) / 3_600_000.0
        val totals = RideTotals(
            first.time, r.time, km, max(first.speedKmh, r.speedKmh), 0.0, 0.0, r.time - first.time,
            first.battery, r.battery, r.controllerTemp, r.motorTemp,
        )
        current = totals
        return Event.Started(totals)
    }

    private fun integrate(t: RideTotals, prev: Reading?, r: Reading): RideTotals {
        var km = t.distanceKm; var wh = t.energyWh; var regen = t.regenWh; var moving = t.movingMs
        val dt = if (prev == null) 0 else r.time - prev.time
        // A gap in the data must not invent kilometres.
        if (prev != null && dt in 1..INTEGRATION_LIMIT_MS) {
            val h = dt / 3_600_000.0
            km += (prev.speedKmh + r.speedKmh) / 2 * h
            wh += (prev.powerW + r.powerW) / 2 * h
            regen += (regenWatts(prev) + regenWatts(r)) / 2 * h
            if (r.speedKmh >= STOP_KMH) moving += dt
        }
        return t.copy(
            end = r.time, distanceKm = km, energyWh = wh, regenWh = regen, movingMs = moving,
            maxSpeedKmh = max(t.maxSpeedKmh, r.speedKmh), batteryEnd = r.battery,
            maxControllerTemp = max(t.maxControllerTemp, r.controllerTemp), maxMotorTemp = max(t.maxMotorTemp, r.motorTemp),
        )
    }

    companion object {
        const val START_KMH = 3.0
        const val START_MS = 3_000L
        const val STOP_KMH = 0.5
        const val MAX_GAP_MS = 300_000L
        const val INTEGRATION_LIMIT_MS = 5_000L
        /** Small negative currents while standing still are noise, not regeneration. */
        fun regenWatts(r: Reading) = if (r.speedKmh > 2 && r.powerW <= -5) -r.powerW else 0.0
    }
}

/** Range from the rider's own consumption and the pack size set by the rider. */
object Range {
    /** Pure Flex pack (36 V x 9.5 Ah). Only a starting point: other models differ, so it is a setting. */
    const val DEFAULT_CAPACITY_WH = 342
    private const val DEFAULT_WH_PER_KM = 13.0

    data class Estimate(val km: Double, val learned: Boolean)

    /** [recent] is (km, Wh) of recent rides. Falls back to a typical value until 3 km have been ridden. */
    fun estimate(battery: Int, capacityWh: Int, recent: List<Pair<Double, Double>>): Estimate {
        val usable = recent.filter { it.first >= 0.5 && it.second > 0 }.take(10)
        val km = usable.sumOf { it.first }
        val learned = km >= 3
        val perKm = if (learned) usable.sumOf { it.second } / km else DEFAULT_WH_PER_KM
        return Estimate(capacityWh * battery.coerceIn(0, 100) / 100.0 / perKm, learned)
    }
}
