package dev.obdscan.ui

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import dev.obdscan.elm.RawLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.obdscan.DiagState
import dev.obdscan.ObdApp
import dev.obdscan.data.Trip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PairedDevice(val name: String, val address: String)

/** Thin UI layer over [dev.obdscan.AppController] (which the MCP server uses too). */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val obd = app as ObdApp
    val controller = obd.controller
    val session = controller.session
    val poller = controller.poller
    val trips = controller.trips
    val dictionary = controller.dictionary
    private val prefs = controller.prefs

    val conn = session.state
    val message = controller.messages
    val tab = controller.tab
    val diag: StateFlow<DiagState> = controller.diag
    val confirm = controller.confirm

    val demoMode = MutableStateFlow(prefs.demoMode)
    val adapterName = MutableStateFlow(prefs.adapterName)
    val adapterAddress = MutableStateFlow(prefs.adapterAddress)
    val battery = MutableStateFlow<Double?>(null)
    val gpsInTrips = MutableStateFlow(prefs.gpsInTrips)

    // ---------------- Car profile ----------------
    val car = controller.car
    val carList = controller.carList
    val carLookupBusy = MutableStateFlow(false)
    fun saveCar(p: dev.obdscan.data.CarProfile) = controller.saveCar(p)
    val newCar = controller.newCar
    fun addNewCar(p: dev.obdscan.data.CarProfile) { controller.newCar.value = null; controller.saveCar(p) }
    fun dismissNewCar() = controller.dismissNewCar()
    fun selectCar(vin: String) = controller.selectCar(vin)
    fun deleteCar(vin: String) = controller.deleteCar(vin)

    /** Fills empty fields from the free NHTSA database (sends the VIN to vpic.nhtsa.dot.gov). */
    fun lookupCar(p: dev.obdscan.data.CarProfile) {
        if (carLookupBusy.value) return
        viewModelScope.launch {
            carLookupBusy.value = true
            try {
                val merged = dev.obdscan.data.VinLookup.merge(p, dev.obdscan.data.VinLookup.lookup(p.vin))
                controller.saveCar(merged, makeActive = false)
                message.value = if (merged == p.copy(onlineLookupAt = merged.onlineLookupAt)) "Nothing new found online for this VIN"
                    else "Car details updated from the online VIN database"
            } catch (e: Exception) {
                message.value = "VIN lookup failed: ${e.message}"
            } finally { carLookupBusy.value = false }
        }
    }

    val compactGauges = MutableStateFlow(prefs.compactGauges)
    val gaugeOrder = MutableStateFlow(prefs.gaugeOrder)
    /** Keeps the position of gauges that are currently hidden, so they come back where they were. */
    fun setGaugeOrder(shown: List<Int>) {
        val rest = gaugeOrder.value.filterNot { it in shown }
        val now = shown + rest
        gaugeOrder.value = now; prefs.gaugeOrder = now
    }
    fun toggleGaugeSize(id: Int) {
        val now = compactGauges.value.let { if (id in it) it - id else it + id }
        compactGauges.value = now; prefs.compactGauges = now
    }

    /** A screen (the trip player) asked to hide the app bars. */
    val fullscreen = MutableStateFlow(false)

    /** Fields shown in the trip player's data box; null = all. */
    val playerFields = MutableStateFlow(prefs.playerFields)
    fun setPlayerFields(ids: Set<Int>?) { prefs.playerFields = ids; playerFields.value = ids }

    fun setGpsInTrips(on: Boolean) { prefs.gpsInTrips = on; gpsInTrips.value = on }
    val paired = MutableStateFlow<List<PairedDevice>>(emptyList())

    // Debug: raw adapter traffic recording / replay
    val recordRaw = MutableStateFlow(prefs.recordRaw)
    val replayFile = MutableStateFlow(prefs.replayFile)
    val recording = controller.recording
    val recordings = MutableStateFlow<List<File>>(emptyList())

    init {
        // Refresh the list whenever a recording starts or finishes.
        viewModelScope.launch { recording.collect { refreshRecordings() } }
    }

    val dtcHistory = controller.db.dtcLogs().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tripList = controller.db.trips().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---------------- Connection ----------------

    fun connect() {
        // App scope: the connection must survive configuration changes.
        controller.scope.launch {
            val error = controller.connect()
            // Connection failures show on the Home card; setup problems (no adapter, BT off) need a snackbar.
            if (error != null && session.state.value !is dev.obdscan.obd.ConnState.Failed) message.value = error
            if (session.isConnected) refreshBattery()
        }
    }

    fun disconnect() {
        controller.disconnect()
        battery.value = null
    }

    fun refreshBattery() {
        controller.scope.launch { battery.value = runCatching { session.batteryVoltage() }.getOrNull() }
    }

    // ---------------- Settings ----------------

    fun setDemoMode(on: Boolean) {
        prefs.demoMode = on
        demoMode.value = on
        if (session.isConnected) disconnect()
    }

    // Connection
    val connectionType = MutableStateFlow(prefs.connectionType)
    val wifiHost = MutableStateFlow(prefs.wifiHost)
    val wifiPort = MutableStateFlow(prefs.wifiPort)
    val secureBluetooth = MutableStateFlow(prefs.secureBluetooth)
    // General
    val imperialUnits = MutableStateFlow(prefs.imperialUnits)
    val keepScreenOn = MutableStateFlow(prefs.keepScreenOn)
    // Advanced
    val obdProtocol = MutableStateFlow(prefs.obdProtocol)
    val slowEcu = MutableStateFlow(prefs.slowEcu)
    val readVin = MutableStateFlow(prefs.readVin)

    /** Connection settings only take effect on the next connect. */
    private fun connectionChanged() {
        if (session.isConnected) message.value = "Reconnect to apply the new connection settings"
    }

    fun setConnectionType(type: String) {
        if (type == connectionType.value) return
        prefs.connectionType = type; connectionType.value = type
        if (session.isConnected) disconnect()
    }
    fun setWifiAddress(host: String, port: Int) {
        prefs.wifiHost = host.trim(); prefs.wifiPort = port
        wifiHost.value = host.trim(); wifiPort.value = port
    }
    fun setSecureBluetooth(on: Boolean) { prefs.secureBluetooth = on; secureBluetooth.value = on; connectionChanged() }
    fun setImperialUnits(on: Boolean) { prefs.imperialUnits = on; imperialUnits.value = on; dev.obdscan.data.Units.imperial = on }
    val theme = MutableStateFlow(prefs.theme)
    fun setTheme(t: String) { prefs.theme = t; theme.value = t }
    fun setKeepScreenOn(on: Boolean) { prefs.keepScreenOn = on; keepScreenOn.value = on }
    fun setObdProtocol(n: Int) { prefs.obdProtocol = n; obdProtocol.value = n; connectionChanged() }
    fun setSlowEcu(on: Boolean) { prefs.slowEcu = on; slowEcu.value = on; connectionChanged() }
    fun setReadVin(on: Boolean) { prefs.readVin = on; readVin.value = on; connectionChanged() }

    fun chooseAdapter(d: PairedDevice) {
        prefs.adapterAddress = d.address; prefs.adapterName = d.name
        adapterAddress.value = d.address; adapterName.value = d.name
    }

    @SuppressLint("MissingPermission")
    fun loadPairedDevices() {
        val adapter = getApplication<Application>().getSystemService(BluetoothManager::class.java)?.adapter
        paired.value = try {
            adapter?.bondedDevices.orEmpty()
                .map { PairedDevice(it.name ?: it.address, it.address) }
                // OBD dongles first – they usually advertise as OBDII / OBD2 / V-LINK / ELM
                .sortedByDescending { d -> listOf("OBD", "ELM", "LINK", "VGATE").any { d.name.contains(it, true) } }
        } catch (e: SecurityException) {
            message.value = "Bluetooth permission needed to list paired devices"
            emptyList()
        }
    }

    // ---------------- Debug: raw recording / replay ----------------

    fun refreshRecordings() {
        recordings.value = controller.recordingsDir.listFiles { f -> f.isFile }
            .orEmpty().sortedByDescending { it.lastModified() }
    }

    fun setRecordRaw(on: Boolean) {
        prefs.recordRaw = on
        recordRaw.value = on
        if (session.isConnected) message.value = if (on) "Recording starts on the next connect" else "Recording stops when you disconnect"
    }

    fun startReplay(f: File) {
        prefs.replayFile = f.name
        replayFile.value = f.name
        if (session.isConnected) disconnect()
        message.value = "Connect will now replay ${f.name}"
    }

    fun stopReplay() {
        prefs.replayFile = null
        replayFile.value = null
        if (session.isConnected) disconnect()
    }

    fun deleteRecording(f: File) {
        if (f == recording.value) { message.value = "Disconnect first – this recording is still being written"; return }
        if (f.name == replayFile.value) stopReplay()
        f.delete()
        refreshRecordings()
    }

    fun shareRecording(context: Context, f: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, f.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share recording"))
    }

    /** Copies a log picked with the file picker into the recordings folder (e.g. one a friend recorded). */
    fun importRecording(uri: Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: "imported.${RawLog.EXTENSION}"
                var target = File(controller.recordingsDir, name)
                if (target.exists()) target = File(controller.recordingsDir, "${System.currentTimeMillis()}_$name")
                app.contentResolver.openInputStream(uri)!!.use { i -> target.outputStream().use { o -> i.copyTo(o) } }
                if (RawLog.parse(target).isEmpty()) { target.delete(); error("$name is not an OBD Scan raw log") }
                target
            }
        }
        message.value = result.fold({ "Imported ${it.name}" }, { it.message ?: "Import failed" })
        refreshRecordings()
    }

    // ---------------- Diagnostics ----------------

    fun readDiagnostics() {
        if (!session.isConnected) { message.value = "Connect to the car first"; return }
        viewModelScope.launch { runCatching { controller.runDiagnostics() } }
    }

    fun clearDtcs() {
        if (!session.isConnected) { message.value = "Connect to the car first"; return }
        viewModelScope.launch {
            val ok = runCatching { controller.clearDtcs() }.getOrDefault(false)
            message.value = if (ok) "Codes cleared. Readiness monitors are reset too."
                            else "The ECU refused to clear codes (engine running?)"
        }
    }

    fun clearHistory() = viewModelScope.launch { controller.db.dtcLogs().clear(); message.value = "Fault history deleted" }

    fun answerConfirm(yes: Boolean) = controller.answerConfirm(yes)

    // ---------------- Trips ----------------

    val showOnboarding = MutableStateFlow(!prefs.onboardingDone)
    fun finishOnboarding() { prefs.onboardingDone = true; showOnboarding.value = false }
    fun replayOnboarding() { showOnboarding.value = true }

    /** The background-use question is asked at most once per app run. */
    var batteryAsked = false

    fun startTrip() {
        if (!session.isConnected) { message.value = "Connect to the car first"; return }
        trips.start(controller.tripVin())?.let { message.value = it }
    }

    fun stopTrip() = trips.stop()

    suspend fun loadPlayback(id: Long): dev.obdscan.data.TripPlayback? = withContext(Dispatchers.IO) {
        val dao = controller.db.trips()
        dao.trip(id)?.let { dev.obdscan.data.TripPlayback(it, dao.samples(id), dao.locations(id)) }
    }

    fun deleteTrip(t: Trip) = viewModelScope.launch { trips.delete(t.id) }

    /** Move a saved trip to another car (null = no car). */
    fun setTripCar(t: Trip, vin: String?) = viewModelScope.launch { controller.db.trips().setVin(t.id, vin) }
    fun claimUnassignedTrips(vin: String) = viewModelScope.launch {
        val n = controller.db.trips().claimUnassigned(vin)
        message.value = if (n == 1) "1 trip added to this car" else "$n trips added to this car"
    }
    /** Ask the Gauges tab to open a trip in the map player. */
    val openTrip = MutableStateFlow<Long?>(null)

    fun exportTrip(context: Context, t: Trip) = viewModelScope.launch {
        val intent = trips.export(context, t)
        context.startActivity(Intent.createChooser(intent, "Export trip"))
    }
}
