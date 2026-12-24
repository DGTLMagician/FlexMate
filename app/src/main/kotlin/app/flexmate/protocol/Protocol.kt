package app.flexmate.protocol

/*
 * Bluetooth protocol of ZYD_ scooters (Pure Flex). Pure Kotlin, no Android types.
 * Ported from Erup (https://github.com/ouihq/Erup, GPL-3.0) and checked against the official Pure 1.0.4 app.
 */

fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
internal fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
internal fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)

object Crc16 {
    fun modbus(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until length) {
            crc = crc xor data.u8(i)
            repeat(8) { crc = if (crc and 1 == 1) (crc shr 1) xor 0xA001 else crc shr 1 }
        }
        return crc
    }

    fun append(payload: ByteArray): ByteArray {
        val crc = modbus(payload)
        return payload + bytes(crc and 0xFF, crc shr 8)
    }

    fun isValid(frame: ByteArray): Boolean {
        if (frame.size < 3) return false
        val crc = modbus(frame, frame.size - 2)
        return frame.u8(frame.size - 2) == (crc and 0xFF) && frame.u8(frame.size - 1) == (crc shr 8)
    }
}

object Session {
    const val NAME_PREFIX = "ZYD_"
    val START = bytes(0xA5, 0xFF, 0, 0, 0, 0, 0, 0x5A)
    val KEEP_ALIVE = bytes(0xA5, 0x02, 0xFD, 0x5A)
    val ENTER_BRIDGE = bytes(0xA5, 0x00, 0xFF, 0, 0, 0, 0, 0x5A)
    val LEAVE_BRIDGE = START
}

enum class Gear(val label: String) { ECO("Eco"), COMFORT("Comfort"), SPORT("Sport") }

data class SpeedCaps(val eco: Int, val comfort: Int, val sport: Int) {
    fun of(gear: Gear) = when (gear) { Gear.ECO -> eco; Gear.COMFORT -> comfort; Gear.SPORT -> sport }
}

/** Register 0, the scooter's control word. */
@JvmInline
value class ControlWord(val raw: Int) {
    val gear: Gear? get() = Gear.entries.getOrNull(raw and 3)
    val headlight get() = bit(HEADLIGHT)
    val zeroStart get() = bit(BOOT_MODE)
    val imperial get() = bit(IMPERIAL)
    val cruise get() = bit(CRUISE)
    val ambient get() = bit(AMBIENT)

    /** A SET bit means UNLOCKED: confirmed on a real scooter by Erup and by the official app's Lock=0/Unlock=1 list. */
    val locked get() = !bit(UNLOCKED)

    fun bit(i: Int) = raw and (1 shl i) != 0
    fun with(i: Int, on: Boolean) = ControlWord(if (on) raw or (1 shl i) else raw and (1 shl i).inv())
    fun withLocked(locked: Boolean) = with(UNLOCKED, !locked)
    fun withGear(g: Gear) = ControlWord((raw and 3.inv()) or g.ordinal)

    companion object {
        const val HEADLIGHT = 2
        const val BOOT_MODE = 5
        const val IMPERIAL = 6
        const val CRUISE = 9
        const val UNLOCKED = 11
        const val AMBIENT = 15
        /** Telemetry does not follow these two bits; they are only true when read in bridge mode. */
        const val BRIDGE_ONLY_MASK = (1 shl CRUISE) or (1 shl UNLOCKED)
    }
}

data class Live(
    val battery: Int, val speedRaw: Int, val voltage: Double, val current: Double,
    val controllerTemp: Int, val motorTemp: Int, val tripKm: Double, val totalKm: Double, val word: ControlWord,
) {
    val powerW get() = voltage * current
    /** The same reading when the scooter reports in miles. */
    fun fromMiles() = copy(speedRaw = (speedRaw * Units.KM_PER_MILE).toInt(), tripKm = tripKm * Units.KM_PER_MILE, totalKm = totalKm * Units.KM_PER_MILE)
    fun speedKmh(limits: Limits?) = speedRaw / 1000.0 * (if (limits?.scaledSpeed == true) 100 else 1)
}

data class Limits(val cruiseLimit: Int, val caps: SpeedCaps, val flags: Int, val display: String? = null) {
    val scaledSpeed get() = flags and (1 shl 12) != 0
}

sealed interface Frame {
    data class LiveFrame(val live: Live) : Frame
    data class LimitsFrame(val limits: Limits) : Frame
}

/** Reassembles telemetry from BLE fragments and resynchronises after corrupted data. */
class TelemetryDecoder {
    private var buf = ByteArray(0)
    fun reset() { buf = ByteArray(0) }

    fun feed(data: ByteArray): List<Frame> {
        buf += data
        val out = mutableListOf<Frame>()
        while (true) {
            val start = buf.indexOf(0xAB.toByte())
            if (start < 0) { reset(); break }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 3) break
            val len = buf.u8(2)
            if (len !in 5..64) { drop(1); continue }
            if (buf.size < len) break
            val f = buf.copyOf(len)
            if (!Crc16.isValid(f)) { drop(1); continue }
            drop(len)
            if (len == 25 && f.u8(1) == 0) out += Frame.LiveFrame(parseLive(f))
            if (len == 25 && f.u8(1) == 1) out += Frame.LimitsFrame(parseLimits(f))
        }
        return out
    }

    private fun drop(n: Int) { buf = buf.copyOfRange(n, buf.size) }

    private fun parseLive(f: ByteArray) = Live(
        battery = f.u8(5),
        speedRaw = maxOf(f.u16(6), f.u16(8)),
        voltage = f.u16(10) / 10.0,
        current = f.u16(12).toShort() / 64.0,
        controllerTemp = f[14].toInt(), motorTemp = f[15].toInt(),
        tripKm = f.u16(16) / 10.0,
        totalKm = ((f.u8(18) shl 16) or f.u16(19)) / 10.0,
        word = ControlWord(f.u16(21)),
    )

    private fun parseLimits(f: ByteArray) = Limits(f.u8(3), SpeedCaps(f.u8(4), f.u8(5), f.u8(6)), f.u16(10),
        f.u16(18).takeIf { it != 0 }?.let { "%04X V%d.%d.%d".format(it, f.u8(20), f.u8(21), f.u8(22)) })
}

object ControlFrame {
    const val STANDSTILL_KMH = 1.0

    /**
     * Gear, light, cruise and unit changes. The speed limits are always echoed exactly as the scooter reported
     * them: there is deliberately no way to pass other values, because that would change the vehicle's approval.
     */
    fun make(word: ControlWord, limits: Limits): ByteArray {
        var c = word.raw and 3
        if (word.headlight) c = c or (1 shl 2)
        if (word.ambient) c = c or (1 shl 3)
        if (word.cruise) c = c or (1 shl 4)
        if (word.zeroStart) c = c or (1 shl 5)
        if (word.imperial) c = c or (1 shl 6)
        if (!word.locked) c = c or (1 shl 7)
        return Crc16.append(bytes(0xAB, 0, 0x0A, c, limits.cruiseLimit, limits.caps.eco, limits.caps.comfort, limits.caps.sport))
    }
}

/** One read request; [count] is in 16-bit words. */
data class BridgeRead(val function: Int, val address: Int, val count: Int) {
    val frame get() = Crc16.append(bytes(1, function, address shr 8, address and 0xFF, 0, count))
}

/** Modbus-style access to the controller. Reading is free; the only register the app can write is 0, the control word. */
object Bridge {
    val READ_WORD = BridgeRead(3, 0, 5)
    /** [word] must come from a value just read back, so all other bits stay as they were. */
    fun writeWord(word: ControlWord) = Crc16.append(bytes(1, 0x10, 0, 0, 0, 1, 2, word.raw shr 8 and 0xFF, word.raw and 0xFF))
}

sealed interface BridgeReply {
    class Data(val function: Int, val address: Int, val payload: ByteArray) : BridgeReply
    data object Written : BridgeReply
    data class Error(val function: Int, val code: Int) : BridgeReply
}

class BridgeDecoder {
    private var buf = ByteArray(0)
    fun reset() { buf = ByteArray(0) }

    fun feed(data: ByteArray): List<BridgeReply> {
        buf += data
        val out = mutableListOf<BridgeReply>()
        while (buf.size >= 5) {
            val fn = buf.u8(1)
            val len = when {
                buf.u8(0) != 1 -> 0
                fn >= 0x80 -> 5
                fn == 0x10 -> 8
                fn == 3 || fn == 7 || fn == 8 -> if (buf.u8(4) <= 64) 7 + buf.u8(4) else 0
                else -> 0
            }
            if (len == 0) { buf = buf.copyOfRange(1, buf.size); continue }
            if (buf.size < len) break
            val f = buf.copyOf(len)
            if (!Crc16.isValid(f)) { buf = buf.copyOfRange(1, buf.size); continue }
            buf = buf.copyOfRange(len, buf.size)
            when {
                fn >= 0x80 -> out += BridgeReply.Error(fn and 0x7F, f.u8(2))
                fn == 0x10 -> out += BridgeReply.Written
                else -> out += BridgeReply.Data(fn, f.u16(2), f.copyOfRange(5, len - 2))
            }
        }
        return out
    }
}

/** ASCII commands on the second service. */
object At {
    fun isValidPin(pin: String) = pin.length == 6 && pin.all { it in '0'..'9' }
    fun verifyPin(pin: String): ByteArray { require(isValidPin(pin)); return "AT+PWD[$pin]".toByteArray() }
    fun changePin(pin: String): ByteArray { require(isValidPin(pin)); return "AT+PWDM[$pin]".toByteArray() }
    val QUERY_PIN_ENABLED = "AT+TYPE?".toByteArray()
    /** The missing bracket is not a mistake: the official app sends it like this. */
    fun setPinEnabled(on: Boolean) = "AT+TYPE[${if (on) "B" else "A"}".toByteArray()
    val QUERY_DEVICE = "AT+DEVICE?".toByteArray()

    /** The name always keeps its ZYD_ start, or no app would recognise the scooter any more. */
    fun isValidName(suffix: String) = suffix.length in 1..12 && suffix.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
    fun rename(suffix: String): ByteArray { require(isValidName(suffix)); return "AT+NAME[${Session.NAME_PREFIX}$suffix]".toByteArray() }

    // Not in Erup; from the official app, for models that support it.
    val QUERY_NFC = "AT+NFC?".toByteArray()
    fun setNfc(on: Boolean) = "AT+NFC[${if (on) 1 else 0}]".toByteArray()
    val CLEAR_NFC = "AT+DEL[1]".toByteArray()
    val QUERY_SIGNAL_MUTED = "AT+TLVOICEOFF?".toByteArray()
    fun setSignalMuted(muted: Boolean) = "AT+TLVOICEOFF[${if (muted) 1 else 0}]".toByteArray()

    data class Reply(val ok: Boolean, val key: String, val value: String)

    fun parse(data: ByteArray): Reply? {
        val t = String(data, Charsets.UTF_8).trim { it <= ' ' }
        val ok = t.startsWith("OK+")
        if (!ok && !t.startsWith("ERR+")) return null
        val body = t.substringAfter('+')
        val key = listOf("TLVOICEOFF", "DEVICE", "PWDM", "NAME", "TYPE", "PWD", "NFC", "DEL").firstOrNull { body.startsWith(it) } ?: return null
        return Reply(ok, key, body.removePrefix(key).removePrefix(":").removeSurrounding("[", "]").trim())
    }
}
