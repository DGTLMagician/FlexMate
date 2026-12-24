package app.flexmate

import app.flexmate.protocol.*
import org.junit.Assert.*
import org.junit.Test

/** Layouts taken from the parsers in the official Pure 1.0.4 app. */
class ScooterInfoTest {
    private fun reply(q: BridgeRead, payload: ByteArray) = Crc16.append(bytes(1, q.function, 0, q.address, payload.size) + payload)

    /** Answers every request from two tables, through the real decoder and in small fragments. */
    private fun readAll(text: ByteArray, serial: ByteArray, regs: ByteArray): Map<BridgeRead, ByteArray> {
        val d = BridgeDecoder()
        return InfoReader.all.associateWith { q ->
            val (t, at) = when (q.function) { 7 -> text to q.address; 8 -> serial to q.address; else -> regs to q.address * 2 }
            val out = reply(q, t.copyOfRange(at, at + q.count * 2)).toList().chunked(20).flatMap { d.feed(it.toByteArray()) }
            val r = out.single() as BridgeReply.Data
            assertEquals(q.function to q.address, r.function to r.address)
            r.payload
        }
    }

    private val names = ByteArray(80).also { b -> listOf("MODEL", "HW1", "BL2", "FW3", "ABCDEFGHIJKLMNOP").forEachIndexed { i, s -> s.toByteArray().copyInto(b, i * 16) } }
    private val regs = ByteArray(160).also { b ->
        mapOf(9 to 15000, 11 to 1280, 19 to 390, 23 to 254, 32 to 250, 51 to 5, 52 to 10, 74 to 1, 75 to 2, 76 to 500).forEach { (r, v) -> bytes(v shr 8, v and 255).copyInto(b, r * 2) }
    }

    @Test fun requestsMatchTheOfficialApp() {
        assertArrayEquals(Crc16.append(hex("01 07 00 08 00 04")), InfoReader.controller[1].frame)
        assertEquals(listOf(0 to 16, 16 to 16, 32 to 16, 48 to 16, 64 to 15), InfoReader.params.map { it.address to it.count })
        assertTrue("reading only", InfoReader.all.all { it.function in listOf(3, 7, 8) })
    }

    @Test fun readsIdentityAndParams() {
        val r = readAll(names, "SN12345678901X".toByteArray().copyOf(16), regs)
        assertEquals(Identity("MODEL", "SN12345678901", "FW3", "HW1", "BL2", "ABCDEFGHIJKLMNOP"), InfoReader.identity(r))
        val p = InfoReader.params(r)!!
        assertEquals(39.0, p.cutOffVolt, 1e-9); assertEquals(20.0, p.maxDischargeA, 1e-9); assertEquals(25.0, p.speedLimitKmh, 1e-9)
        assertEquals(10.0, p.wheelInch, 1e-9); assertEquals(5, p.throttleResponse); assertEquals(10, p.autoOffMin)
        assertEquals(65538, p.lastServiceKm); assertEquals(500, p.serviceIntervalKm)
    }

    @Test fun missingBlocksGiveNoParams() {
        val r = readAll(names, ByteArray(16), regs)
        assertNull(InfoReader.params(r - InfoReader.params[2]))
        assertEquals("", InfoReader.identity(emptyMap()).model); assertTrue(InfoReader.identity(emptyMap()).empty)
    }

    @Test fun identitySurvivesStorage() {
        val id = Identity("M", "S", "F", "H", "B", "U", "T", "")
        assertEquals(id, Identity.decode(id.encode())); assertNull(Identity.decode("x"))
    }

    @Test fun milesAreRecognisedByTheOdometer() {
        assertEquals(true, Units.sendsMiles(318.0, 197.6)); assertEquals(false, Units.sendsMiles(318.0, 318.4))
        assertNull(Units.sendsMiles(5.0, 3.1)); assertNull(Units.sendsMiles(318.0, 250.0))
        val l = Live(50, 10_000, 40.0, 0.0, 20, 20, 1.0, 100.0, ControlWord(0)).fromMiles()
        assertEquals(16.093, l.speedKmh(null), 0.001); assertEquals(160.93, l.totalKm, 0.01)
    }

    @Test fun serviceCountsFromTheLastOne() {
        assertEquals(-20.0, Service(300, 0).kmLeft(320.0), 1e-9); assertEquals(280.0, Service(300, 300).kmLeft(320.0), 1e-9)
    }

    @Test fun commandsMatchTheOfficialApp() {
        assertEquals("AT+PWDM[123456]", String(At.changePin("123456"))); assertEquals("AT+TYPE[B", String(At.setPinEnabled(true)))
        assertEquals("AT+NAME[ZYD_Piet-1]", String(At.rename("Piet-1"))); assertThrows(IllegalArgumentException::class.java) { At.rename("a b") }
        assertEquals("AT+NFC[0]", String(At.setNfc(false))); assertEquals("AT+TLVOICEOFF[1]", String(At.setSignalMuted(true)))
        assertEquals(At.Reply(true, "TLVOICEOFF", "1"), At.parse("OK+TLVOICEOFF:1".toByteArray()))
        assertEquals(At.Reply(true, "DEL", "1"), At.parse("OK+DEL:1".toByteArray())); assertEquals("DEVICE", At.parse("OK+DEVICE:X".toByteArray())?.key)
    }

    @Test fun ambientAndMilesLeaveTheRestAlone() {
        val limits = Limits(3, SpeedCaps(6, 12, 21), 0); val w = ControlWord(0x0c02)
        val before = ControlFrame.make(w, limits)
        assertEquals(1 shl 6, ControlFrame.make(w.with(ControlWord.IMPERIAL, true), limits)[3].toInt() xor before[3].toInt())
        assertEquals(1 shl 3, ControlFrame.make(w.with(ControlWord.AMBIENT, true), limits)[3].toInt() xor before[3].toInt())
    }
}
