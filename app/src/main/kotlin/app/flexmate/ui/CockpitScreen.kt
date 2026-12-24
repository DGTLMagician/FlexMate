package app.flexmate.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.Prefs
import app.flexmate.data.Ride
import kotlinx.coroutines.delay

/** Ride view: full screen for a phone on the handlebar. Nothing to press by accident, and the screen stays on. */
@Composable
fun CockpitScreen(ui: ScooterUi, prefs: Prefs, rides: List<Ride>, close: () -> Unit) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    val now by produceState(System.currentTimeMillis()) { while (true) { value = System.currentTimeMillis(); delay(5_000) } }
    val battery = ui.live?.battery ?: prefs.lastBattery
    val range = remember(battery, prefs.capacityWh, prefs.demo, rides) { battery?.let { rangeOf(it, prefs, rides).km } }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg).safeDrawingPadding()) {
        val wide = maxWidth > maxHeight
        val dial = if (wide) minOf(maxHeight - 32.dp, maxWidth * 0.5f) else minOf(maxWidth - 32.dp, maxHeight * 0.52f)
        val ride = ui.ride
        val facts: @Composable () -> Unit = {
            Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(Space.l)) {
                Row { Big(battery?.let { "$it%" } ?: "–", t(S.data_battery), Modifier.weight(1f), when { battery == null -> c.textHigh; battery <= BATTERY_LOW -> c.orange; else -> c.green }); Big(range?.let { "± ${km0(it)}" } ?: "–", t(S.data_range_title), Modifier.weight(1f)) }
                Row { Big(km1(ride?.distanceKm ?: 0.0), t(S.rideview_this), Modifier.weight(1f)); Big("${hm(ride?.movingMs ?: 0)} h", t(S.data_ride_time), Modifier.weight(1f)) }
            }
        }
        val gauge: @Composable () -> Unit = { Speedometer(ui.shownSpeed(), ui.dialMax(), Look.speedUnit, t(S.data_speed), dial) }
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = Space.l), Arrangement.SpaceEvenly, Alignment.CenterVertically) { gauge(); facts() }
        else Column(Modifier.fillMaxSize().padding(Space.m, 64.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) { gauge(); facts() }
        Text(clock(now), Modifier.align(Alignment.TopStart).padding(Space.m), style = Type.h2.copy(fontFeatureSettings = "tnum"))
        IconButton(Glyph.X, t(S.action_close), Modifier.align(Alignment.TopEnd).padding(top = Space.xs, end = Space.xxs), IconRank.GHOST, onClick = close)
        if (!ui.connected) Notice(t(if (ui.leftOpen) S.status_connection_lost else S.status_not_connected), Modifier.align(Alignment.BottomCenter).padding(Space.m).widthIn(max = 420.dp))
    }
}

@Composable
private fun Big(value: String, label: String, modifier: Modifier, color: Color = c.textHigh) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    OneLine(value, Type.h1.copy(fontFeatureSettings = "tnum"), color)
    Text(label, color = c.textMedium, style = Type.bodyS)
}
