package app.flexmate

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** GPS while riding, one fix when parking, and one when the rider asks where they are on the map. Never runs otherwise. */
@SuppressLint("MissingPermission")
class LocationTracker(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var running = false
    private var last: Location? = null
    private val listener = LocationListener { if (it.hasAccuracy() && it.accuracy <= 30) last = it }

    val allowed get() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private val provider get() = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { manager.hasProvider(it) }

    fun start() {
        val p = provider
        if (running || !allowed || p == null) return
        last = null
        manager.requestLocationUpdates(p, LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), context.mainExecutor, listener)
        running = true
    }

    fun stop() { if (running) manager.removeUpdates(listener); running = false }

    /** The last good fix if it is recent. */
    fun fresh(maxAgeMs: Long = 4_000) = last?.takeIf { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 <= maxAgeMs }

    suspend fun once(): Location? {
        fresh(15_000)?.let { return it }
        val p = provider
        if (!allowed || p == null) return null
        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { c ->
                val cancel = CancellationSignal()
                c.invokeOnCancellation { cancel.cancel() }
                manager.getCurrentLocation(p, cancel, context.mainExecutor) { if (c.isActive) c.resume(it) }
            }
        }
    }
}
