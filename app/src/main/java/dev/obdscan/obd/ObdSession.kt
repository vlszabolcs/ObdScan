package dev.obdscan.obd

import dev.obdscan.elm.Elm327
import dev.obdscan.elm.ElmOptions
import dev.obdscan.elm.ElmTimeoutException
import dev.obdscan.elm.ObdTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

sealed interface ConnState {
    data object Disconnected : ConnState
    data class Connecting(val step: String) : ConnState
    data class Connected(
        val adapter: String,
        val elmVersion: String,
        val protocol: String,
        val vin: String?,
        val supportedPidCount: Int,
    ) : ConnState
    data class Failed(val message: String) : ConnState
}

data class DtcReport(
    val stored: List<String>,
    val pending: List<String>,
    val permanent: List<String>,
)

data class FreezeFrame(val dtc: String, val values: List<Pair<Pid, Double>>)

/** High-level OBD-II API on top of the ELM327. One instance per app. */
class ObdSession {

    private val _state = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private var elm: Elm327? = null
    private var timeouts = 0
    var supportedPids: Set<Int> = emptySet(); private set
    var vin: String? = null; private set
    val isCan: Boolean get() = elm?.isCan == true
    val isConnected: Boolean get() = _state.value is ConnState.Connected

    suspend fun connect(transport: ObdTransport, options: ElmOptions = ElmOptions(), readVin: Boolean = true) {
        disconnect()
        _state.value = ConnState.Connecting("Opening ${transport.name}…")
        val e = Elm327(transport, options)
        try {
            _state.value = ConnState.Connecting("Initialising adapter & searching protocol…")
            e.initialize()
            elm = e
            _state.value = ConnState.Connecting("Reading supported PIDs…")
            supportedPids = discoverSupported(0x01, 0x41)
            vin = if (readVin) runCatching { ObdParser.parseVin(send("0902", 5_000)) }.getOrNull() else null
            _state.value = ConnState.Connected(transport.name, e.version, e.protocolName, vin, supportedPids.size)
        } catch (c: CancellationException) {
            e.close(); elm = null; _state.value = ConnState.Disconnected
            throw c
        } catch (t: Throwable) {
            e.close(); elm = null
            _state.value = ConnState.Failed(t.message ?: t.javaClass.simpleName)
        }
    }

    fun disconnect() {
        elm?.close()
        elm = null
        supportedPids = emptySet()
        vin = null
        _state.value = ConnState.Disconnected
    }

    /** Every request goes through here so a dropped link is detected once, centrally. */
    private suspend fun send(cmd: String, timeoutMs: Long = 2_500): String {
        val e = elm ?: throw IOException("Not connected")
        try {
            return e.send(cmd, timeoutMs).also { timeouts = 0 }
        } catch (t: ElmTimeoutException) {
            // One slow answer is normal (e.g. a busy ECU); three in a row means the adapter is gone.
            if (++timeouts < 3) throw t
            e.close(); elm = null
            _state.value = ConnState.Failed("Adapter stopped answering")
            throw t
        } catch (io: IOException) {
            e.close(); elm = null
            _state.value = ConnState.Failed("Connection lost: ${io.message}")
            throw io
        }
    }

    private suspend fun discoverSupported(mode: Int, sid: Int): Set<Int> {
        val all = mutableSetOf<Int>()
        var base = 0x00
        while (base <= 0xE0) {
            val ids = ObdParser.supportedIds(send("%02X%02X".format(mode, base), 5_000), sid, base)
            all += ids
            if (base + 0x20 !in ids) break
            base += 0x20
        }
        return all - (0x00..0xE0 step 0x20).toSet()   // the "next range" markers aren't real PIDs
    }

    // ---------------- Live data ----------------

    /** True if this car (or the adapter itself) can deliver [pid]. Before the first connect everything counts as supported. */
    fun supports(pid: Pid): Boolean = pid.viaAdapter || supportedPids.isEmpty() || pid.id in supportedPids

    suspend fun readPid(pid: Pid): Double? {
        if (pid.viaAdapter) return batteryVoltage()
        // On CAN, the trailing "1" tells the ELM to stop after the first ECU answers -> ~2× faster.
        val cmd = "01" + pid.hex + if (isCan) "1" else ""
        val data = ObdParser.dataFor(send(cmd), 0x41, pid.id) ?: return null
        if (data.size < pid.bytes) return null
        return pid.decode(data)
    }

    suspend fun batteryVoltage(): Double? =
        Regex("""(\d+(\.\d+)?)V""").find(send("ATRV"))?.groupValues?.get(1)?.toDoubleOrNull()

    // ---------------- Diagnostics ----------------

    suspend fun readDtcs(): DtcReport = DtcReport(
        stored = ObdParser.parseDtcs(send("03", 5_000), 0x43, isCan),
        pending = ObdParser.parseDtcs(send("07", 5_000), 0x47, isCan),
        permanent = if (isCan) ObdParser.parseDtcs(send("0A", 5_000), 0x4A, true) else emptyList(),
    )

    /** Mode 04: clears stored codes, freeze frame and resets readiness monitors. */
    suspend fun clearDtcs(): Boolean = send("04", 5_000).contains("44")

    suspend fun readFreezeFrame(): FreezeFrame? {
        val d = ObdParser.dataFor(send("0202"), 0x42, 0x02) ?: return null   // [frame, A, B]
        if (d.size < 3 || (d[1] == 0 && d[2] == 0)) return null
        val dtc = ObdParser.decodeDtc(d[1], d[2])
        val values = mutableListOf<Pair<Pid, Double>>()
        for (pid in Pids.all) {
            if (pid.viaAdapter || !supports(pid)) continue                   // freeze frame = ECU data only
            val data = ObdParser.dataFor(send("02${pid.hex}00"), 0x42, pid.id) ?: continue
            val payload = data.drop(1).toIntArray()                           // skip frame number
            if (payload.size >= pid.bytes) values += pid to pid.decode(payload)
        }
        return FreezeFrame(dtc, values)
    }

    suspend fun readReadiness(): ObdParser.Readiness? {
        val d = ObdParser.dataFor(send("0101"), 0x41, 0x01) ?: return null
        return if (d.size >= 4) ObdParser.parseReadiness(d) else null
    }

    /** Mode 06 is only standardised on CAN. Older protocols use manufacturer-specific TIDs. */
    suspend fun readMode06(): List<ObdParser.TestResult>? {
        if (!isCan) return null
        val mids = discoverSupported(0x06, 0x46)
        return mids.sorted().flatMap { mid -> ObdParser.parseMode06(send("06%02X".format(mid), 4_000)) }
    }
}
