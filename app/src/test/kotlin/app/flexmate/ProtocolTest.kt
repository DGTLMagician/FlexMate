package app.flexmate

import app.flexmate.protocol.*
import org.junit.Assert.*
import org.junit.Test

fun hex(s: String) = s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

/** Byte vectors captured from a real scooter and the original app (via Erup's test suite). */
class ProtocolTest {
    private val f1 = hex("ab 00 19 01 02 62 00 64 00 64 01 9c 00 00 16 16 00 00 00 00 18 0c 02 06 df")
    private val f2 = hex("ab 01 19 03 06 0c 15 00 00 00 01 00 00 00 00 00 00 00 00 00 00 00 00 c3 fe")
    private val limits = (TelemetryDecoder().feed(f2).single() as Frame.LimitsFrame).limits

    @Test fun crcCheckValue() = assertEquals(0x4B37, Crc16.modbus("123456789".toByteArray()))

    @Test fun parsesLiveCapture() {
        val l = (TelemetryDecoder().feed(f1).single() as Frame.LiveFrame).live
        assertEquals(98, l.battery); assertEquals(0.1, l.speedKmh(limits), 1e-9)
        assertEquals(41.2, l.voltage, 1e-9); assertEquals(22, l.motorTemp)
        assertEquals(2.4, l.totalKm, 1e-9); assertEquals(Gear.SPORT, l.word.gear); assertFalse(l.word.locked)
    }

    @Test fun signedValues() {
        val p = f1.copyOf(23); p[12] = 0xFF.toByte(); p[13] = 0x80.toByte(); p[14] = -5
        val l = (TelemetryDecoder().feed(Crc16.append(p)).single() as Frame.LiveFrame).live
        assertEquals(-2.0, l.current, 1e-9); assertEquals(-5, l.controllerTemp)
    }

    @Test fun reassemblesFragmentsAndResyncs() {
        val d = TelemetryDecoder()
        val bad = f1.copyOf().also { it[12] = 0x55 }
        val stream = hex("00 11 ab ff") + f1 + bad + f2 + f1
        assertEquals(3, stream.toList().chunked(20).flatMap { d.feed(it.toByteArray()) }.size)
        val one = TelemetryDecoder()
        assertEquals(2, (f1 + f2).flatMap { one.feed(byteArrayOf(it)) }.size)
    }

    @Test fun controlFramesMatchCaptures() {
        val w = ControlWord(0x0c02)
        assertArrayEquals(hex("ab 00 0a 82 03 06 0c 15 57 fe"), ControlFrame.make(w, limits))
        assertArrayEquals(hex("ab 00 0a 81 03 06 0c 15 13 fe"), ControlFrame.make(w.withGear(Gear.COMFORT), limits))
        assertArrayEquals(hex("ab 00 0a 84 03 06 0c 15 df fe"), ControlFrame.make(ControlWord(0x0c00).with(ControlWord.HEADLIGHT, true), limits))
        assertArrayEquals(hex("ab 00 0a 92 03 06 0c 15 96 3d"), ControlFrame.make(w.with(ControlWord.CRUISE, true), limits))
    }

    @Test fun speedCapsAreAlwaysEchoed() {
        for (raw in listOf(0, 0x0c02, 0xFFFF, 0x8a65, 0x0800)) {
            val f = ControlFrame.make(ControlWord(raw), limits)
            assertArrayEquals(hex("03 06 0c 15"), f.copyOfRange(4, 8)); assertTrue(Crc16.isValid(f))
        }
    }

    @Test fun lockFramesMatchOriginalApp() {
        assertArrayEquals(hex("01 03 00 00 00 05 85 c9"), Bridge.READ_WORD.frame)
        assertArrayEquals(hex("01 10 00 00 00 01 02 0a 00 a0 f0"), Bridge.writeWord(ControlWord(0x0A00)))
        assertArrayEquals(hex("01 10 00 00 00 01 02 02 00 a7 30"), Bridge.writeWord(ControlWord(0x0200)))
    }

    @Test fun lockChangesOnlyTheLockBit() {
        assertEquals(0x0200, ControlWord(0x0A00).withLocked(true).raw)
        assertEquals(0x0A00, ControlWord(0x0200).withLocked(false).raw)
        assertTrue(ControlWord(0x0200).locked)
        for (raw in listOf(0, 0xFFFF, 0x8a65)) assertEquals(raw and 0x0800.inv(), ControlWord(raw).withLocked(true).raw)
    }

    @Test fun decodesBridgeReplies() {
        val read = Crc16.append(hex("01 03 00 00 0a 0a 00 00 00 00 00 00 00 00 00"))
        val ack = Crc16.append(hex("01 10 00 00 00 01"))
        val err = Crc16.append(hex("01 83 02"))
        val d = BridgeDecoder()
        assertTrue(d.feed(hex("55") + read.copyOf(6)).isEmpty())
        val out = d.feed(read.copyOfRange(6, read.size) + ack + err)
        val data = out[0] as BridgeReply.Data
        assertEquals(3 to 0, data.function to data.address)
        assertArrayEquals(hex("0a 00 00 00 00 00 00 00 00 00"), data.payload)
        assertEquals(listOf(BridgeReply.Written, BridgeReply.Error(3, 2)), out.drop(1))
    }

    @Test fun atCommands() {
        assertEquals("AT+PWD[123456]", String(At.verifyPin("123456")))
        assertThrows(IllegalArgumentException::class.java) { At.verifyPin("12a456") }
        assertEquals(At.Reply(true, "PWD", "Y"), At.parse("OK+PWD:Y\r\n".toByteArray()))
        assertEquals("PWDM", At.parse("ERR+PWDM".toByteArray())?.key)
        assertEquals("B", At.parse("OK+TYPE:B".toByteArray())?.value)
        assertNull(At.parse("garbage".toByteArray()))
    }
}
