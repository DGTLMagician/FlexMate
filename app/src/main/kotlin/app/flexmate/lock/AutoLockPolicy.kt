package app.flexmate.lock

data class AutoLockSettings(
    val walkAway: Boolean = true,
    /** Smoothed signal strength (dBm) at or below which the phone counts as "walked away". */
    val farRssi: Int = -82,
    val idle: Boolean = true,
    val idleMinutes: Int = 5,
    val autoUnlock: Boolean = false,
)

enum class LockReason { WALK_AWAY, IDLE }

/**
 * Decides when to lock and unlock. Pure logic so the safety rules can be tested:
 *  - never acts unless fresh telemetry shows an unbroken standstill of [STILL_MS];
 *  - walk-away only arms after the phone has been close by, so a weak connection cannot lock at once;
 *  - unlocking on approach only happens after having been away since the last lock.
 */
class AutoLockPolicy {
    sealed interface Action {
        data class Lock(val reason: LockReason) : Action
        data object Unlock : Action
    }

    private var stillSince: Long? = null
    private var smoothed: Double? = null
    private var farSince: Long? = null
    private var nearSince: Long? = null
    private var armed = false
    private var beenAway = false
    private var retryAfter = 0L
    private var wasLocked: Boolean? = null

    val signal: Int? get() = smoothed?.toInt()

    fun onDisconnected(outOfRange: Boolean) {
        stillSince = null; smoothed = null; farSince = null; nearSince = null; armed = false
        if (outOfRange) beenAway = true
    }

    fun onRssi(now: Long, rssi: Int, s: AutoLockSettings) {
        val v = smoothed?.let { it * 0.6 + rssi * 0.4 } ?: rssi.toDouble()
        smoothed = v
        farSince = if (v <= s.farRssi) farSince ?: now else null
        nearSince = if (v >= s.farRssi + NEAR_MARGIN) nearSince ?: now else null
        if (nearSince != null) armed = true
        if (farSince != null) beenAway = true
    }

    /** Call for every telemetry frame. [locked] is null until the lock state has been read. */
    fun onTelemetry(now: Long, speedKmh: Double, locked: Boolean?, s: AutoLockSettings): Action? {
        if (speedKmh > STILL_KMH) { stillSince = null; return null }
        val still = stillSince ?: now.also { stillSince = it }
        if (locked != wasLocked) {
            // Freshly unlocked: start counting again and require coming close before walking away counts.
            if (wasLocked == true && locked == false) { stillSince = now; armed = false; farSince = null }
            if (locked == true) beenAway = farSince != null
            wasLocked = locked
        }
        if (locked == null || now < retryAfter || now - still < STILL_MS) return null

        if (locked) {
            val near = nearSince
            if (s.autoUnlock && beenAway && near != null && now - near >= NEAR_MS) return Action.Unlock
            return null
        }
        val far = farSince
        if (s.walkAway && armed && far != null && now - far >= FAR_MS) return Action.Lock(LockReason.WALK_AWAY)
        if (s.idle && now - still >= s.idleMinutes * 60_000L) return Action.Lock(LockReason.IDLE)
        return null
    }

    fun onAttempt(now: Long) { retryAfter = now + RETRY_MS }

    /** The rider chose the state by hand; do not immediately reverse it. */
    fun onManual(now: Long) { retryAfter = now + RETRY_MS; beenAway = false; armed = false; stillSince = null }

    companion object {
        /** A parked scooter can report 0.1 km/h, so "still" is not exactly zero. */
        const val STILL_KMH = 0.3
        const val STILL_MS = 8_000L
        const val FAR_MS = 4_000L
        const val NEAR_MS = 3_000L
        const val RETRY_MS = 10_000L
        const val NEAR_MARGIN = 10
    }
}
