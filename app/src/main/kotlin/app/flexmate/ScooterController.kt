package app.flexmate

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.flexmate.R.string as S
import app.flexmate.ble.*
import app.flexmate.data.*
import app.flexmate.lock.AutoLockPolicy
import app.flexmate.lock.LockReason
import app.flexmate.protocol.*
import app.flexmate.ride.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlin.math.sin

enum class Pending { LOCK, GEAR, LIGHT, CRUISE, FIND, INFO, SETTING }

/** Settings of the scooter itself. Null means this model did not answer, so the app does not offer it. */
data class Extras(val pinOn: Boolean? = null, val nfc: Boolean? = null, val signalSound: Boolean? = null, val params: ControllerParams? = null)

data class ScooterUi(
    val link: LinkState = LinkState.IDLE, val live: Live? = null, val limits: Limits? = null,
    /** Lock and cruise as read from the controller; null until known. */
    val bridgeWord: ControlWord? = null,
    val pending: Set<Pending> = emptySet(), val message: String? = null, val signal: Int? = null, val ride: RideTotals? = null,
    /** Charging power, null when not on the charger. */
    val chargeW: Int? = null,
    /** Null until read. */
    val extras: Extras? = null,
    /** The connection dropped while the scooter was still unlocked. */
    val leftOpen: Boolean = false,
) {
    val connected get() = link == LinkState.CONNECTED && live != null
    val speed get() = live?.speedKmh(limits) ?: 0.0
    val still get() = speed <= ControlFrame.STANDSTILL_KMH
    val locked get() = bridgeWord?.locked
    /** Ready for a change of the scooter's own settings. */
    val free get() = connected && still && pending.isEmpty()
    /** Telemetry, with the two bits it does not follow taken from the controller. */
    val word: ControlWord? get() {
        val t = live?.word ?: return null
        val b = bridgeWord ?: return t
        return ControlWord((t.raw and ControlWord.BRIDGE_ONLY_MASK.inv()) or (b.raw and ControlWord.BRIDGE_ONLY_MASK))
    }
}

/** The one place that knows the scooter: connection, controls, automatic lock, ride recording and alerts. */
class ScooterController(private val context: Context, val settings: Settings, val pin: PinVault, private val dao: RideDao, private val notices: Notices) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(ScooterUi())
    val ui: StateFlow<ScooterUi> = _ui
    val scanner = PairingScanner(context)
    val location = LocationTracker(context)

    private var link: ScooterLink? = null
    private var linkJob: Job? = null
    private val policy = AutoLockPolicy()
    private var autoFailures = 0
    private var pinRejected = false
    private var reading = false
    private var readAttempts = 0
    private var lastLiveAt = 0L
    private var messageJob: Job? = null

    private val tracker = RideTracker()
    private val charger = ChargeTracker()
    private var chargeReported = true
    private val db = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var rideId = 0L // only touched by the db worker
    private val buffer = mutableListOf<Sample>()
    private var lastSampleAt = 0L
    private val gearTicks = IntArray(Gear.entries.size)
    private var demoAt = 0.0 to 0.0
    private val firedAlerts = mutableSetOf<String>()

    init {
        scope.launch {
            withContext(Dispatchers.IO) { dao.deleteEmptyInterrupted(); dao.closeInterrupted() }
            for (job in db) withContext(Dispatchers.IO) { runCatching { job() }.onFailure { Log.e(TAG, "storage", it) } }
        }
        scope.launch {
            while (true) {
                delay(10_000)
                // A long disconnect ends the ride, also when no further frame arrives.
                if (tracker.current != null && now() - lastLiveAt > RideTracker.MAX_GAP_MS) endRide()
            }
        }
    }

    // --- pairing ---

    fun pair(f: Found) {
        scanner.stop()
        settings.update { it.copy(address = f.address, addressType = f.addressType, name = f.name, demo = false, autoPair = true) }
        ScooterService.start(context)
    }

    /** The rider's own scooter goes on the shelf until the demo ends. */
    fun startDemo() {
        scanner.stop(); disconnect()
        settings.update { it.with(Scooter()).copy(demo = true, shelf = it.scooter.takeIf { s -> s.address != null }) }
        ScooterService.start(context)
    }

    fun endDemo() {
        disconnect()
        settings.update { it.with(it.shelf ?: Scooter()).copy(demo = false, shelf = null, autoPair = true) }
        db.trySend { dao.deleteDemo() }
        if (settings.value.paired) ScooterService.start(context) else ScooterService.stop(context)
    }

    /** Forgetting also stops automatic pairing, or the scooter next to you would be paired again at once. */
    fun forget() {
        disconnect()
        settings.update { it.with(Scooter()).copy(autoPair = false) }
        pin.set(null)
        ScooterService.stop(context)
    }

    // --- connection ---

    fun connect() {
        val p = settings.value
        if (link != null || !p.paired) return
        val l = if (p.demo) DemoScooterLink() else BleScooterLink(context, p.address!!, p.addressType)
        link = l
        linkJob = scope.launch {
            launch { l.state.collect { onState(it) } }
            launch { l.frames.collect { onFrame(it) } }
            launch { l.rssi.collect { policy.onRssi(now(), it, settings.value.autoLock); _ui.update { u -> u.copy(signal = policy.signal) } } }
            launch { l.lost.collect { onLost(it) } }
            l.start()
        }
    }

    fun disconnect() {
        endRide()
        linkJob?.cancel(); link?.stop(); link = null
        policy.onDisconnected(outOfRange = false)
        _ui.value = ScooterUi()
    }

    private fun onState(s: LinkState) {
        _ui.update { if (s == LinkState.CONNECTED) it.copy(link = s) else ScooterUi(link = s, message = it.message, ride = it.ride, leftOpen = it.leftOpen) }
        if (s == LinkState.CONNECTED) { _ui.update { it.copy(leftOpen = false) }; autoFailures = 0; readAttempts = 0 } else charger.reset()
    }

    private fun onLost(l: Lost) {
        policy.onDisconnected(l.outOfRange)
        // onState may already have cleared the lock state, so use the last one stored with the parking spot.
        val wasUnlocked = lastLocked == false
        rememberParking(lastLocked == true)
        if (l.outOfRange && wasUnlocked) _ui.update { it.copy(leftOpen = true) }
        if (l.outOfRange && wasUnlocked && settings.value.warnUnlocked) notices.unlockedWarning()
    }
    private var lastLocked: Boolean? = null

    private fun onFrame(f: Frame) {
        when (f) {
            is Frame.LimitsFrame -> _ui.update { it.copy(limits = f.limits) }
            is Frame.LiveFrame -> {
                lastLiveAt = now()
                val live = inKm(f.live)
                _ui.update { it.copy(live = live) }
                val u = _ui.value
                // The speed scale is in the limits frame; judging speed without it could be off by a factor 100.
                if (u.limits == null) return
                // Riding a scooter we believe is locked means it was unlocked some other way (NFC, display).
                if (u.speed > 5 && u.locked == true) { _ui.update { it.copy(bridgeWord = null) }; readAttempts = 0; lastLocked = null }
                record(u); alerts(live); service(live); charging(u)
                if (u.bridgeWord == null && u.speed <= AutoLockPolicy.STILL_KMH && readAttempts < 3) readLockState()
                automatic(u)
            }
        }
    }

    /** Rides, range and warnings all count in kilometres, whatever the scooter's display shows. */
    private fun inKm(l: Live): Live {
        val p = settings.value
        if (!l.word.imperial) {
            if (p.odometerKm != l.totalKm.toInt()) settings.update { it.copy(odometerKm = l.totalKm.toInt()) }
            return l
        }
        if (p.sendsMiles == null) p.odometerKm?.let { km -> Units.sendsMiles(km.toDouble(), l.totalKm) }?.let { miles -> settings.update { it.copy(sendsMiles = miles) } }
        return if (settings.value.sendsMiles == true) l.fromMiles() else l
    }

    fun readLockState() {
        if (reading || !_ui.value.connected || !_ui.value.still || _ui.value.pending.isNotEmpty()) return
        reading = true; readAttempts++
        scope.launch {
            try { gotWord(link!!.controlWord()) } catch (e: LinkException) { Log.w(TAG, "lock state: ${e.message}") } finally { reading = false }
        }
    }

    private fun gotWord(w: ControlWord) { lastLocked = w.locked; _ui.update { it.copy(bridgeWord = w) } }

    // --- controls ---

    private fun automatic(u: ScooterUi) {
        if (autoFailures >= 3 || pinRejected || Pending.LOCK in u.pending) return
        when (val a = policy.onTelemetry(now(), u.speed, u.locked, settings.value.autoLock)) {
            null -> Unit
            is AutoLockPolicy.Action.Lock -> { policy.onAttempt(now()); changeLock(true, when (a.reason) {
                LockReason.WALK_AWAY -> t(S.why_walked)
                LockReason.IDLE -> t(S.why_idle)
            }) }
            AutoLockPolicy.Action.Unlock -> { policy.onAttempt(now()); changeLock(false, t(S.why_back)) }
        }
    }

    fun setLocked(locked: Boolean) { policy.onManual(now()); changeLock(locked, null) }

    private fun changeLock(locked: Boolean, autoReason: String?) = change(Pending.LOCK, needsStandstill = true, onError = {
        if (autoReason != null && ++autoFailures == 3) notices.autoLockFailed(trMessage(it))
    }) { l ->
        val saved = if (settings.value.demo) null else pin.get()
        if (saved != null) {
            // A wrong PIN makes the scooter drop the connection, so a rejected one is never tried again by itself.
            if (l.command(At.verifyPin(saved), "PWD").value != "Y") {
                pinRejected = true
                throw LinkException("The scooter rejected the PIN. Change it in Settings.")
            }
        } else if (!settings.value.demo && runCatching { l.command(At.QUERY_PIN_ENABLED, "TYPE").value }.getOrNull() == "B") {
            throw LinkException("This scooter needs its PIN to lock. Enter it in Settings.")
        }
        checkStandstill()
        val w = l.controlWord { it.withLocked(locked) }
        gotWord(w)
        if (w.locked != locked) throw LinkException("The scooter did not ${if (locked) "lock" else "unlock"}.")
        autoFailures = 0
        if (locked) { endRide(); rememberParking(true) }
        if (autoReason != null) notices.autoLocked(locked, autoReason)
    }

    /** The demo has a PIN of its own and must not touch the one of the rider's scooter. */
    private fun savePin(code: String) { if (!settings.value.demo) { pin.set(code); pinChanged() } }

    fun pinChanged() { pinRejected = false; autoFailures = 0 }

    fun setGear(g: Gear) = control(Pending.GEAR, { it.withGear(g) }, needsStandstill = true) { it.gear == g }
    fun setLight(on: Boolean) = control(Pending.LIGHT, { it.with(ControlWord.HEADLIGHT, on) }) { it.headlight == on }

    fun setCruise(on: Boolean) = change(Pending.CRUISE, needsStandstill = true) { l ->
        sendWord(l) { it.with(ControlWord.CRUISE, on) }
        delay(400)
        val w = l.controlWord(); gotWord(w)
        if (w.cruise != on) throw LinkException("The scooter did not confirm the change.")
    }

    private fun control(kind: Pending, edit: (ControlWord) -> ControlWord, needsStandstill: Boolean = false, done: (ControlWord) -> Boolean) = change(kind, needsStandstill) { l ->
        sendWord(l, edit)
        withTimeoutOrNull(1_500) { _ui.first { it.live != null && done(it.live.word) } } ?: throw LinkException("The scooter did not confirm the change.")
    }

    /** Blinks the headlight so you can spot the scooter, and leaves it as it was. */
    fun findScooter() = change(Pending.FIND, needsStandstill = true) { l ->
        val before = _ui.value.word?.headlight ?: notReady()
        try {
            repeat(8) { i -> sendWord(l) { it.with(ControlWord.HEADLIGHT, if (i % 2 == 0) !before else before) }; delay(450) }
        } finally {
            withContext(NonCancellable) { runCatching { sendWord(l) { it.with(ControlWord.HEADLIGHT, before) } } }
        }
    }

    // --- the scooter's own settings ---

    fun setImperial(on: Boolean) = control(Pending.SETTING, { it.with(ControlWord.IMPERIAL, on) }) { it.imperial == on }
    fun setAmbient(on: Boolean) = control(Pending.SETTING, { it.with(ControlWord.AMBIENT, on) }) { it.ambient == on }

    /** Reads everything the scooter tells about itself. Live data pauses for a few seconds. */
    fun readInfo() {
        if (!_ui.value.free) return
        change(Pending.INFO, needsStandstill = true) { l ->
            val blocks = l.read(InfoReader.all)
            suspend fun value(cmd: ByteArray, key: String) = try { l.command(cmd, key).takeIf { it.ok }?.value } catch (e: LinkException) { null }
            val type = value(At.QUERY_DEVICE, "DEVICE").orEmpty().replace("\n", " ")
            val params = InfoReader.params(blocks)
            val extras = Extras(
                value(At.QUERY_PIN_ENABLED, "TYPE")?.let { when (it) { "A" -> false; "B" -> true; else -> null } },
                value(At.QUERY_NFC, "NFC")?.let(::flag), value(At.QUERY_SIGNAL_MUTED, "TLVOICEOFF")?.let(::flag)?.not(), params,
            )
            if (!_ui.value.connected) throw LinkException("The connection was lost.")
            val id = InfoReader.identity(blocks).copy(type = type, display = _ui.value.limits?.display.orEmpty())
            settings.update { it.copy(identity = if (id.empty) it.identity else id, serviceInterval = params?.serviceIntervalKm ?: it.serviceInterval, serviceLast = params?.lastServiceKm ?: it.serviceLast) }
            _ui.update { it.copy(extras = extras) }
            Log.i(TAG, "info: ${blocks.size}/${InfoReader.all.size} blocks, params=${params != null}, pin=${extras.pinOn}, nfc=${extras.nfc}, sound=${extras.signalSound}")
        }
    }

    private fun flag(v: String) = when (v) { "0" -> false; "1" -> true; else -> null }

    fun setNfc(on: Boolean) = setting(At.setNfc(on), At.QUERY_NFC, "NFC", if (on) "1" else "0") { it.copy(nfc = on) }
    fun setSignalSound(on: Boolean) = setting(At.setSignalMuted(!on), At.QUERY_SIGNAL_MUTED, "TLVOICEOFF", if (on) "0" else "1") { it.copy(signalSound = on) }

    /** Sends a setting and only believes it once the scooter reports the new value itself. */
    private fun setting(set: ByteArray, query: ByteArray, key: String, expected: String, done: (Extras) -> Extras) = change(Pending.SETTING, true) { l ->
        l.command(set, key)
        confirm(l, query, key, expected)
        _ui.update { it.copy(extras = it.extras?.let(done)) }
    }

    private suspend fun confirm(l: ScooterLink, query: ByteArray, key: String, expected: String) {
        if (l.command(query, key).value != expected) throw LinkException("The scooter did not confirm the change.")
    }

    fun clearNfc() = change(Pending.SETTING, true) { l ->
        val r = l.command(At.CLEAR_NFC, "DEL")
        if (!r.ok || r.value != "1") throw LinkException("The scooter did not confirm the change.")
        show("All NFC tags have been removed.")
    }

    /** Asking for the PIN first makes sure nobody locks themselves out with a PIN they do not know. */
    fun setPinRequired(on: Boolean, code: String) = change(Pending.SETTING, true) { l ->
        checkPin(l, code)
        savePin(code)
        l.command(At.setPinEnabled(on), "TYPE")
        confirm(l, At.QUERY_PIN_ENABLED, "TYPE", if (on) "B" else "A")
        _ui.update { it.copy(extras = it.extras?.copy(pinOn = on)) }
    }

    fun changePin(old: String, new: String) = change(Pending.SETTING, true) { l ->
        checkPin(l, old)
        if (!l.command(At.changePin(new), "PWDM").ok) throw LinkException("The scooter did not accept the command.")
        if (l.command(At.verifyPin(new), "PWD").value != "Y") throw LinkException("The scooter did not confirm the new PIN. Try the old one if locking fails.")
        savePin(new)
        show("The PIN has been changed.")
    }

    private suspend fun checkPin(l: ScooterLink, code: String) {
        if (l.command(At.verifyPin(code), "PWD").value != "Y") throw LinkException("That is not the scooter's PIN.")
    }

    fun rename(suffix: String) = change(Pending.SETTING, true) { l ->
        if (!l.command(At.rename(suffix), "NAME").ok) throw LinkException("The scooter did not accept the command.")
        settings.update { it.copy(name = Session.NAME_PREFIX + suffix) }
        show("The scooter has a new name.")
    }

    /** Only noted on this phone; the scooter's own counter is left alone. */
    fun serviceDone() { settings.value.odometerKm?.let { km -> settings.update { it.copy(serviceDone = km) }; firedAlerts -= "service" } }

    private suspend fun sendWord(l: ScooterLink, edit: (ControlWord) -> ControlWord) {
        val u = _ui.value
        l.sendControl(ControlFrame.make(edit(u.word ?: notReady()), u.limits ?: notReady()))
    }

    private fun notReady(): Nothing = throw LinkException("Waiting for the scooter's first data.")

    private fun checkStandstill() {
        if (now() - lastLiveAt > 2_000) throw LinkException("No live data from the scooter.")
        if (!_ui.value.still) throw LinkException("Stop the scooter first.")
    }

    private fun change(kind: Pending, needsStandstill: Boolean, onError: (String) -> Unit = {}, block: suspend (ScooterLink) -> Unit) {
        if (kind in _ui.value.pending) return
        scope.launch {
            _ui.update { it.copy(pending = it.pending + kind) }
            try {
                // Reading the scooter's information pauses live data; wait for that instead of failing.
                if (kind != Pending.INFO && Pending.INFO in _ui.value.pending) { _ui.first { Pending.INFO !in it.pending }; awaitLive() }
                val l = link?.takeIf { _ui.value.connected && _ui.value.limits != null } ?: throw LinkException("The scooter is not connected.")
                if (needsStandstill) checkStandstill()
                block(l)
            } catch (e: LinkException) {
                show(e.message!!); onError(e.message!!)
            } finally { _ui.update { it.copy(pending = it.pending - kind) } }
        }
    }

    private suspend fun awaitLive() { val from = now(); withTimeoutOrNull(3_000) { while (lastLiveAt < from) delay(100) } }

    fun show(text: String) {
        messageJob?.cancel()
        messageJob = scope.launch { _ui.update { it.copy(message = trMessage(text)) }; delay(5_000); _ui.update { it.copy(message = null) } }
    }

    // --- rides ---

    private fun record(u: ScooterUi) {
        val live = u.live ?: return
        val time = System.currentTimeMillis()
        val event = tracker.add(Reading(time, u.speed, live.powerW, live.battery, live.controllerTemp, live.motorTemp))
        val demo = settings.value.demo
        if (event is RideTracker.Event.Started) {
            gearTicks.fill(0)
            if (settings.value.trackRoute && !demo) location.start()
            db.trySend { rideId = dao.insert(event.totals.toRide(0, ongoing = true, demo, null)) }
        }
        if (event is RideTracker.Event.Ended) store(event)
        val ride = tracker.current
        if (ride != null && time - lastSampleAt >= 1_000) {
            lastSampleAt = time
            val at = location.fresh()
            val s = (time - ride.start) / 1000.0
            // The demo draws a loop around the Vondelpark.
            if (demo) demoAt = 52.3580 + 0.0022 * sin(s / 14) to 4.8686 + 0.0075 * sin(s / 28 + 1)
            if (u.speed > RideTracker.STOP_KMH) u.word?.gear?.let { gearTicks[it.ordinal]++ }
            buffer += Sample(0, time, u.speed, live.powerW, live.battery, live.voltage, live.controllerTemp, live.motorTemp,
                if (demo) demoAt.first else at?.latitude, if (demo) demoAt.second else at?.longitude,
                at?.takeIf { it.hasAltitude() }?.altitude)
            // Stored every ten seconds, so a ride survives the app being killed.
            if (buffer.size >= 10) flush(ride)
        }
        if (_ui.value.ride != ride) _ui.update { it.copy(ride = ride) }
        if (settings.value.lastBattery != live.battery) settings.update { it.copy(lastBattery = live.battery) }
    }

    private fun flush(t: RideTotals) {
        val batch = buffer.toList(); buffer.clear()
        val demo = settings.value.demo; val gear = mainGear()
        db.trySend { dao.insertSamples(batch.map { it.copy(rideId = rideId) }); dao.update(t.toRide(rideId, ongoing = true, demo, gear)) }
    }

    private fun mainGear() = gearTicks.indices.maxBy { gearTicks[it] }.takeIf { gearTicks[it] > 0 }

    fun endRide() { tracker.finish()?.let(::store); _ui.update { it.copy(ride = null) } }

    private fun store(e: RideTracker.Event.Ended) {
        flush(e.totals)
        location.stop()
        val demo = settings.value.demo; val gear = mainGear()
        db.trySend {
            if (e.totals.worthKeeping) { dao.trimSamples(rideId, e.totals.end); dao.update(e.totals.toRide(rideId, ongoing = false, demo, gear)); if (settings.value.rideSummary) notices.rideSaved(rideId, e.totals) }
            else dao.delete(rideId)
        }
    }

    private fun rememberParking(locked: Boolean) {
        if (settings.value.demo) {
            if (demoAt.first != 0.0) settings.update { it.copy(parked = Parked(demoAt.first, demoAt.second, System.currentTimeMillis(), locked)) }
            return
        }
        scope.launch {
            val l = location.once() ?: return@launch
            settings.update { it.copy(parked = Parked(l.latitude, l.longitude, System.currentTimeMillis(), locked)) }
        }
    }

    private fun charging(u: ScooterUi) {
        val battery = u.live!!.battery
        val target = settings.value.chargeTarget
        val before = u.chargeW
        val w = charger.add(now(), u.still, u.live.powerW)
        if (w != before) _ui.update { it.copy(chargeW = w) }
        // Only when the target is reached while charging, not when plugging in a battery that is already there.
        if (before == null) chargeReported = battery >= target
        if (w != null && target > 0 && battery >= target && !chargeReported) { chargeReported = true; notices.charged(battery) }
        if (battery < target) chargeReported = false
    }

    private fun alerts(l: Live) {
        if (!settings.value.alerts) return
        fun check(key: String, hit: Boolean, reset: Boolean, text: () -> String) {
            if (hit && firedAlerts.add(key)) notices.alert(key, text()) else if (reset) firedAlerts -= key
        }
        check("battery10", l.battery <= 10, l.battery >= 15) { t(S.notice_battery_critical, l.battery) }
        check("battery20", l.battery in 11..20, l.battery >= 25) { t(S.notice_battery_low, l.battery) }
        check("controller", l.controllerTemp >= 85, l.controllerTemp <= 75) { t(S.notice_controller_hot, l.controllerTemp) }
        check("motor", l.motorTemp >= 100, l.motorTemp <= 90) { t(S.notice_motor_hot, l.motorTemp) }
    }

    private fun service(l: Live) {
        val left = settings.value.service?.kmLeft(l.totalKm) ?: return
        if (left <= 0 && settings.value.alerts && !settings.value.demo && firedAlerts.add("service")) notices.serviceDue()
    }

    private fun now() = SystemClock.elapsedRealtime()
    private companion object { const val TAG = "Scooter" }
}
