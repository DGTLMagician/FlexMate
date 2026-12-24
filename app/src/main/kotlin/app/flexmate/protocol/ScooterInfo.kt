package app.flexmate.protocol

/** Who the scooter is, as told by its controller. Kept on the phone so the serial number is at hand when the scooter is not. */
data class Identity(
    val model: String = "", val serial: String = "", val firmware: String = "", val hardware: String = "", val bootloader: String = "",
    val uniqueCode: String = "", val type: String = "", val display: String = "",
) {
    private val fields get() = listOf(model, serial, firmware, hardware, bootloader, uniqueCode, type, display)
    val empty get() = fields.all { it.isEmpty() }
    fun encode() = fields.joinToString("\n")

    companion object {
        fun decode(s: String): Identity? = s.split("\n").takeIf { it.size == 8 }?.let { Identity(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7]) }
    }
}

/** Controller settings. The app only ever reads these. */
data class ControllerParams(
    val cutOffVolt: Double, val maxDischargeA: Double, val maxBrakeA: Double, val speedLimitKmh: Double, val wheelInch: Double,
    val throttleResponse: Int, val brakeResponse: Int, val cruiseDelayS: Int, val autoOffMin: Int,
    val lastServiceKm: Int, val serviceIntervalKm: Int,
)

/** Reading the controller's information blocks. The requests are the same ones the official app sends. */
object InfoReader {
    val controller = (0 until 80 step 8).map { BridgeRead(7, it, 4) }
    val serial = listOf(BridgeRead(8, 0, 4), BridgeRead(8, 8, 4))
    val params = listOf(0, 16, 32, 48).map { BridgeRead(3, it, 16) } + BridgeRead(3, 64, 15)
    val all = controller + serial + params

    fun identity(r: Map<BridgeRead, ByteArray>): Identity {
        val c = join(r, controller, 80, 1)
        fun field(i: Int) = text(c, i * 16)
        val sn = text(join(r, serial, 16, 1), 0)
        return Identity(field(0), if (sn.length == 14) sn.dropLast(1) else sn, field(3), field(1), field(2), field(4))
    }

    /** Null unless every block arrived: a half-read table would show zeros as if they were real. */
    fun params(r: Map<BridgeRead, ByteArray>): ControllerParams? {
        if (params.any { (r[it]?.size ?: 0) < it.count * 2 }) return null
        val b = join(r, params, 160, 2)
        fun reg(i: Int) = b.u16(i * 2)
        return ControllerParams(
            cutOffVolt = reg(19) / 10.0, maxDischargeA = reg(11) / 64.0, maxBrakeA = reg(12) / 64.0, speedLimitKmh = reg(32) / 10.0, wheelInch = reg(23) / 25.4,
            throttleResponse = reg(9) * 10 / 30000, brakeResponse = reg(10) * 10 / 30000, cruiseDelayS = reg(51), autoOffMin = reg(52),
            lastServiceKm = (reg(74) shl 16) or reg(75), serviceIntervalKm = reg(76).takeIf { it > 0 } ?: 300,
        )
    }

    /** [scale] is the number of bytes per address: 1 for the text blocks, 2 for registers. */
    private fun join(r: Map<BridgeRead, ByteArray>, reads: List<BridgeRead>, size: Int, scale: Int) = ByteArray(size).also { out ->
        reads.forEach { q -> r[q]?.let { it.copyInto(out, q.address * scale, 0, minOf(it.size, q.count * 2)) } }
    }

    private fun text(b: ByteArray, from: Int): String {
        val part = b.copyOfRange(from, from + 16)
        val end = part.indexOf(0).let { if (it < 0) 16 else it }
        return String(part, 0, end, Charsets.UTF_8).filter { it in ' '..'~' }.trim()
    }
}

object Units {
    const val KM_PER_MILE = 1.609344

    /**
     * With the display on miles, does the scooter also send miles? Only the odometer can tell, by comparing it with
     * the last reading in kilometres. Null when that is not conclusive.
     */
    fun sendsMiles(lastKm: Double, seen: Double): Boolean? = when {
        lastKm < 20 -> null
        seen / lastKm in 0.60..0.65 -> true
        seen / lastKm >= 0.98 -> false
        else -> null
    }
}

/** Service is due a fixed distance after the last one, which is either known to the scooter or noted by the rider. */
data class Service(val intervalKm: Int, val lastKm: Int) {
    fun kmLeft(odometerKm: Double) = lastKm + intervalKm - odometerKm
}
