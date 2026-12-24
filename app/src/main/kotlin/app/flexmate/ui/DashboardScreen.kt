package app.flexmate.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.ble.LinkState
import app.flexmate.data.Prefs
import app.flexmate.data.Ride
import app.flexmate.protocol.Gear
import app.flexmate.ride.*
import kotlin.math.ceil
import kotlin.math.roundToInt

fun gearName(g: Gear) = t(when (g) { Gear.ECO -> S.mode_eco; Gear.COMFORT -> S.mode_comfort; Gear.SPORT -> S.mode_sport })
private fun gearIcon(g: Gear?) = when (g) { Gear.ECO -> Glyph.LEAF; Gear.COMFORT -> Glyph.CIRCLE_GAUGE; Gear.SPORT -> Glyph.ZAP; null -> Glyph.SLIDERS_HORIZONTAL }

/** Range from the current battery and the rider's own rides; with [gear] only from rides in that mode. */
fun rangeOf(battery: Int, prefs: Prefs, rides: List<Ride>, gear: Gear? = null) =
    Range.estimate(battery, prefs.capacityWh, rides.filter { it.demo == prefs.demo && (gear == null || it.gear == gear.ordinal) }.map { it.distanceKm to it.energyWh })

/** Top of the dial: what the scooter drives in its fastest mode. */
fun ScooterUi.dialMax() = ceil(Look.distance((limits?.caps?.sport?.takeIf { it > 1 } ?: 25).toDouble())).toInt()
fun ScooterUi.shownSpeed() = if (connected) Look.distance(speed).roundToInt() else 0

/** What the connection is doing, in a word or two. */
fun linkText(ui: ScooterUi) = t(when {
    ui.connected -> S.status_connected
    ui.link == LinkState.BLUETOOTH_OFF -> S.status_bluetooth_off
    ui.link == LinkState.CONNECTING || ui.link == LinkState.CONNECTED -> S.status_connecting
    else -> S.status_searching
})

@Composable
fun DashboardScreen(step: ScooterController, ui: ScooterUi, prefs: Prefs, rides: List<Ride>, stats: Stats, open: (Tab) -> Unit, rideView: () -> Unit) {
    var modes by remember { mutableStateOf(false) }
    var batterySheet by remember { mutableStateOf(false) }
    val battery = ui.live?.battery ?: prefs.lastBattery
    val range = remember(battery, prefs.capacityWh, prefs.demo, rides) { battery?.let { rangeOf(it, prefs, rides) } }
    val serviceDue = prefs.service?.let { s -> prefs.odometerKm?.let { s.kmLeft(it.toDouble()) <= 0 } } == true

    Page({ TopBar("FlexMate", wordmark = true) { IconButton(Glyph.SETTINGS, t(S.action_settings), rank = IconRank.GHOST) { open(Tab.MORE) } } }) {
        Hero(ui, prefs)
        if (ui.leftOpen) Notice(t(S.status_connection_lost))
        else if (ui.connected && ui.chargeW == null && battery != null && battery <= BATTERY_LOW) Notice(t(S.status_battery_low))

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Tile, dial, tile in fixed proportions, with the same space between them as everywhere.
            val k = minOf((maxWidth - Space.m * 2) / 353.dp, 1.3f)
            // The tiles are as high as the dial, so all three share a top and a bottom line.
            val side = Modifier.width(96.dp * k).heightIn(min = dialHeight(172.dp * k))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                BatteryTile(battery, range?.let { "± ${km0(it.km)}" }, side) { batterySheet = true }
                Speedometer(ui.shownSpeed(), ui.dialMax(), Look.speedUnit, t(S.data_speed), 172.dp * k)
                val gear = ui.word?.gear
                ModeTile(gear?.let(::gearName), gearIcon(gear), when (gear) { Gear.ECO -> c.green; Gear.COMFORT -> c.teal; Gear.SPORT -> c.orange; null -> c.textLow }, side, gear != null) { modes = true }
            }
        }

        Actions(step, ui)

        ui.ride?.let { r ->
            StatsCard(t(S.data_recording), rideFigures(r.distanceKm, r.movingMs, t(S.data_distance)), Glyph.ROUTE)
            Button(t(S.data_end_ride), Modifier.fillMaxWidth(), Rank.TERTIARY) { step.endRide() }
        }

        val km = stats.todayKm + (ui.ride?.distanceKm ?: 0.0); val ms = stats.todayMs + (ui.ride?.movingMs ?: 0)
        StatsCard(t(S.data_ride_stats), rideFigures(km, ms, t(S.data_today))) { open(Tab.RIDES) }

        if (serviceDue) ActionCard(Glyph.WRENCH, t(S.status_service_due), t(S.status_service_due_sub), Tone.ORANGE) { open(Tab.VEHICLE) }
        ActionCard(Glyph.GAUGE, t(S.rideview_title), t(S.rideview_sub), onClick = rideView)
    }

    if (modes) ModeSheet(step, ui, prefs, rides, battery) { modes = false }
    if (batterySheet && battery != null) BatterySheet(battery, range, ui, prefs) { batterySheet = false }
}

/** Distance, time and average speed: the three figures shown for a ride, a day and a period. */
fun rideFigures(km: Double, ms: Long, label: String) = listOf(
    Figure(Glyph.ROAD, n1(Look.distance(km)), Look.distanceUnit, label), Figure(Glyph.TIMER, hm(ms), "h", t(S.data_ride_time)),
    Figure(Glyph.GAUGE, n1(Look.distance(if (ms > 0) km / (ms / 3_600_000.0) else 0.0)), Look.speedUnit, t(S.data_avg_speed)),
)

@Composable
private fun Hero(ui: ScooterUi, prefs: Prefs) = Box(Modifier.fillMaxWidth()) {
    // Large text needs the room; the drawing gives way.
    val art = if (largeText) 88.dp else 112.dp
    Art(art, Modifier.align(Alignment.BottomEnd))
    // Measured from letter to letter, so the space is as large as that between the cards below.
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(), Arrangement.spacedBy(Space.m)) {
        var size by remember { mutableStateOf(Type.product.fontSize) }
        Text(if (prefs.demo) t(S.status_demo) else prefs.modelName ?: t(S.status_not_connected), Modifier.padding(end = art * 0.5f).capHeight(size).semantics { heading() }, style = Type.product, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(20.sp, 36.sp, 1.sp), onTextLayout = { size = it.layoutInput.style.fontSize })
        Text("Pure", Modifier.capHeight(Type.h3.fontSize), c.textMedium, style = Type.h3.copy(fontFamily = Sans, fontWeight = Type.body.fontWeight))
        Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(Space.xs), Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(when { ui.connected -> c.green; ui.link == LinkState.BLUETOOTH_OFF -> c.orange; else -> c.textLow }))
            val lock = ui.locked?.takeIf { ui.connected }?.let { " · " + t(if (it) S.status_locked else S.status_unlocked) }.orEmpty()
            Text(linkText(ui) + lock, Modifier.capHeight(Type.bodyS.fontSize), style = Type.bodyS)
            Box(Modifier.countsAs(10.dp)) { Icon(Glyph.BLUETOOTH, 20.dp) }
        }
    }
}

@Composable
private fun Actions(step: ScooterController, ui: ScooterUi) {
    val haptic = LocalHapticFeedback.current
    var before by remember { mutableStateOf(ui.locked) }
    // Feel it when the scooter has confirmed, not when the tile is pressed.
    LaunchedEffect(ui.locked) { if (before != null && ui.locked != null && before != ui.locked) haptic.performHapticFeedback(HapticFeedbackType.Confirm); before = ui.locked }
    val word = ui.word; val locked = ui.locked == true
    val lamp = Pending.LIGHT in ui.pending || Pending.FIND in ui.pending
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { m -> QuickAction(if (locked) Glyph.LOCK_OPEN else Glyph.LOCK, t(if (Pending.LOCK in ui.pending) S.status_busy else if (locked) S.action_unlock else S.action_lock), m, locked, ui.connected && ui.still && ui.locked != null && Pending.LOCK !in ui.pending, toggles = false) { step.setLocked(!locked) } },
        { m -> QuickAction(Glyph.LIGHTBULB, t(S.action_lights), m, word?.headlight == true, ui.connected && !lamp) { step.setLight(word?.headlight != true) } },
        { m -> QuickAction(Glyph.GAUGE, t(S.action_cruise), m, ui.bridgeWord?.cruise == true, ui.connected && ui.still && ui.bridgeWord != null && Pending.CRUISE !in ui.pending) { step.setCruise(ui.bridgeWord?.cruise != true) } },
        { m -> QuickAction(Glyph.LOCATE_FIXED, t(S.action_find), m, Pending.FIND in ui.pending, ui.connected && ui.still && !lamp, toggles = false) { step.findScooter() } },
    )
    // With very large text four in a row no longer fit; two rows of two do.
    val perRow = if (largeText) 2 else 4
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        tiles.chunked(perRow).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.m)) { row.forEach { it(Modifier.weight(1f)) } } }
    }
}

@Composable
private fun ModeSheet(step: ScooterController, ui: ScooterUi, prefs: Prefs, rides: List<Ride>, battery: Int?, close: () -> Unit) {
    val options = remember(rides, battery, prefs) {
        Gear.entries.map { g ->
            // A range is only named for a mode the rider has really ridden in.
            val range = battery?.let { rangeOf(it, prefs, rides, g) }?.takeIf { it.learned }?.let { " · ± ${km0(it.km)}" }.orEmpty()
            Choice(g, gearName(g), t(when (g) { Gear.ECO -> S.mode_eco_desc; Gear.COMFORT -> S.mode_comfort_desc; Gear.SPORT -> S.mode_sport_desc }) + range, gearIcon(g))
        }
    }
    ChoiceSheet(t(S.mode_title), t(S.mode_intro), options, ui.word?.gear, close, ui.connected && ui.still && Pending.GEAR !in ui.pending) { if (it != ui.word?.gear) step.setGear(it) }
}

@Composable
private fun BatterySheet(battery: Int, range: Range.Estimate?, ui: ScooterUi, prefs: Prefs, close: () -> Unit) {
    val w = ui.chargeW
    val target = prefs.chargeTarget.takeIf { it > battery } ?: 100
    val left = w?.let { ChargeTracker.minutesTo(target, battery, prefs.capacityWh, it) }
    Sheet(t(S.data_battery), close, range?.let { t(if (it.learned) S.battery_learned else S.battery_typical) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.l), Alignment.CenterVertically) {
            ProgressRing(battery, t(S.data_battery), if (battery <= BATTERY_LOW) Tone.ORANGE else Tone.GREEN)
            Column(Modifier.weight(1f), Arrangement.spacedBy(Space.xxs)) {
                range?.let { Text("± ${km0(it.km)}", style = Type.h2); Text(t(S.data_range_title), color = c.textMedium, style = Type.bodyS) }
                Text(when { !ui.connected -> t(S.battery_last_known); left != null -> t(S.battery_time_left, minutes(left), target); w != null -> t(S.battery_charging); else -> "" }, style = Type.bodyS)
            }
        }
        if (w != null) ProgressBar(battery.toFloat() / target, "$battery% / $target%", Tone.GREEN)
        ui.live?.let { l ->
            ListGroup {
                when {
                    w != null -> ListRow(Glyph.BATTERY_CHARGING, t(S.battery_charging), value = "$w W", tone = Tone.GREEN)
                    l.powerW < -5 -> ListRow(Glyph.RECYCLE, t(S.battery_recovering), value = "${n0(-l.powerW)} W", tone = Tone.GREEN)
                    else -> ListRow(Glyph.ZAP, t(S.battery_power), value = "${n0(maxOf(0.0, l.powerW))} W")
                }
                ListRow(Glyph.BATTERY_FULL, t(S.battery_voltage), value = "${n1(l.voltage)} V")
                ListRow(Glyph.THERMOMETER, t(S.battery_controller_temp), value = "${l.controllerTemp} °C", tone = if (l.controllerTemp >= 85) Tone.ORANGE else Tone.TEAL)
                ListRow(Glyph.THERMOMETER, t(S.battery_motor_temp), value = "${l.motorTemp} °C", tone = if (l.motorTemp >= 100) Tone.ORANGE else Tone.TEAL)
            }
        }
    }
}
