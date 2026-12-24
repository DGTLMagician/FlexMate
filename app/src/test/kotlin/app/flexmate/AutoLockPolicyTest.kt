package app.flexmate

import app.flexmate.lock.*
import app.flexmate.lock.AutoLockPolicy.Action
import org.junit.Assert.*
import org.junit.Test

class AutoLockPolicyTest {
    private val s = AutoLockSettings()
    private var now = 0L

    /** Runs [sec] seconds at 5 frames per second with an RSSI reading each second; returns the first action. */
    private fun AutoLockPolicy.run(sec: Int, speed: Double, rssi: Int, locked: Boolean?, set: AutoLockSettings = s): Action? {
        repeat(sec) {
            onRssi(now, rssi, set)
            repeat(5) { now += 200; onTelemetry(now, speed, locked, set)?.let { return it } }
        }
        return null
    }

    @Test fun locksAfterWalkingAway() {
        val p = AutoLockPolicy()
        assertNull(p.run(20, 0.0, -55, false))
        assertEquals(Action.Lock(LockReason.WALK_AWAY), p.run(30, 0.0, -92, false))
    }

    @Test fun sensorNoiseCountsAsStandingStill() {
        val p = AutoLockPolicy()
        p.run(20, 0.1, -55, false)
        assertEquals(Action.Lock(LockReason.WALK_AWAY), p.run(30, 0.1, -92, false))
    }

    @Test fun neverLocksWhileMoving() {
        val p = AutoLockPolicy()
        p.run(20, 0.0, -55, false)
        assertNull(p.run(1200, 12.0, -95, false))
        assertNull(p.run(1200, 0.5, -95, false))
    }

    @Test fun needsUnbrokenStandstill() {
        val p = AutoLockPolicy()
        p.run(20, 0.0, -55, false)
        p.run(1, 4.0, -55, false)
        repeat(50) { assertNull(p.run(6, 0.0, -95, false)); assertNull(p.run(1, 4.0, -95, false)) }
    }

    @Test fun weakSignalFromTheStartDoesNotLock() = assertNull(AutoLockPolicy().run(200, 0.0, -92, false))

    @Test fun shortSignalDipDoesNotLock() {
        val p = AutoLockPolicy()
        p.run(20, 0.0, -55, false)
        assertNull(p.run(2, 0.0, -95, false)); assertNull(p.run(60, 0.0, -60, false))
    }

    @Test fun locksWhenIdle() {
        val p = AutoLockPolicy()
        assertNull(p.run(299, 0.0, -55, false))
        assertEquals(Action.Lock(LockReason.IDLE), p.run(5, 0.0, -55, false))
    }

    @Test fun nothingWhenUnknownOrLockedOrOff() {
        val off = s.copy(walkAway = false, idle = false)
        AutoLockPolicy().let { it.run(20, 0.0, -55, null); assertNull(it.run(900, 0.0, -95, null)) }
        AutoLockPolicy().let { it.run(20, 0.0, -55, true); assertNull(it.run(900, 0.0, -95, true)) }
        AutoLockPolicy().let { it.run(20, 0.0, -55, false, off); assertNull(it.run(900, 0.0, -95, false, off)) }
    }

    @Test fun unlocksOnlyAfterBeingAway() {
        val on = s.copy(autoUnlock = true)
        val p = AutoLockPolicy()
        assertNull(p.run(120, 0.0, -50, true, on))
        p.onDisconnected(outOfRange = true)
        assertEquals(Action.Unlock, p.run(30, 0.0, -50, true, on))
        val q = AutoLockPolicy()
        q.onDisconnected(outOfRange = true)
        assertNull(q.run(120, 0.0, -50, true, s))
    }

    @Test fun manualLockIsNotReversed() {
        val on = s.copy(autoUnlock = true)
        val p = AutoLockPolicy()
        p.onDisconnected(true); p.onManual(now)
        assertNull(p.run(120, 0.0, -50, true, on))
    }
}
