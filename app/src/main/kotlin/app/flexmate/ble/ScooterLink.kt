package app.flexmate.ble

import app.flexmate.protocol.*
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class LinkState { IDLE, BLUETOOTH_OFF, SEARCHING, CONNECTING, CONNECTED }

class LinkException(message: String) : Exception(message)

data class Lost(val outOfRange: Boolean)

/** What the rest of the app needs from a scooter; implemented by real Bluetooth and by the demo scooter. */
interface ScooterLink {
    val state: StateFlow<LinkState>
    val frames: SharedFlow<Frame>
    val rssi: SharedFlow<Int>
    val lost: SharedFlow<Lost>
    fun start()
    fun stop()
    suspend fun sendControl(frame: ByteArray)
    /** Reads the control word in bridge mode; with [change] also writes it and reads it back. */
    suspend fun controlWord(change: ((ControlWord) -> ControlWord)? = null): ControlWord
    /** Reads information blocks in bridge mode. Blocks this model refuses or does not know are left out. */
    suspend fun read(requests: List<BridgeRead>): Map<BridgeRead, ByteArray>
    suspend fun command(cmd: ByteArray, replyKey: String): At.Reply
}
