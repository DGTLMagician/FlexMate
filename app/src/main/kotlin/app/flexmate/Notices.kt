package app.flexmate

import android.app.*
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.toArgb
import app.flexmate.R.string as S
import app.flexmate.ble.LinkState
import app.flexmate.ride.RideTotals
import app.flexmate.ui.*

class Notices(private val c: Context) {
    private val nm = c.getSystemService(NotificationManager::class.java)

    fun ongoing(u: ScooterUi): Notification {
        val title = when {
            u.connected -> t(when (u.locked) { true -> S.status_locked; false -> S.status_unlocked; null -> S.status_connected }) + " · ${u.live!!.battery}%"
            u.link == LinkState.BLUETOOTH_OFF -> t(S.status_bluetooth_off)
            else -> t(S.notice_waiting)
        }
        val b = Notification.Builder(c, ONGOING).setSmallIcon(R.drawable.ic_scooter).setContentTitle(title).setColor(Dark.tealDark.toArgb())
            .setContentIntent(open(c)).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        u.ride?.let { b.setContentText("${km1(it.distanceKm)} · ${speed0(u.speed)}") }
        u.chargeW?.let { b.setContentText(t(S.battery_charging_at, it)) }
        if (u.connected && u.still) u.locked?.let { locked ->
            val i = Intent(c, ScooterService::class.java).setAction(if (locked) ScooterService.UNLOCK else ScooterService.LOCK)
            val p = PendingIntent.getForegroundService(c, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // Unlocking from the lock screen asks for the phone's own PIN or fingerprint first.
            b.addAction(Notification.Action.Builder(null, t(if (locked) S.action_unlock else S.action_lock), p).setAuthenticationRequired(locked).build())
        }
        return b.build()
    }

    fun autoLocked(locked: Boolean, why: String) = post(2, EVENTS, t(if (locked) S.notice_locked else S.notice_unlocked), why)
    fun autoLockFailed(why: String) = post(2, ALERTS, t(S.notice_lock_failed), why)
    fun unlockedWarning() = post(3, ALERTS, t(S.notice_left_open), t(S.notice_left_open_text))
    fun charged(battery: Int) = post(5, EVENTS, t(S.notice_charged, battery), t(S.notice_charged_text))
    fun rideSaved(id: Long, r: RideTotals) = post(4, RIDES, t(S.notice_ride_saved, km1(r.distanceKm)),
        t(S.notice_ride_saved_text, hm(r.movingMs), speed1(r.avgSpeedKmh)), id)
    fun serviceDue() = post(6, EVENTS, t(S.status_service_due), t(S.notice_service_text))
    fun alert(key: String, text: String) = post(100 + key.hashCode() % 50, ALERTS, text, null)

    private fun post(id: Int, channel: String, title: String, text: String?, ride: Long? = null) = nm.notify(id, Notification.Builder(c, channel)
        .setSmallIcon(R.drawable.ic_scooter).setContentTitle(title).setContentText(text).setStyle(text?.let { Notification.BigTextStyle().bigText(it) }).setColor(Dark.tealDark.toArgb()).setContentIntent(open(c, ride)).setAutoCancel(true).build())

    companion object {
        const val ONGOING = "ongoing"; const val EVENTS = "events"; const val ALERTS = "alerts"; const val RIDES = "rides"
        const val EXTRA_RIDE = "ride"
        fun open(c: Context, ride: Long? = null): PendingIntent = PendingIntent.getActivity(c, if (ride == null) 0 else 1,
            Intent(c, MainActivity::class.java).apply { ride?.let { putExtra(EXTRA_RIDE, it) } }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun createChannels(c: Context) = c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(ONGOING, t(S.channel_connection), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(EVENTS, t(S.channel_events), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(ALERTS, t(S.channel_alerts), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(RIDES, t(S.channel_rides), NotificationManager.IMPORTANCE_LOW),
        ))
    }
}
