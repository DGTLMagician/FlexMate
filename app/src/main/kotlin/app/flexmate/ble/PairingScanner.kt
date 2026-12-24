package app.flexmate.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import app.flexmate.protocol.Session
import kotlinx.coroutines.flow.MutableStateFlow

data class Found(val address: String, val addressType: Int, val name: String, val rssi: Int)

/** Looks for scooters by their ZYD_ name. */
@SuppressLint("MissingPermission")
class PairingScanner(private val context: Context) {
    val found = MutableStateFlow<List<Found>>(emptyList())
    private var active = false
    private val scanner get() = context.getSystemService(BluetoothManager::class.java).adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner

    private val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) {
            val name = r.scanRecord?.deviceName ?: r.device.name ?: return
            if (!name.startsWith(Session.NAME_PREFIX)) return
            val kind = if (Build.VERSION.SDK_INT >= 35) r.device.addressType else -1
            found.value = (found.value.filter { it.address != r.device.address } + Found(r.device.address, kind, name, r.rssi)).sortedBy { it.name }
        }
        override fun onScanFailed(errorCode: Int) { active = false }
    }

    /** Returns false when Bluetooth is off or the scan could not start. */
    fun start(): Boolean {
        if (active) return true
        found.value = emptyList()
        val s = scanner ?: return false
        s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        active = true
        return true
    }

    fun stop() {
        if (active) runCatching { scanner?.stopScan(callback) }
        active = false
    }
}
