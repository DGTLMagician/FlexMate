package app.flexmate.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.Prefs
import app.flexmate.lock.AutoLockSettings
import kotlin.math.roundToInt

private enum class Pick { DISTANCE, IDLE, PIN, CHARGE, CAPACITY, LANGUAGE, THEME, UNITS, DEMO, ABOUT }

/** How the app behaves. The scooter's own settings are under Mijn step. */
@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(step: ScooterController, ui: ScooterUi, prefs: Prefs) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val lock = prefs.autoLock
    fun set(f: (Prefs) -> Prefs) = step.settings.update(f)
    fun setLock(f: (AutoLockSettings) -> AutoLockSettings) = set { it.copy(autoLock = f(it.autoLock)) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    fun close() { pick = null }
    val pinSet by step.pin.isSet.collectAsStateWithLifecycle()
    var batteryFree by remember { mutableStateOf(true) }
    var alwaysLocation by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        batteryFree = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        alwaysLocation = context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }

    Page({ TopBar(t(S.settings_title)) }) {
        Section(t(S.settings_lock), t(S.settings_lock_note), first = true) {
            ListGroup {
                SwitchRow(Glyph.LOCK, t(S.settings_lock_on_leave), lock.walkAway) { v -> setLock { it.copy(walkAway = v) } }
                if (lock.walkAway || lock.autoUnlock) ListRow(Glyph.BLUETOOTH, t(S.settings_distance), ui.signal?.let { t(S.settings_distance_now, it) }, "${lock.farRssi} dBm") { pick = Pick.DISTANCE }
                ListRow(Glyph.TIMER, t(S.settings_lock_after_idle), value = if (lock.idle) "${lock.idleMinutes} min" else t(S.value_off)) { pick = Pick.IDLE }
                SwitchRow(Glyph.LOCK_OPEN, t(S.settings_unlock_on_return), lock.autoUnlock, t(S.settings_unlock_on_return_sub)) { v -> setLock { it.copy(autoUnlock = v) } }
                SwitchRow(Glyph.TRIANGLE_ALERT, t(S.settings_warn), prefs.warnUnlocked) { v -> set { it.copy(warnUnlocked = v) } }
                if (!prefs.demo) ListRow(Glyph.KEY_ROUND, t(S.settings_saved_pin), value = t(if (pinSet) S.settings_saved_pin_set else S.settings_saved_pin_none)) { pick = Pick.PIN }
            }
        }

        Section(t(S.settings_battery)) {
            ListGroup {
                ListRow(Glyph.BATTERY_CHARGING, t(S.settings_charge_alert), value = if (prefs.chargeTarget == 0) t(S.value_off) else "${prefs.chargeTarget}%") { pick = Pick.CHARGE }
                ListRow(Glyph.BATTERY_FULL, t(S.settings_capacity), value = "${prefs.capacityWh} Wh") { pick = Pick.CAPACITY }
            }
        }

        Section(t(S.settings_rides)) {
            ListGroup {
                SwitchRow(Glyph.ROUTE, t(S.settings_record), prefs.trackRoute, t(S.settings_record_sub)) { v -> set { it.copy(trackRoute = v) } }
                SwitchRow(Glyph.BELL, t(S.settings_summary), prefs.rideSummary) { v -> set { it.copy(rideSummary = v) } }
                SwitchRow(Glyph.THERMOMETER, t(S.settings_alerts), prefs.alerts, t(S.settings_alerts_sub)) { v -> set { it.copy(alerts = v) } }
            }
        }

        if (!batteryFree || !alwaysLocation) {
            Section(t(S.settings_background)) {
                ListGroup {
                    if (!batteryFree) ListRow(Glyph.SMARTPHONE, t(S.settings_background_battery), t(S.settings_background_battery_sub)) { open(context, Intent(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())) }
                    if (!alwaysLocation) ListRow(Glyph.MAP_PIN, t(S.settings_background_location), t(S.settings_background_location_sub)) { open(context, Intent(ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
                }
            }
        }

        Section(t(S.settings_general)) {
            ListGroup {
                ListRow(Glyph.GLOBE, t(S.settings_language), value = Look.languages.first { it.first == Look.language }.second) { pick = Pick.LANGUAGE }
                ListRow(Glyph.SUN_MOON, t(S.settings_theme), value = t(if (prefs.light) S.settings_theme_light else S.settings_theme_dark)) { pick = Pick.THEME }
                ListRow(Glyph.ROAD, t(S.settings_units), value = t(if (prefs.miles) S.unit_miles else S.unit_km)) { pick = Pick.UNITS }
                ListRow(Glyph.HOUSE, t(S.settings_widget)) { LockWidget.pin(context) }
                // With a scooter of their own the rider first hears what the demo means for its lock.
                SwitchRow(Glyph.FLASK_CONICAL, t(S.settings_demo), prefs.demo, t(S.settings_demo_sub)) { on -> if (on) pick = Pick.DEMO else step.endDemo() }
                ListRow(Glyph.INFO, t(S.settings_about), value = version(context)) { pick = Pick.ABOUT }
            }
        }
    }

    when (pick) {
        null -> Unit
        Pick.DISTANCE -> {
            var v by remember { mutableFloatStateOf(lock.farRssi.toFloat()) }
            Sheet(t(S.settings_distance), ::close, t(S.settings_distance_text), t(S.action_apply), onAction = { setLock { it.copy(farRssi = v.roundToInt()) }; close() }) {
                Value("${v.roundToInt()} dBm", ui.signal?.let { t(S.settings_distance_now, it) })
                Slider(v, -95f..-65f, t(S.settings_distance)) { v = it }
            }
        }
        Pick.IDLE -> {
            var on by remember { mutableStateOf(lock.idle) }
            var v by remember { mutableFloatStateOf(lock.idleMinutes.toFloat()) }
            Sheet(t(S.settings_lock_after_idle), ::close, null, t(S.action_apply), onAction = { setLock { it.copy(idle = on, idleMinutes = v.roundToInt()) }; close() }) {
                ListGroup { SwitchRow(Glyph.TIMER, t(S.settings_lock_after_idle), on) { on = it } }
                if (on) { Value("${v.roundToInt()} min", null); Slider(v, 2f..30f, t(S.settings_lock_after_idle)) { v = it } }
            }
        }
        Pick.PIN -> PinSheet(t(S.settings_saved_pin), t(S.settings_saved_pin_text), listOf(t(S.vehicle_pin)), t(S.action_save), true, ::close,
            more = if (pinSet) ({ Button(t(S.action_remove), Modifier.fillMaxWidth(), Rank.TERTIARY, Glyph.TRASH_2) { step.pin.set(null); step.pinChanged(); close() } }) else null) { step.pin.set(it[0]); step.pinChanged() }
        Pick.CHARGE -> ChoiceSheet(t(S.settings_charge_alert), t(S.settings_charge_alert_text), listOf(Choice(80, "80%", t(S.settings_charge_80)), Choice(90, "90%", t(S.settings_charge_90)), Choice(100, "100%", t(S.settings_charge_100)), Choice(0, t(S.value_off), t(S.settings_charge_0))),
            prefs.chargeTarget, ::close) { v -> set { it.copy(chargeTarget = v) } }
        Pick.CAPACITY -> {
            var v by remember { mutableFloatStateOf(prefs.capacityWh.toFloat()) }
            fun wh() = (v / 10).roundToInt() * 10
            Sheet(t(S.settings_capacity), ::close, t(S.settings_capacity_text), t(S.action_apply), onAction = { set { it.copy(capacityWh = wh()) }; close() }) {
                Value("${wh()} Wh", null)
                Slider(v, 200f..1000f, t(S.settings_capacity)) { v = it }
            }
        }
        Pick.LANGUAGE -> ChoiceSheet(t(S.settings_language), null, Look.languages.map { Choice(it.first, it.second) }, Look.language, ::close) { code ->
            set { it.copy(language = code) }; Look.setLanguage(context, code); app.look()
        }
        Pick.THEME -> ChoiceSheet(t(S.settings_theme), null, listOf(Choice(false, t(S.settings_theme_dark)), Choice(true, t(S.settings_theme_light))), prefs.light, ::close) { v ->
            set { it.copy(light = v) }; app.look(); Look.applyTheme(context, v)
        }
        Pick.UNITS -> ChoiceSheet(t(S.settings_units), t(S.settings_units_text), listOf(Choice(false, t(S.unit_km), "km · km/h"), Choice(true, t(S.unit_miles), "mi · mph")), prefs.miles, ::close) { v -> set { it.copy(miles = v) }; app.look() }
        Pick.DEMO -> Sheet(t(S.settings_demo), ::close, t(S.settings_demo_text), t(S.settings_demo_start), icon = Glyph.PLAY, onAction = { close(); step.startDemo() })
        Pick.ABOUT -> Sheet("FlexMate ${version(context)}", ::close, t(S.settings_about_text)) { Text(t(S.settings_about_legal), color = c.textMedium, style = Type.caption) }
    }
}

/** The value a slider stands at, large, because the number matters. */
@Composable
private fun Value(value: String, note: String?) = Column { Text(value, style = Type.h1); note?.let { Text(it, color = c.textMedium, style = Type.bodyS) } }

private fun open(c: Context, i: Intent) { runCatching { c.startActivity(i) } }
private fun version(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""
