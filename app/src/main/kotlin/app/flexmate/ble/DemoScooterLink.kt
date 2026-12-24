package app.flexmate.ble

import app.flexmate.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.max
import kotlin.math.sin

/** A simulated scooter for trying the app without one. It rides 30 s, stops, and then the rider walks away for a while. */
class DemoScooterLink : ScooterLink {
    override val state = MutableStateFlow(LinkState.IDLE)
    override val frames = MutableSharedFlow<Frame>(extraBufferCapacity = 16)
    override val rssi = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    override val lost = MutableSharedFlow<Lost>(extraBufferCapacity = 4)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var word = ControlWord(0x0c02)
    private val limits = Limits(3, SpeedCaps(6, 12, 22), 0x0100)

    override fun start() {
        scope.launch {
            state.value = LinkState.CONNECTING; delay(800)
            state.value = LinkState.CONNECTED
            var speed = 0.0; var battery = 87.0; var trip = 0.0; var tick = 0
            while (true) {
                val t = tick / 5.0
                val riding = t % 80 in 5.0..35.0 && !word.locked
                val goal = if (riding) limits.caps.of(word.gear ?: Gear.SPORT) * (0.85 + 0.15 * sin(t / 5)) else 0.0
                val before = speed
                speed += (goal - speed).coerceIn(-1.6, 0.7)
                if (speed < 0.2 && goal == 0.0) speed = 0.0
                // Locked means parked at home here: on the charger.
                val amps = if (speed == 0.0) (if (word.locked) -1.8 else 0.0) else (speed - before) * 9 + speed * 0.28
                battery = (battery - max(0.0, amps) * 0.0006 + if (speed == 0.0 && word.locked) 0.02 else 0.0).coerceIn(5.0, 100.0)
                trip += speed / 3600 / 5
                frames.emit(Frame.LimitsFrame(limits))
                frames.emit(Frame.LiveFrame(Live(battery.toInt(), (speed * 1000).toInt(), 40.4 - amps * 0.12, amps,
                    31 + (speed / 3).toInt(), 36 + (speed / 2).toInt(), trip, 318.4 + trip, word)))
                if (tick % 5 == 0) rssi.emit(if (t % 80 > 45) -96 else -58)
                tick++; delay(200)
            }
        }
    }

    override fun stop() { scope.cancel(); state.value = LinkState.IDLE }

    override suspend fun sendControl(frame: ByteArray) {
        delay(120)
        val c = frame[3].toInt()
        word = ControlWord((word.raw and 3.inv()) or (c and 3)).with(ControlWord.HEADLIGHT, c and 4 != 0)
            .with(ControlWord.CRUISE, c and 16 != 0).with(ControlWord.IMPERIAL, c and 64 != 0).with(ControlWord.AMBIENT, c and 8 != 0)
    }

    override suspend fun controlWord(change: ((ControlWord) -> ControlWord)?): ControlWord {
        delay(300); change?.let { word = it(word) }; return word
    }

    override suspend fun read(requests: List<BridgeRead>): Map<BridgeRead, ByteArray> {
        delay(900)
        val names = ByteArray(80)
        listOf("DEMO-STEP", "HW 1.0", "BL 1.0", "FW 1.0.4", "DEMO0000").forEachIndexed { i, t -> t.toByteArray().copyInto(names, i * 16) }
        val serial = "DEMO123456789".toByteArray().copyOf(16)
        val regs = ByteArray(160)
        mapOf(9 to 15000, 10 to 21000, 11 to 1280, 12 to 960, 19 to 390, 23 to 254, 32 to 220, 51 to 5, 52 to 5, 75 to 40, 76 to 300)
            .forEach { (r, v) -> bytes(v shr 8, v and 0xFF).copyInto(regs, r * 2) }
        return requests.associateWith { q ->
            val (from, at) = when (q.function) { 7 -> names to q.address; 8 -> serial to q.address; else -> regs to q.address * 2 }
            from.copyOfRange(at, at + q.count * 2)
        }
    }

    private val answers = mutableMapOf("TYPE" to "A", "NFC" to "1", "TLVOICEOFF" to "0", "DEVICE" to "DEMO")

    override suspend fun command(cmd: ByteArray, replyKey: String): At.Reply {
        delay(150)
        val text = String(cmd)
        if (replyKey in answers && '[' in text) answers[replyKey] = text.substringAfter('[').removeSuffix("]")
        return At.Reply(true, replyKey, answers[replyKey] ?: if (replyKey == "DEL") "1" else "Y")
    }
}
