package app.flexmate.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.Prefs
import app.flexmate.protocol.At
import app.flexmate.protocol.Session

private enum class Ask { PIN, PIN_CHANGE, NAME, CLEAR_NFC, SERVICE, UNIT, FORGET }
enum class VehiclePage { DETAILS, CONTROLLER }

private fun shownName(prefs: Prefs) = if (prefs.demo) t(S.status_demo) else prefs.name ?: "–"

/** Everything the scooter knows about itself, and the settings that live in the scooter instead of in this app. What a model does not have is left out. */
@Composable
fun ScooterScreen(step: ScooterController, ui: ScooterUi, prefs: Prefs, open: (VehiclePage) -> Unit) {
    var ask by remember { mutableStateOf<Ask?>(null) }
    val x = ui.extras
    val reading = Pending.INFO in ui.pending
    // Read once by itself; after a failure the button is there to try again.
    var tried by remember { mutableStateOf(false) }
    LaunchedEffect(ui.free) { if (ui.free && x == null && !tried) { tried = true; step.readInfo() } }
    /** Why a switch is grey, said in the row itself. */
    val blocked = when { !ui.connected -> t(S.status_not_connected); !ui.still -> t(S.vehicle_stop); else -> null }

    Page({ TopBar(t(S.nav_vehicle)) { IconButton(Glyph.REFRESH_CW, t(S.vehicle_read_again), rank = IconRank.GHOST, enabled = ui.free) { step.readInfo() } } }) {
        Card(Modifier.heightIn(min = 152.dp)) {
            Box(Modifier.fillMaxWidth()) {
                Art(if (largeText) 96.dp else 132.dp, Modifier.align(Alignment.TopEnd).offset(y = (-12).dp))
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Text(if (prefs.demo) t(S.status_demo) else prefs.modelName ?: "–", Modifier.fillMaxWidth().padding(end = if (largeText) 104.dp else 60.dp), style = Type.product, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp), Type.product.fontSize))
                    Text(if (prefs.demo || prefs.modelName == prefs.name) "Pure" else "${shownName(prefs)} · Pure", color = c.textMedium, style = Type.bodyS)
                    Badge(linkText(ui), if (ui.connected) Tone.GREEN else Tone.NEUTRAL)
                    if (reading) Text(t(S.vehicle_reading), color = c.textMedium, style = Type.caption)
                    else if (!ui.connected && prefs.identity != null) Text(t(S.vehicle_offline), color = c.textMedium, style = Type.caption)
                }
            }
        }

        val id = prefs.identity
        ListGroup {
            if (prefs.demo) ListRow(Glyph.PENCIL, t(S.vehicle_name), value = shownName(prefs)) else ListRow(Glyph.PENCIL, t(S.vehicle_name), blocked, shownName(prefs), enabled = ui.free) { ask = Ask.NAME }
            id?.serial?.ifEmpty { null }?.let { ListRow(Glyph.HASH, t(S.vehicle_serial), value = it) }
            id?.firmware?.ifEmpty { null }?.let { ListRow(Glyph.CPU, t(S.vehicle_firmware), value = it) }
            val odometer = prefs.odometerKm
            prefs.service?.let { s ->
                if (odometer == null) return@let
                val left = s.kmLeft(odometer.toDouble()); val part = (1 - left / s.intervalKm).toFloat()
                ListRow(Glyph.WRENCH, t(S.vehicle_maintenance), if (left > 0) t(S.vehicle_maintenance_in, km0(left)) else t(S.vehicle_maintenance_over, km0(-left)), tone = if (left > 0) Tone.TEAL else Tone.ORANGE,
                    bar = { ProgressBar(part, t(S.vehicle_maintenance), if (left > 0) Tone.TEAL else Tone.ORANGE) }) { ask = Ask.SERVICE }
            }
            ListRow(Glyph.INFO, t(S.vehicle_details), t(S.vehicle_details_sub)) { open(VehiclePage.DETAILS) }
        }

        ui.word?.let { w ->
            ListGroup {
                ListRow(Glyph.GAUGE, t(S.vehicle_display_unit), blocked, t(if (w.imperial) S.unit_miles else S.unit_km), enabled = ui.free) { ask = Ask.UNIT }
                SwitchRow(Glyph.SUN, t(S.vehicle_ambient), w.ambient, blocked ?: t(S.vehicle_ambient_sub), ui.free) { step.setAmbient(it) }
                x?.signalSound?.let { on -> SwitchRow(Glyph.VOLUME_2, t(S.vehicle_sound), on, blocked, ui.free) { step.setSignalSound(it) } }
                x?.nfc?.let { on ->
                    SwitchRow(Glyph.NFC, t(S.vehicle_nfc), on, blocked, ui.free) { step.setNfc(it) }
                    if (on) ListRow(Glyph.TRASH_2, t(S.vehicle_nfc_clear), blocked, enabled = ui.free) { ask = Ask.CLEAR_NFC }
                }
                x?.pinOn?.let { on ->
                    ListRow(Glyph.KEY_ROUND, t(S.vehicle_pin), blocked, t(if (on) S.value_on else S.value_off), enabled = ui.free) { ask = Ask.PIN }
                    ListRow(Glyph.PENCIL, t(S.vehicle_pin_change), blocked, enabled = ui.free) { ask = Ask.PIN_CHANGE }
                }
                if (x?.params != null) ListRow(Glyph.SLIDERS_HORIZONTAL, t(S.vehicle_controller), t(S.vehicle_view_only)) { open(VehiclePage.CONTROLLER) }
            }
        }

        if (!prefs.demo) ListGroup { ListRow(Glyph.X, t(S.vehicle_forget)) { ask = Ask.FORGET } }
    }

    fun close() { ask = null }
    when (ask) {
        null -> Unit
        Ask.UNIT -> ChoiceSheet(t(S.vehicle_display_unit), t(S.vehicle_display_unit_text), listOf(Choice(false, t(S.unit_km)), Choice(true, t(S.unit_miles))), ui.word?.imperial, ::close, ui.free) { if (it != ui.word?.imperial) step.setImperial(it) }
        Ask.PIN -> { val on = x?.pinOn == true; PinSheet(t(S.vehicle_pin), t(S.vehicle_pin_text), listOf(t(S.vehicle_pin_current)), t(if (on) S.vehicle_pin_off else S.vehicle_pin_on), ui.free, ::close) { step.setPinRequired(!on, it[0]) } }
        Ask.PIN_CHANGE -> PinSheet(t(S.vehicle_pin_change), t(S.vehicle_pin_text), listOf(t(S.vehicle_pin_current), t(S.vehicle_pin_new), t(S.vehicle_pin_repeat)), t(S.action_save), ui.free, ::close) { step.changePin(it[0], it[1]) }
        Ask.NAME -> {
            var name by remember { mutableStateOf(prefs.name.orEmpty().removePrefix(Session.NAME_PREFIX)) }
            Sheet(t(S.vehicle_rename), ::close, t(S.vehicle_rename_text), t(S.action_save), ui.free && At.isValidName(name), onAction = { step.rename(name); close() }) {
                Field(name, t(S.vehicle_name), Glyph.PENCIL, Session.NAME_PREFIX, attention = name.isNotEmpty() && !At.isValidName(name)) { name = it.take(12) }
            }
        }
        Ask.CLEAR_NFC -> Sheet(t(S.vehicle_nfc_clear), ::close, t(S.vehicle_nfc_clear_text), t(S.action_remove), ui.free, onAction = { step.clearNfc(); close() })
        Ask.SERVICE -> prefs.service?.let { s ->
            Sheet(t(S.vehicle_maintenance), ::close, t(S.vehicle_maintenance_text, km0(s.intervalKm.toDouble()), km0((prefs.odometerKm ?: 0).toDouble())), t(S.vehicle_service_done), icon = Glyph.CHECK, onAction = { step.serviceDone(); close() })
        }
        Ask.FORGET -> Sheet(t(S.vehicle_forget), ::close, t(S.vehicle_forget_text), t(S.vehicle_forget_action), onAction = { close(); step.forget() })
    }
}

@Composable
fun DetailsScreen(ui: ScooterUi, prefs: Prefs, back: () -> Unit) = Page({ TopBar(t(S.vehicle_details_title), back = back) }) {
    val id = prefs.identity
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ListGroup {
                ListRow(null, t(S.vehicle_name), value = shownName(prefs))
                listOf(S.vehicle_model to id?.model, S.vehicle_type to id?.type, S.vehicle_serial to id?.serial, S.vehicle_firmware to id?.firmware, S.vehicle_hardware to id?.hardware,
                    S.vehicle_bootloader to id?.bootloader, S.vehicle_display to id?.display, S.vehicle_unique to id?.uniqueCode).forEach { (name, v) -> if (!v.isNullOrEmpty()) ListRow(null, t(name), value = v) }
            }
            ListGroup {
                (ui.live?.totalKm ?: prefs.odometerKm?.toDouble())?.let { ListRow(null, t(S.vehicle_odometer), value = km1(it)) }
                ui.live?.let { ListRow(null, t(S.vehicle_trip), value = km1(it.tripKm)) }
                ListRow(null, t(S.vehicle_signal), value = ui.signal?.let { "$it dBm" } ?: t(S.status_not_connected))
            }
        }
    }
}

@Composable
fun ControllerScreen(ui: ScooterUi, back: () -> Unit) = Page({ TopBar(t(S.vehicle_controller), back = back) }) {
    val p = ui.extras?.params
    if (p == null) { ListGroup { ListRow(Glyph.INFO, t(S.status_not_connected)) }; return@Page }
    Text(t(S.vehicle_controller_note), Modifier.padding(horizontal = 4.dp), c.textMedium, style = Type.bodyS)
    ListGroup {
        ListRow(null, t(S.ctl_limit), value = speed0(p.speedLimitKmh))
        ui.limits?.caps?.let { ListRow(null, t(S.mode_eco), value = speed0(it.eco.toDouble())); ListRow(null, t(S.mode_comfort), value = speed0(it.comfort.toDouble())); ListRow(null, t(S.mode_sport), value = speed0(it.sport.toDouble())) }
    }
    ListGroup {
        ListRow(null, t(S.ctl_discharge), value = "${n1(p.maxDischargeA)} A"); ListRow(null, t(S.ctl_brake), value = "${n1(p.maxBrakeA)} A"); ListRow(null, t(S.ctl_cutoff), value = "${n1(p.cutOffVolt)} V")
        ListRow(null, t(S.ctl_throttle), value = "${p.throttleResponse}/10"); ListRow(null, t(S.ctl_brake_response), value = "${p.brakeResponse}/10")
        ListRow(null, t(S.ctl_wheel), value = "${n1(p.wheelInch)} inch")
        ListRow(null, t(S.ctl_cruise_after), value = "${p.cruiseDelayS} s"); ListRow(null, t(S.ctl_off_after), value = "${p.autoOffMin} min")
        ui.word?.let { ListRow(null, t(S.ctl_zero_start), value = t(if (it.zeroStart) S.value_on else S.value_off)) }
    }
}

/** With three fields the last one repeats the second. */
@Composable
fun PinSheet(title: String, text: String, labels: List<String>, action: String, enabled: Boolean, close: () -> Unit, more: (@Composable () -> Unit)? = null, ok: (List<String>) -> Unit) {
    val pins = remember { mutableStateListOf(*Array(labels.size) { "" }) }
    val same = labels.size < 3 || pins[1] == pins[2]
    Sheet(title, close, text, action, enabled && pins.all(At::isValidPin) && same, onAction = { ok(pins.toList()); close() }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { i, l -> Field(pins[i], "$l (${t(S.vehicle_pin_digits)})", Glyph.KEY_ROUND, keyboard = KeyboardType.NumberPassword, secret = true, attention = i == 2 && pins[2].length == 6 && !same) { v -> pins[i] = v.filter { it in '0'..'9' }.take(6) } }
            more?.invoke()
        }
    }
}
