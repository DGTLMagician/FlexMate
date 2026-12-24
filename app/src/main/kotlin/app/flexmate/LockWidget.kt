package app.flexmate

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.flexmate.R.string as S
import app.flexmate.ui.*

/** Home screen widget: battery, lock state and a lock button. Unlocking is left to the app, so a stray tap cannot do it. */
class LockWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = m.updateAppWidget(ids, views(c))

    companion object {
        fun refresh(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val name = ComponentName(c, LockWidget::class.java)
            if (m.getAppWidgetIds(name).isNotEmpty()) m.updateAppWidget(name, views(c))
        }

        fun pin(c: Context) { AppWidgetManager.getInstance(c).requestPinAppWidget(ComponentName(c, LockWidget::class.java), null, null) }

        /** The widget is drawn by the launcher, so it gets the colours of the app's theme from here. */
        private fun views(c: Context) = RemoteViews(c.packageName, R.layout.widget).apply {
            val p = if (Look.light) Light else Dark
            val u = c.scooter.ui.value
            val battery = u.live?.battery ?: c.scooter.settings.value.lastBattery
            setInt(R.id.root, "setBackgroundResource", if (p.light) R.drawable.widget_bg_light else R.drawable.widget_bg)
            setInt(R.id.icon, "setColorFilter", p.teal.toArgb())
            setTextViewText(R.id.battery, battery?.let { "$it%" } ?: "–"); setTextColor(R.id.battery, p.textHigh.toArgb())
            setProgressBar(R.id.bar, 100, battery ?: 0, false)
            setColorStateList(R.id.bar, "setProgressTintList", ColorStateList.valueOf((if ((battery ?: 100) <= BATTERY_LOW) p.orange else p.green).toArgb()))
            setColorStateList(R.id.bar, "setProgressBackgroundTintList", ColorStateList.valueOf(p.border.toArgb()))
            setTextViewText(R.id.status, t(when {
                !u.connected -> S.status_not_connected
                u.chargeW != null -> S.battery_charging
                u.locked == true -> S.status_locked
                u.locked == false -> S.status_unlocked
                else -> S.status_connected
            }))
            setTextColor(R.id.status, p.textMedium.toArgb())
            setOnClickPendingIntent(R.id.root, Notices.open(c))
            val canLock = u.connected && u.still && u.locked == false
            setViewVisibility(R.id.lock, if (canLock) View.VISIBLE else View.GONE)
            setTextViewText(R.id.lock, t(S.action_lock)); setTextColor(R.id.lock, p.onTeal.toArgb())
            setColorStateList(R.id.lock, "setBackgroundTintList", ColorStateList.valueOf(p.teal.toArgb()))
            if (canLock) setOnClickPendingIntent(R.id.lock, PendingIntent.getForegroundService(c, 2,
                Intent(c, ScooterService::class.java).setAction(ScooterService.LOCK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
    }
}
