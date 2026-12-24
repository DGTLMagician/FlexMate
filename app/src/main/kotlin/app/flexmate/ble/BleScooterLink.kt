package app.flexmate.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import app.flexmate.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

private fun uuid(short: String) = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
private val DATA_SERVICE = uuid("f1f0")
private val DATA_WRITE = uuid("f1f1")
private val DATA_NOTIFY = uuid("f1f2")
private val CMD_SERVICE = uuid("f2f0")
private val CMD_WRITE = uuid("f2f1")
private val CMD_NOTIFY = uuid("f2f2")
private val CCCD = uuid("2902")

/**
 * Owns the GATT connection. Everything, including GATT callbacks, runs on one handler thread, so the state needs
 * no locks; [opMutex] only makes sure a single GATT operation is outstanding, which Android requires.
 *
 * Timing rules (keep-alive, the pause after bridge mode, stall recovery) follow Erup's tests on a real scooter.
 */
@SuppressLint("MissingPermission")
class BleScooterLink(private val context: Context, private val address: String, private val addressType: Int) : ScooterLink {
    override val state = MutableStateFlow(LinkState.IDLE)
    override val frames = MutableSharedFlow<Frame>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val rssi = MutableSharedFlow<Int>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val lost = MutableSharedFlow<Lost>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val thread = HandlerThread("scooter-ble").apply { start() }
    private val handler = Handler(thread.looper)
    private val scope = CoroutineScope(SupervisorJob() + handler.asCoroutineDispatcher())
    private val adapter get() = context.getSystemService(BluetoothManager::class.java).adapter

    private var gatt: BluetoothGatt? = null
    private var session: Job? = null
    private var reconnect: Job? = null
    private var directAttempts = 0

    private val opMutex = Mutex()
    private val bridgeMutex = Mutex()
    private val commandMutex = Mutex()
    private var pendingOp: CompletableDeferred<Boolean>? = null
    private val telemetry = TelemetryDecoder()
    private val bridgeDecoder = BridgeDecoder()
    private var bridgeReplies: Channel<BridgeReply>? = null
    private var commandReplies: Channel<At.Reply>? = null
    private var ready = false
    private var lastFrame = 0L
    private var lastKeepAlive = 0L
    private var holdKeepAliveUntil = 0L
    private var liveFrames = 0

    private val bluetoothSwitch = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> { directAttempts = 0; connect() }
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> { drop(); state.value = LinkState.BLUETOOTH_OFF }
            }
        }
    }

    override fun start() {
        context.registerReceiver(bluetoothSwitch, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), null, handler)
        scope.launch { connect() }
    }

    override fun stop() {
        runCatching { context.unregisterReceiver(bluetoothSwitch) }
        handler.post {
            drop(); state.value = LinkState.IDLE
            scope.cancel(); thread.quitSafely()
        }
    }

    // --- connecting ---

    private fun connect() {
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled) { state.value = LinkState.BLUETOOTH_OFF; return }
        drop()
        state.value = LinkState.SEARCHING
        val device = if (Build.VERSION.SDK_INT >= 33 && addressType >= 0) adapter.getRemoteLeDevice(address, addressType) else adapter.getRemoteDevice(address)
        // A direct connect is quick but times out; a pending one waits forever at low power until the scooter shows up.
        val pending = directAttempts >= 2
        directAttempts++
        gatt = device.connectGatt(context, pending, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler)
        if (gatt == null) scheduleReconnect(5_000)
    }

    private fun scheduleReconnect(delayMs: Long) {
        reconnect?.cancel()
        reconnect = scope.launch { delay(delayMs); connect() }
    }

    private fun drop() {
        reconnect?.cancel(); session?.cancel(); session = null
        ready = false; liveFrames = 0
        pendingOp?.complete(false); pendingOp = null
        bridgeReplies?.close(); commandReplies?.close()
        telemetry.reset(); bridgeDecoder.reset()
        gatt?.let { it.disconnect(); it.close() }
        gatt = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) { if (newState == BluetoothProfile.STATE_CONNECTED) g.close(); return }
            Log.i(TAG, "connection state=$newState status=$status")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                state.value = LinkState.CONNECTING
                session = scope.launch { runSession(g) }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasConnected = state.value == LinkState.CONNECTED
                drop()
                state.value = LinkState.SEARCHING
                // 8 = supervision timeout: the radio link faded. 19 = the scooter ended it, normally by switching off.
                if (wasConnected) { directAttempts = 0; lost.tryEmit(Lost(outOfRange = status == 8)) }
                scheduleReconnect(if (wasConnected) 500 else 2_000)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = opDone(status)
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = opDone(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = opDone(status)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = opDone(status)
        override fun onReadRemoteRssi(g: BluetoothGatt, value: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) rssi.tryEmit(value)
            opDone(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = received(c.uuid, value)

        @Deprecated("Used below Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 33) received(c.uuid, c.value ?: return)
        }
    }

    private fun opDone(status: Int) { pendingOp?.complete(status == BluetoothGatt.GATT_SUCCESS) }

    /** Runs one GATT operation and waits for its callback. */
    private suspend fun op(timeoutMs: Long = 3_000, start: (BluetoothGatt) -> Boolean): Boolean = opMutex.withLock {
        val g = gatt ?: return false
        val done = CompletableDeferred<Boolean>()
        pendingOp = done
        try {
            start(g) && withTimeoutOrNull(timeoutMs) { done.await() } == true
        } finally {
            if (pendingOp === done) pendingOp = null
        }
    }

    // --- session ---

    private suspend fun runSession(g: BluetoothGatt) {
        op { it.requestMtu(200) }
        val ok = op(10_000) { it.discoverServices() } &&
            enableNotify(g, DATA_SERVICE, DATA_NOTIFY) && enableNotify(g, CMD_SERVICE, CMD_NOTIFY)
        if (!ok || !write(DATA_SERVICE, DATA_WRITE, Session.START)) {
            Log.w(TAG, "scooter setup failed, reconnecting")
            drop(); state.value = LinkState.SEARCHING; scheduleReconnect(3_000)
            return
        }
        ready = true
        lastFrame = now()
        coroutineScope {
            launch { keepAliveLoop() }
            launch { while (true) { delay(1_500); if (bridgeReplies == null) op { it.readRemoteRssi() } } }
        }
    }

    private suspend fun enableNotify(g: BluetoothGatt, service: UUID, id: UUID): Boolean {
        val c = g.getService(service)?.getCharacteristic(id) ?: return false
        val d = c.getDescriptor(CCCD) ?: return false
        if (!g.setCharacteristicNotification(c, true)) return false
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return op {
            if (Build.VERSION.SDK_INT >= 33) it.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") { d.value = value; it.writeDescriptor(d) }
        }
    }

    private suspend fun write(service: UUID, id: UUID, data: ByteArray): Boolean = op { g ->
        val c = g.getService(service)?.getCharacteristic(id) ?: return@op false
        // Acknowledged writes, like the official app: unacknowledged ones pile up and starve the scooter of keep-alives.
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, data, type) == BluetoothStatusCodes.SUCCESS
        else @Suppress("DEPRECATION") { c.writeType = type; c.value = data; g.writeCharacteristic(c) }
    }

    private suspend fun writeData(data: ByteArray) {
        if (!write(DATA_SERVICE, DATA_WRITE, data)) throw LinkException("The scooter did not accept the command.")
    }

    private suspend fun keepAlive() {
        val t = now()
        if (!ready || bridgeReplies != null || t < holdKeepAliveUntil) return
        lastKeepAlive = t
        write(DATA_SERVICE, DATA_WRITE, Session.KEEP_ALIVE)
    }

    private suspend fun keepAliveLoop() {
        var burstAt = 0L
        while (true) {
            delay(250)
            if (bridgeReplies != null) { lastFrame = now(); continue }
            val silent = now() - lastFrame
            when {
                silent >= 7_000 -> {
                    Log.w(TAG, "stream silent for $silent ms, reconnecting")
                    val wasConnected = state.value == LinkState.CONNECTED
                    // drop() cancels this session, so nothing after it may suspend.
                    drop(); directAttempts = 0; state.value = LinkState.SEARCHING
                    if (wasConnected) lost.tryEmit(Lost(outOfRange = false))
                    scheduleReconnect(500)
                    return
                }
                // A short burst usually revives a stalled stream without a reconnect (which makes the scooter beep).
                silent >= 4_000 && now() - burstAt > 4_000 -> { burstAt = now(); repeat(3) { keepAlive(); delay(100) } }
                now() - lastKeepAlive >= 1_000 -> keepAlive()
            }
        }
    }

    private fun received(id: UUID, value: ByteArray) {
        when (id) {
            DATA_NOTIFY -> {
                val replies = bridgeReplies
                if (replies != null) { bridgeDecoder.feed(value).forEach { replies.trySend(it) }; return }
                telemetry.feed(value).forEach { f ->
                    lastFrame = now()
                    if (state.value != LinkState.CONNECTED) { state.value = LinkState.CONNECTED; directAttempts = 0 }
                    frames.tryEmit(f)
                    if (f is Frame.LiveFrame && ++liveFrames % 5 == 0) scope.launch { keepAlive() }
                }
            }
            CMD_NOTIFY -> At.parse(value)?.let { commandReplies?.trySend(it) }
        }
    }

    // --- commands ---

    private suspend fun <T> onLink(block: suspend () -> T): T = withContext(scope.coroutineContext.minusKey(Job)) {
        if (!ready) throw LinkException("The scooter is not connected.")
        block()
    }

    override suspend fun sendControl(frame: ByteArray) = onLink { bridgeMutex.withLock { writeData(frame) } }

    /** Runs [block] while the controller answers directly; telemetry pauses meanwhile. */
    private suspend fun <T> bridge(timeoutMs: Long, block: suspend (Channel<BridgeReply>) -> T): T = onLink {
        bridgeMutex.withLock {
            val replies = Channel<BridgeReply>(Channel.UNLIMITED)
            bridgeDecoder.reset()
            bridgeReplies = replies
            try {
                withTimeout(timeoutMs) {
                    writeData(Session.ENTER_BRIDGE)
                    delay(200)
                    block(replies)
                }
            } catch (e: TimeoutCancellationException) {
                throw LinkException("The scooter did not answer.")
            } finally {
                withContext(NonCancellable) {
                    if (ready) write(DATA_SERVICE, DATA_WRITE, Session.LEAVE_BRIDGE)
                    // A keep-alive right after leaving bridge mode stops the telemetry stream for good.
                    holdKeepAliveUntil = now() + 400
                    lastFrame = now()
                    telemetry.reset()
                    bridgeReplies = null
                }
            }
        }
    }

    override suspend fun controlWord(change: ((ControlWord) -> ControlWord)?): ControlWord = bridge(12_000) { replies ->
        var word = readWord(replies)
        val target = change?.invoke(word)
        if (target != null && target != word) {
            writeData(Bridge.writeWord(target))
            delay(250)
            word = readWord(replies)
        }
        word
    }

    private suspend fun readWord(replies: Channel<BridgeReply>): ControlWord {
        repeat(3) { attempt ->
            if (attempt > 0) { writeData(Session.ENTER_BRIDGE); delay(200) }
            when (val r = ask(replies, Bridge.READ_WORD)) {
                is BridgeReply.Error -> throw LinkException("The controller refused the request (${r.code}).")
                is BridgeReply.Data -> if (r.payload.size >= 2) return ControlWord(r.payload.u16(0))
                else -> Unit
            }
        }
        throw LinkException("The scooter did not answer.")
    }

    override suspend fun read(requests: List<BridgeRead>): Map<BridgeRead, ByteArray> = bridge(15_000) { replies ->
        val out = mutableMapOf<BridgeRead, ByteArray>()
        // A function that stays silent once is skipped, so an unsupported block does not hold up the rest.
        val silent = mutableSetOf<Int>()
        for (q in requests) {
            if (q.function in silent) continue
            var r = ask(replies, q)
            if (r == null) r = ask(replies, q)
            if (r == null) silent += q.function
            if (r is BridgeReply.Data) out[q] = r.payload
        }
        out
    }

    /** The answer to [q], or null when none came in time. */
    private suspend fun ask(replies: Channel<BridgeReply>, q: BridgeRead): BridgeReply? {
        while (replies.tryReceive().isSuccess) Unit
        writeData(q.frame)
        return withTimeoutOrNull(800) {
            var found: BridgeReply? = null
            while (found == null) {
                val r = replies.receiveCatching().getOrNull() ?: throw LinkException("The connection was lost.")
                if (r is BridgeReply.Error && r.function == q.function || r is BridgeReply.Data && r.function == q.function && r.address == q.address) found = r
            }
            found
        }
    }

    override suspend fun command(cmd: ByteArray, replyKey: String): At.Reply = onLink {
        commandMutex.withLock {
            val replies = Channel<At.Reply>(Channel.UNLIMITED)
            commandReplies = replies
            try {
                if (!write(CMD_SERVICE, CMD_WRITE, cmd)) throw LinkException("The scooter did not accept the command.")
                withTimeoutOrNull(2_000) {
                    var r = replies.receive()
                    while (r.key != replyKey) r = replies.receive()
                    r
                } ?: throw LinkException("The scooter did not answer.")
            } finally { commandReplies = null }
        }
    }

    private fun now() = SystemClock.elapsedRealtime()
    private companion object { const val TAG = "ScooterBle" }
}
