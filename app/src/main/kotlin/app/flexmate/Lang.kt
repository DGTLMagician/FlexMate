package app.flexmate

import android.app.LocaleManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.flexmate.R.string as S
import app.flexmate.data.Prefs
import app.flexmate.protocol.Units
import java.util.Locale

/** Language, units and theme as the rider chose them. Readable everywhere; a screen that reads them follows a change at once. */
object Look {
    val languages = listOf("nl" to "Nederlands", "de" to "Deutsch", "en" to "English")

    private var texts by mutableStateOf<Resources?>(null)
    var language by mutableStateOf("en"); private set
    var miles by mutableStateOf(false); private set
    var light by mutableStateOf(false); private set
    /** Numbers and dates follow the language; the country only decides how they are written. */
    val locale: Locale get() = when (language) { "nl" -> Locale.forLanguageTag("nl-NL"); "de" -> Locale.GERMANY; else -> Locale.UK }

    fun text(@StringRes id: Int, args: Array<out Any>): String = texts!!.let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

    /** Call at the start, when the phone's configuration changes and when a setting changes. */
    fun refresh(c: Context, p: Prefs) {
        miles = p.miles; light = p.light
        val asked = if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language else p.language
        val wanted = asked ?: Resources.getSystem().configuration.locales[0].language
        language = if (languages.any { it.first == wanted }) wanted else "en"
        texts = c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocales(LocaleList(locale)) }).resources
    }

    /** From Android 13 the choice is Android's own app language, so it also shows in the phone's settings. */
    fun setLanguage(c: Context, code: String) {
        if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(code)
    }

    /** Lets the window and the start screen follow the theme too. */
    fun applyTheme(c: Context, light: Boolean) =
        c.getSystemService(UiModeManager::class.java).setApplicationNightMode(if (light) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES)

    fun distance(km: Double) = if (miles) km / Units.KM_PER_MILE else km
    val distanceUnit get() = if (miles) "mi" else "km"
    val speedUnit get() = if (miles) "mph" else "km/h"
}

/** A text from the string table, in the app's language. */
fun t(@StringRes id: Int, vararg args: Any): String = Look.text(id, args)

/** Messages from the Bluetooth layer are written in English there; this is what the rider sees. */
fun trMessage(en: String) = MESSAGES[en]?.let { t(it) } ?: en

private val MESSAGES = mapOf(
    "The scooter rejected the PIN. Change it in Settings." to S.msg_pin_rejected,
    "This scooter needs its PIN to lock. Enter it in Settings." to S.msg_pin_needed,
    "The scooter did not lock." to S.msg_not_locked,
    "The scooter did not unlock." to S.msg_not_unlocked,
    "The scooter did not confirm the change." to S.msg_not_confirmed,
    "Waiting for the scooter's first data." to S.msg_no_data_yet,
    "No live data from the scooter." to S.msg_no_live,
    "Stop the scooter first." to S.msg_stop,
    "The scooter is not connected." to S.msg_offline,
    "The scooter did not accept the command." to S.msg_refused,
    "The scooter did not answer." to S.msg_no_answer,
    "All NFC tags have been removed." to S.msg_nfc_cleared,
    "The PIN has been changed." to S.msg_pin_changed,
    "That is not the scooter's PIN." to S.msg_wrong_pin,
    "The scooter did not confirm the new PIN. Try the old one if locking fails." to S.msg_new_pin_unsure,
    "The scooter has a new name." to S.msg_renamed,
    "The connection was lost." to S.msg_lost,
)
