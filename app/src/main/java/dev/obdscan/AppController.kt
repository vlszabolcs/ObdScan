package dev.obdscan

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import dev.obdscan.data.AppDb
import dev.obdscan.data.CarProfile
import dev.obdscan.data.CarStore
import dev.obdscan.data.VinDecoder
import dev.obdscan.data.DtcLog
import dev.obdscan.data.Prefs
import dev.obdscan.data.TripRecorder
import dev.obdscan.elm.BluetoothSppTransport
import dev.obdscan.elm.DemoTransport
import dev.obdscan.elm.ElmOptions
import dev.obdscan.elm.ObdTransport
import dev.obdscan.elm.WifiTransport
import dev.obdscan.elm.RawLog
import dev.obdscan.elm.RecordingTransport
import dev.obdscan.elm.ReplayTransport
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.obdscan.obd.DtcDictionary
import dev.obdscan.obd.DtcReport
import dev.obdscan.obd.FreezeFrame
import dev.obdscan.obd.LivePoller
import dev.obdscan.obd.ObdParser
import dev.obdscan.obd.ObdSession
import dev.obdscan.ui.Tab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class DiagState(
    val loading: Boolean = false,
    val error: String? = null,
    val dtcs: DtcReport? = null,
    val readiness: ObdParser.Readiness? = null,
    val freezeFrame: FreezeFrame? = null,
    val mode06: List<ObdParser.TestResult>? = null,
    val lastRead: Long? = null,
)

/** A question that must be answered by the person holding the phone (e.g. before an AI clears codes). */
class ConfirmRequest(val title: String, val text: String) {
    val answer = CompletableDeferred<Boolean>()
}

/**
 * App-wide logic shared by the UI and the MCP server, so an AI client and a finger on the screen
 * do exactly the same thing.
 */
private val RECONNECT_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 15_000)

/**
 * While [active] is true, waits for the link to fail and calls [connect] with back-off until it is
 * up again. Only reacts to Failed (a drop), never to Disconnected (the user's choice).
 */
internal suspend fun autoReconnect(
    active: kotlinx.coroutines.flow.Flow<Boolean>,
    state: StateFlow<dev.obdscan.obd.ConnState>,
    status: (String?) -> Unit,
    delays: LongArray = RECONNECT_DELAYS_MS,
    connect: suspend () -> Unit,
) {
    active.distinctUntilChanged().collectLatest { on ->
        status(null)
        if (!on) return@collectLatest
        while (true) {
            state.first { it is dev.obdscan.obd.ConnState.Failed }
            var attempt = 0
            while (state.value is dev.obdscan.obd.ConnState.Failed) {
                attempt++
                status("Adapter lost – reconnecting (attempt $attempt)")
                delay(delays[minOf(attempt - 1, delays.lastIndex)])
                if (state.value !is dev.obdscan.obd.ConnState.Failed) break
                connect()
            }
            status(null)
        }
    }
}

class AppController(
    private val context: Context,
    val prefs: Prefs,
    val db: AppDb,
    val session: ObdSession,
    val poller: LivePoller,
    val trips: TripRecorder,
    val dictionary: DtcDictionary,
    val scope: CoroutineScope,
) {
    val tab = MutableStateFlow(Tab.Ai)
    val messages = MutableStateFlow<String?>(null)

    private val _diag = MutableStateFlow(DiagState())
    val diag: StateFlow<DiagState> = _diag.asStateFlow()

    private val _confirm = MutableStateFlow<ConfirmRequest?>(null)
    val confirm: StateFlow<ConfirmRequest?> = _confirm.asStateFlow()

    private val diagMutex = Mutex()

    private val _reconnecting = MutableStateFlow<String?>(null)
    /** Non-null while a trip is running and the adapter link is being re-established. */
    val reconnecting: StateFlow<String?> = _reconnecting.asStateFlow()

    /**
     * While a trip records, a dropped adapter (Bluetooth glitch, engine restart, ignition cycle)
     * must not end the recording: keep reconnecting in the background with back-off. GPS keeps
     * logging meanwhile. A deliberate Disconnect stops the trip first, which ends this loop.
     */
    // ---------------- Car profiles ----------------

    val cars = CarStore(File(context.filesDir, "cars"))
    val carList = MutableStateFlow(cars.list())
    /** The car in use: the connected car's profile, else the last one used / picked. */
    val car = MutableStateFlow(prefs.activeCarVin?.let(cars::get))

    fun saveCar(p: CarProfile, makeActive: Boolean = true) {
        cars.save(p)
        carList.value = cars.list()
        if (makeActive || car.value?.vin == p.vin) { car.value = p; prefs.activeCarVin = p.vin }
    }

    fun selectCar(vin: String) { cars.get(vin)?.let { car.value = it; prefs.activeCarVin = vin } }

    fun deleteCar(vin: String) {
        cars.delete(vin)
        carList.value = cars.list()
        if (car.value?.vin == vin) { car.value = carList.value.firstOrNull(); prefs.activeCarVin = car.value?.vin }
    }

    /** The car the live data comes from: the connected car's profile, else the active one (never for the demo car). */
    fun currentCar(): CarProfile? =
        if (prefs.demoMode && session.isConnected) null else profileFor(session.vin) ?: car.value

    /**
     * VIN a new trip is saved under: what the car reported, else the car profile in use
     * (some cars don't report a VIN). Never a profile for the demo car.
     */
    fun tripVin(): String? =
        if (prefs.demoMode && session.isConnected) null else session.vin?.takeIf { it.isNotBlank() } ?: car.value?.vin

    /** Profile for this VIN – created from the VIN itself the first time the car is seen. */
    fun profileFor(vin: String?): CarProfile? = vin?.let { cars.get(it) }

    /** On every connection that reports a VIN, switch to (or create) that car's profile. */
    /** A car seen for the first time, waiting for the user to add it (the app asks with a dialog). */
    val newCar = MutableStateFlow<CarProfile?>(null)
    /** VINs the user said "Not now" to in this app run – not asked again until restart. */
    private val notNow = mutableSetOf<String>()

    fun dismissNewCar() { newCar.value?.let { notNow += it.vin }; newCar.value = null }

    /**
     * On every connection that reports a VIN: a known car is selected and its odometer updated
     * (when the car reports one); an unknown car is offered to the user to add.
     */
    fun startCarProfiles() {
        scope.launch {
            session.state.collect { st ->
                val vin = (st as? dev.obdscan.obd.ConnState.Connected)?.vin ?: return@collect
                if (prefs.demoMode) return@collect
                val info = VinDecoder.decode(vin)
                if (!info.valid) return@collect
                val odo = readOdometer()
                val now = System.currentTimeMillis()
                val existing = cars.get(info.vin)
                if (existing == null) {
                    if (info.vin in notNow || newCar.value?.vin == info.vin) return@collect
                    newCar.value = CarProfile.fromVin(info).copy(odometerKm = odo, odometerAt = odo?.let { now })
                } else {
                    if (odo != null && odo != existing.odometerKm) {
                        saveCar(existing.copy(odometerKm = odo, odometerAt = now))
                        messages.value = "${existing.title()}: odometer updated to ${dev.obdscan.data.Units.distance(odo * 1000.0, 0)}"
                    } else if (car.value?.vin != existing.vin) selectCar(existing.vin)
                }
            }
        }
    }

    /** Odometer from the car (PID A6, mostly 2019+ cars), whole km; null if the car doesn't report it. */
    private suspend fun readOdometer(): Int? {
        val pid = dev.obdscan.obd.Pids.byId[0xA6] ?: return null
        if (session.supportedPids.isNotEmpty() && 0xA6 !in session.supportedPids) return null
        return runCatching { session.readPid(pid) }.getOrNull()?.takeIf { it > 0 }?.toInt()
    }

    fun startAutoReconnect() {
        scope.launch {
            autoReconnect(trips.activeTripId.map { it != null }, session.state, { _reconnecting.value = it }) { connect() }
        }
    }


    /** Debug recordings of raw adapter traffic (see [RawLog]). */
    val recordingsDir: File get() = File(context.filesDir, "recordings").apply { mkdirs() }

    private val _recording = MutableStateFlow<File?>(null)
    /** The file being written right now, or null. */
    val recording: StateFlow<File?> = _recording.asStateFlow()

    // ---------------- Connection ----------------

    /** Returns null on success, or the reason it couldn't start. */
    suspend fun connect(): String? {
        val transport = buildTransport()
        if (transport is String) return transport
        session.connect(transport as ObdTransport,
            ElmOptions(protocol = prefs.obdProtocol, slowEcu = prefs.slowEcu), readVin = prefs.readVin)
        if (session.isConnected) _diag.value = DiagState()
        return (session.state.value as? dev.obdscan.obd.ConnState.Failed)?.message
    }

    fun disconnect() {
        if (trips.activeTripId.value != null) trips.stop()
        session.disconnect()
    }

    @SuppressLint("MissingPermission")
    private fun buildTransport(): Any {
        prefs.replayFile?.let { name ->
            val f = File(recordingsDir, name)
            if (!f.exists()) return "Replay recording '$name' no longer exists – pick another in Settings"
            return ReplayTransport(f)          // never re-recorded: it would only copy the file
        }
        val base: ObdTransport = if (prefs.demoMode) DemoTransport()
        else if (prefs.connectionType == "wifi") WifiTransport(context, prefs.wifiHost, prefs.wifiPort)
        else {
            val address = prefs.adapterAddress ?: return "Choose your OBD adapter in Settings first"
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return "This phone has no Bluetooth"
            if (!adapter.isEnabled) return "Turn Bluetooth on first"
            BluetoothSppTransport(adapter.getRemoteDevice(address), secure = prefs.secureBluetooth)
        }
        if (!prefs.recordRaw) return base
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(recordingsDir, "obd_$stamp.${RawLog.EXTENSION}")
        _recording.value = file
        return RecordingTransport(base, file) { closed -> if (_recording.value == closed) _recording.value = null }
    }

    // ---------------- Diagnostics ----------------

    suspend fun runDiagnostics(): DiagState = diagMutex.withLock {
        if (!session.isConnected) throw IllegalStateException("Not connected to the car")
        _diag.update { it.copy(loading = true, error = null) }
        try {
            val dtcs = session.readDtcs()
            val readiness = session.readReadiness()
            val freeze = session.readFreezeFrame()
            val mode06 = runCatching { session.readMode06() }.getOrNull()
            val result = DiagState(false, null, dtcs, readiness, freeze, mode06, System.currentTimeMillis())
            _diag.value = result
            db.dtcLogs().insert(
                DtcLog(
                    timestamp = System.currentTimeMillis(), vin = session.vin,
                    stored = dtcs.stored.joinToString(","), pending = dtcs.pending.joinToString(","),
                    permanent = dtcs.permanent.joinToString(","), milOn = readiness?.milOn == true,
                    freezeFrameDtc = freeze?.dtc,
                )
            )
            result
        } catch (e: Exception) {
            _diag.update { it.copy(loading = false, error = e.message ?: "Read failed") }
            throw e
        }
    }

    suspend fun clearDtcs(): Boolean {
        if (!session.isConnected) throw IllegalStateException("Not connected to the car")
        val ok = session.clearDtcs()
        if (ok) {
            db.dtcLogs().insert(DtcLog(timestamp = System.currentTimeMillis(), vin = session.vin, stored = "",
                pending = "", permanent = "", milOn = false, freezeFrameDtc = null, cleared = true))
            runCatching { runDiagnostics() }
        }
        return ok
    }

    /**
     * Shows a dialog on the phone and waits for the person to answer.
     * Used for anything destructive that an AI client asks for. Times out as "no".
     */
    suspend fun askUser(title: String, text: String, timeoutMs: Long = 60_000): Boolean {
        val req = ConfirmRequest(title, text)
        _confirm.value = req
        val answer = withTimeoutOrNull(timeoutMs) { req.answer.await() } ?: false
        if (_confirm.value === req) _confirm.value = null
        return answer
    }

    fun answerConfirm(yes: Boolean) {
        _confirm.value?.answer?.complete(yes)
        _confirm.value = null
    }
}
