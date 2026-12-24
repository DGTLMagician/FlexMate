package app.flexmate

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import app.flexmate.R.string as S
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun Context.hasBluetooth() = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/** Keeps the connection, automatic lock and ride recording alive with the screen off. */
class ScooterService : Service() {
    private val scope = MainScope()
    private val notices by lazy { Notices(this) }

    override fun onBind(i: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        running = this
        scope.launch {
            // Only what the notification shows; speed changes several times per second.
            scooter.ui.distinctUntilChangedBy { listOf(it.link, it.connected, it.live?.battery, it.locked, it.still, it.chargeW, it.ride?.let { r -> (r.distanceKm * 10).toInt() }) }
                .collectLatest { delay(300); enterForeground(); LockWidget.refresh(this@ScooterService) }
        }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!enterForeground() || !scooter.settings.value.paired || !hasBluetooth()) { stopSelf(); return START_NOT_STICKY }
        scooter.connect()
        when (i?.action) { LOCK -> scooter.setLocked(true); UNLOCK -> scooter.setLocked(false) }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        val n = notices.ongoing(scooter.ui.value)
        // Android only grants the location type if the app is open or location is allowed all the time.
        for (type in listOf(FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or FOREGROUND_SERVICE_TYPE_LOCATION, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)) {
            if (type and FOREGROUND_SERVICE_TYPE_LOCATION != 0 && !scooter.location.allowed) continue
            try { startForeground(1, n, type); return true } catch (e: RuntimeException) { Log.w("Scooter", "foreground type $type refused: ${e.message}") }
        }
        return false
    }

    override fun onDestroy() { if (running === this) running = null; scope.cancel(); scooter.disconnect(); LockWidget.refresh(this); super.onDestroy() }

    companion object {
        private var running: ScooterService? = null
        /** Writes the notification again, for instance in another language. */
        fun refresh() { running?.enterForeground() }
        const val LOCK = "lock"; const val UNLOCK = "unlock"
        fun start(c: Context) {
            if (c.scooter.settings.value.paired && c.hasBluetooth())
                runCatching { c.startForegroundService(Intent(c, ScooterService::class.java)) }.onFailure { Log.w("Scooter", "service: ${it.message}") }
        }
        fun stop(c: Context) { c.stopService(Intent(c, ScooterService::class.java)) }
    }
}

/** Reconnects after a reboot or an app update without opening the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) ScooterService.start(c)
    }
}

/** Quick Settings tile. Locking works at once; unlocking needs the phone to be unlocked. */
class LockTile : TileService() {
    private var job: Job? = null
    override fun onStartListening() {
        job = MainScope().launch {
            scooter.ui.map { it.connected to it.locked }.distinctUntilChanged().collect { (connected, locked) ->
                qsTile?.apply {
                    state = if (!connected || locked == null) Tile.STATE_UNAVAILABLE else if (locked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    label = t(S.lock_tile)
                    subtitle = if (!connected) t(S.status_not_connected) else when (locked) { true -> t(S.status_locked); false -> t(S.status_unlocked); null -> "…" }
                    updateTile()
                }
            }
        }
    }
    override fun onStopListening() { job?.cancel() }
    override fun onClick() {
        when (scooter.ui.value.locked) {
            true -> unlockAndRun { scooter.setLocked(false) }
            false -> scooter.setLocked(true)
            null -> Unit
        }
    }
}
