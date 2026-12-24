package app.flexmate.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.flexmate.lock.AutoLockSettings
import kotlinx.coroutines.flow.MutableStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Parked(val lat: Double, val lon: Double, val time: Long, val locked: Boolean)

data class Prefs(
    val address: String? = null, /** -1 when Android did not say (below 15). */ val addressType: Int = -1, val name: String? = null, val demo: Boolean = false,
    val autoLock: AutoLockSettings = AutoLockSettings(), val trackRoute: Boolean = true, val alerts: Boolean = true,
    val warnUnlocked: Boolean = true, val autoPair: Boolean = true, val parked: Parked? = null, val lastBattery: Int? = null, val capacityWh: Int = app.flexmate.ride.Range.DEFAULT_CAPACITY_WH,
    /** Battery percentage at which to report charging; 0 is never. */
    val chargeTarget: Int = 100, val rideSummary: Boolean = true,
    val identity: app.flexmate.protocol.Identity? = null,
    /** Service data from the scooter, and the odometer when the rider last noted a service. */
    val serviceInterval: Int? = null, val serviceLast: Int = 0, val serviceDone: Int = 0,
    /** Last odometer reading in kilometres, and whether the scooter sends miles once its display is set to miles. */
    val odometerKm: Int? = null, val sendsMiles: Boolean? = null,
    /** The app's own look. [language] is only used below Android 13; from there on Android remembers it. */
    val language: String? = null, val light: Boolean = false, val miles: Boolean = false, val mapLayer: MapLayer = MapLayer.LAST,
    /** The rider's own scooter while the demo is on, so that leaving the demo brings it back as it was. */
    val shelf: Scooter? = null,
) {
    val paired get() = demo || address != null
    val service get() = serviceInterval?.let { app.flexmate.protocol.Service(it, maxOf(serviceLast, serviceDone)) }
    /** What the scooter calls itself; until it has been read, the name it broadcasts. */
    val modelName get() = identity?.run { type.ifEmpty { model } }?.takeIf { it.isNotEmpty() } ?: name

    /** Everything that belongs to one particular scooter. */
    val scooter get() = Scooter(address, addressType, name, parked, lastBattery, identity, serviceInterval, serviceLast, serviceDone, odometerKm, sendsMiles)
    fun with(s: Scooter) = copy(address = s.address, addressType = s.addressType, name = s.name, parked = s.parked, lastBattery = s.lastBattery, identity = s.identity,
        serviceInterval = s.serviceInterval, serviceLast = s.serviceLast, serviceDone = s.serviceDone, odometerKm = s.odometerKm, sendsMiles = s.sendsMiles)
}

enum class MapLayer { LAST, ALL, NONE }

data class Scooter(
    val address: String? = null, val addressType: Int = -1, val name: String? = null, val parked: Parked? = null, val lastBattery: Int? = null,
    val identity: app.flexmate.protocol.Identity? = null, val serviceInterval: Int? = null, val serviceLast: Int = 0, val serviceDone: Int = 0,
    val odometerKm: Int? = null, val sendsMiles: Boolean? = null,
)

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val flow = MutableStateFlow(load())
    val value get() = flow.value

    @Synchronized fun update(change: (Prefs) -> Prefs) {
        val p = change(flow.value)
        flow.value = p
        sp.edit {
            putBoolean("demo", p.demo); put("", p.scooter); putBoolean("shelved", p.shelf != null); put("shelf.", p.shelf ?: Scooter())
            putString("language", p.language); putBoolean("light", p.light); putBoolean("miles", p.miles); putString("mapLayer", p.mapLayer.name)
            p.autoLock.let {
                putBoolean("walkAway", it.walkAway); putInt("farRssi", it.farRssi); putBoolean("idle", it.idle)
                putInt("idleMinutes", it.idleMinutes); putBoolean("autoUnlock", it.autoUnlock)
            }
            putBoolean("trackRoute", p.trackRoute); putBoolean("alerts", p.alerts); putBoolean("warnUnlocked", p.warnUnlocked); putBoolean("autoPair", p.autoPair)
            putInt("capacityWh", p.capacityWh)
            putInt("chargeTarget", p.chargeTarget); putBoolean("rideSummary", p.rideSummary)
        }
    }

    private fun android.content.SharedPreferences.Editor.put(at: String, s: Scooter) {
        putString(at + "address", s.address); putInt(at + "addressType", s.addressType); putString(at + "name", s.name)
        putString(at + "parked", s.parked?.let { "${it.lat},${it.lon},${it.time},${it.locked}" }); putInt(at + "lastBattery", s.lastBattery ?: -1)
        putString(at + "identity", s.identity?.encode()); putInt(at + "serviceInterval", s.serviceInterval ?: -1); putInt(at + "serviceLast", s.serviceLast); putInt(at + "serviceDone", s.serviceDone)
        putInt(at + "odometerKm", s.odometerKm ?: -1); putInt(at + "sendsMiles", when (s.sendsMiles) { null -> -1; false -> 0; true -> 1 })
    }

    private fun scooter(at: String) = Scooter(
        sp.getString(at + "address", null), sp.getInt(at + "addressType", -1), sp.getString(at + "name", null),
        sp.getString(at + "parked", null)?.split(",")?.let { Parked(it[0].toDouble(), it[1].toDouble(), it[2].toLong(), it[3].toBoolean()) }, sp.getInt(at + "lastBattery", -1).takeIf { it >= 0 },
        sp.getString(at + "identity", null)?.let(app.flexmate.protocol.Identity::decode), sp.getInt(at + "serviceInterval", -1).takeIf { it > 0 }, sp.getInt(at + "serviceLast", 0), sp.getInt(at + "serviceDone", 0),
        sp.getInt(at + "odometerKm", -1).takeIf { it >= 0 }, when (sp.getInt(at + "sendsMiles", -1)) { 0 -> false; 1 -> true; else -> null },
    )

    private fun load(): Prefs {
        val d = AutoLockSettings()
        return Prefs(
            demo = sp.getBoolean("demo", false),
            autoLock = AutoLockSettings(
                sp.getBoolean("walkAway", d.walkAway), sp.getInt("farRssi", d.farRssi), sp.getBoolean("idle", d.idle),
                sp.getInt("idleMinutes", d.idleMinutes), sp.getBoolean("autoUnlock", d.autoUnlock),
            ),
            trackRoute = sp.getBoolean("trackRoute", true), alerts = sp.getBoolean("alerts", true), warnUnlocked = sp.getBoolean("warnUnlocked", true), autoPair = sp.getBoolean("autoPair", true),
            capacityWh = sp.getInt("capacityWh", Prefs().capacityWh), chargeTarget = sp.getInt("chargeTarget", 100), rideSummary = sp.getBoolean("rideSummary", true),
            language = sp.getString("language", null), light = sp.getBoolean("light", false), miles = sp.getBoolean("miles", false),
            mapLayer = MapLayer.entries.firstOrNull { it.name == sp.getString("mapLayer", null) } ?: MapLayer.LAST, shelf = if (sp.getBoolean("shelved", false)) scooter("shelf.") else null,
        ).with(scooter(""))
    }
}

/** The scooter PIN, encrypted with a key that never leaves this phone's Keystore. */
class PinVault(context: Context) {
    private val sp = context.getSharedPreferences("pin", Context.MODE_PRIVATE)
    val isSet = MutableStateFlow(sp.contains("pin"))

    fun get(): String? = runCatching {
        val (iv, data) = sp.getString("pin", null)?.split(":")?.map { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        String(Cipher.getInstance(ALGO).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(data))
    }.getOrNull()

    fun set(pin: String?) {
        if (pin == null) sp.edit { remove("pin") } else {
            val c = Cipher.getInstance(ALGO).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = c.doFinal(pin.toByteArray())
            sp.edit { putString("pin", listOf(c.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }) }
        }
        isSet.value = pin != null
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("pin", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("pin", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private companion object { const val ALGO = "AES/GCM/NoPadding" }
}
