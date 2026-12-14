package dev.obdscan.ui.screens

import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.GlassCard
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.obdscan.ui.theme.Orange
import dev.obdscan.data.Background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.ui.MainViewModel

@Composable
fun SettingsScreen(vm: MainViewModel, ensureBtPermission: (onGranted: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val paired by vm.paired.collectAsStateWithLifecycle()
    val chosen by vm.adapterAddress.collectAsStateWithLifecycle()
    val replay by vm.replayFile.collectAsStateWithLifecycle()
    val connectionType by vm.connectionType.collectAsStateWithLifecycle()
    val imperial by vm.imperialUnits.collectAsStateWithLifecycle()
    val keepOn by vm.keepScreenOn.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val gpsTrips by vm.gpsInTrips.collectAsStateWithLifecycle()
    val protocol by vm.obdProtocol.collectAsStateWithLifecycle()
    val slow by vm.slowEcu.collectAsStateWithLifecycle()
    val secure by vm.secureBluetooth.collectAsStateWithLifecycle()
    val readVin by vm.readVin.collectAsStateWithLifecycle()
    var showProtocols by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    // VIN of the car whose details page is open.
    var carPage by rememberSaveable { mutableStateOf<String?>(null) }
    var showDevices by rememberSaveable { mutableStateOf(false) }

    // My car is its own page; the back gesture returns to Settings.
    carPage?.let { vin ->
        BackHandler { carPage = null }
        val cars by vm.carList.collectAsStateWithLifecycle()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = BottomBarSpace)) {
            Row(Modifier.clip(CircleShape).clickable { carPage = null }.padding(end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Settings", Modifier.padding(8.dp))
                Text(cars.firstOrNull { it.vin == vin }?.title() ?: "My car", style = MaterialTheme.typography.titleLarge, maxLines = 1)
            }
            MyCarSection(vm, showTitle = false, onlyVin = vin, onGone = { carPage = null })
        }
        return
    }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }

    LaunchedEffect(demo, connectionType) { if (!demo && connectionType == "bluetooth") ensureBtPermission { vm.loadPairedDevices() } }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = BottomBarSpace)) {
        MyCarEntry(vm) { carPage = it }
        SectionTitle("Connection")
        replay?.let { name ->
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Replaying a recording", fontWeight = FontWeight.Bold)
                        Text("Connect uses $name instead of the adapter or demo car.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = vm::stopReplay) { Text("STOP") }
                }
            }
        }
        // Connection type: the demo car is a third "connection" next to Bluetooth and Wi-Fi.
        val selected = if (demo) "demo" else connectionType
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("demo" to "Demo car", "bluetooth" to "Bluetooth", "wifi" to "Wi-Fi").forEachIndexed { i, (key, label) ->
                SegmentedButton(
                    selected = selected == key,
                    onClick = {
                        if (key == "demo") vm.setDemoMode(true)
                        else { vm.setDemoMode(false); vm.setConnectionType(key) }
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                ) { Text(label) }
            }
        }

        when (selected) {
            "demo" -> Text("A simulated CAN car answers with live data, fault codes, freeze frame and Mode 06 results – " +
                "handy for trying the app without a car.", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            "wifi" -> WifiSettings(vm)
            else -> {
                GlassCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        // The adapter in use; tap to open the list of paired devices.
                        Row(Modifier.fillMaxWidth().clickable { showDevices = !showDevices }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Adapter", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(paired.firstOrNull { it.address == chosen }?.name ?: vm.adapterName.value ?: "None selected",
                                    fontWeight = FontWeight.Bold)
                                chosen?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            Text(if (showDevices) "Close" else "Change", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge)
                            Icon(if (showDevices) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.primary)
                        }
                        if (showDevices || chosen == null) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        if (paired.isEmpty()) {
                            Text("No paired devices found. Pair your ELM327 in Android settings first (PIN 1234 or 0000).",
                                Modifier.padding(16.dp))
                        }
                        paired.forEach { d ->
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.chooseAdapter(d); showDevices = false }.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = d.address == chosen, onClick = { vm.chooseAdapter(d); showDevices = false })
                                Column {
                                    Text(d.name)
                                    Text(d.address, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Row(Modifier.padding(horizontal = 8.dp)) {
                            TextButton(onClick = { ensureBtPermission { vm.loadPairedDevices() } }) { Text("REFRESH") }
                            TextButton(onClick = {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            }) { Text("BLUETOOTH SETTINGS") }
                        }
                        }
                    }
                }
            }
        }

        // Advanced connection options, right under the adapter they apply to.
        Text("ADVANCED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().clickable { showProtocols = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("OBD protocol", Modifier.weight(1f))
                    val (name, detail) = PROTOCOL_CHOICES.first { it.first == protocol }.let { it.second to it.third }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(name)
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                SwitchRow("Wait longer for ECU responses", "May improve communication with slower ECUs", slow, vm::setSlowEcu)
                if (selected == "bluetooth") SwitchRow("Use secure Bluetooth connection",
                    "Only turn off if the adapter won't connect otherwise", secure, vm::setSecureBluetooth)
                SwitchRow("Read VIN number", "Asks the car for its VIN when connecting", readVin, vm::setReadVin)
            }
        }

        SectionTitle("General")
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                SettingRow("Theme") {
                    SingleChoiceSegmentedButtonRow {
                        listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").forEachIndexed { i, (key, label) ->
                            SegmentedButton(selected = theme == key, onClick = { vm.setTheme(key) },
                                shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(label) }
                        }
                    }
                }
                SettingRow("Units system") {
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(selected = !imperial, onClick = { vm.setImperialUnits(false) },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Metric") }
                        SegmentedButton(selected = imperial, onClick = { vm.setImperialUnits(true) },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Imperial") }
                    }
                }
                SwitchRow("Keep screen on when reading live data", "Live Data, Gauges and while a trip records",
                    keepOn, vm::setKeepScreenOn)
            }
        }

        SectionTitle("Trip recording")
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                SwitchRow("Record GPS position", "Saves the route, altitude and GPS speed with each trip. Export adds a GPX track. " +
                    "Start a trip with the REC button next to the connection status.", gpsTrips, vm::setGpsInTrips)
            }
        }

        SectionTitle("Background recording")
        BackgroundCard()

        SectionTitle("Help")
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow("Introduction", "Setup, the tabs and My car – a short tour", Modifier.clickable { vm.replayOnboarding() }) { }
            SettingRow("Connection instructions", "Pairing, Wi-Fi adapters, ignition, troubleshooting",
                Modifier.clickable { showHelp = true }) { }
        }

        SectionTitle("Data")
        OutlinedButton(onClick = { vm.clearHistory() }) { Text("Delete fault code history") }

        DebugSection(vm)

        SectionTitle("About")
        Text("Version $version", fontWeight = FontWeight.Bold)
        Text(
            "OBD Scan reads generic OBD-II (SAE J1979) data through an ELM327 adapter. " +
                "Manufacturer-specific modules (ABS, airbag, gearbox) need extended PIDs and are not covered yet.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showProtocols) ProtocolSheet(protocol, onPick = { vm.setObdProtocol(it); showProtocols = false },
        onDismiss = { showProtocols = false })
    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("OK") } },
        title = { Text("Connecting your adapter") },
        text = { Text(CONNECTION_HELP, Modifier.verticalScroll(rememberScrollState())) },
    )
}

/** Protocol id (ATSP), name, detail – as the ELM327 numbers them. */
private val PROTOCOL_CHOICES = listOf(
    Triple(0, "Automatic", "Recommended"),
    Triple(1, "SAE J1850 PWM", "41.6 kbaud"),
    Triple(2, "SAE J1850 VPW", "10.4 kbaud"),
    Triple(3, "ISO 9141-2", "5 baud init, 10.4 kbaud"),
    Triple(4, "ISO 14230-4 KWP", "5 baud init, 10.4 kbaud"),
    Triple(5, "ISO 14230-4 KWP", "fast init, 10.4 kbaud"),
    Triple(6, "ISO 15765-4 CAN", "11 bit ID, 500 kbaud"),
    Triple(7, "ISO 15765-4 CAN", "29 bit ID, 500 kbaud"),
    Triple(8, "ISO 15765-4 CAN", "11 bit ID, 250 kbaud"),
    Triple(9, "ISO 15765-4 CAN", "29 bit ID, 250 kbaud"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtocolSheet(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Select OBD protocol", Modifier.fillMaxWidth().padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        LazyColumn(Modifier.padding(horizontal = 12.dp)) {
            items(PROTOCOL_CHOICES) { (id, name, detail) ->
                val sel = id == current
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .then(if (sel) Modifier.border(1.dp, Orange, RoundedCornerShape(8.dp))
                            .background(Orange.copy(alpha = 0.12f), RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onPick(id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        Text(detail, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (sel) Icon(Icons.Filled.CheckCircle, "Selected", tint = Orange)
                }
            }
            item { Text("Forcing a protocol skips the search on connect. If the car doesn't answer, go back to Automatic.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun WifiSettings(vm: MainViewModel) {
    val host by vm.wifiHost.collectAsStateWithLifecycle()
    val port by vm.wifiPort.collectAsStateWithLifecycle()
    var hostText by rememberSaveable { mutableStateOf(host) }
    var portText by rememberSaveable { mutableStateOf(port.toString()) }
    val portNum = portText.toIntOrNull()?.takeIf { it in 1..65535 }
    GlassCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hostText, { hostText = it; portNum?.let { p -> vm.setWifiAddress(it, p) } },
                    Modifier.weight(2f), label = { Text("Adapter IP") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(portText, { portText = it.filter(Char::isDigit).take(5)
                        portText.toIntOrNull()?.takeIf { p -> p in 1..65535 }?.let { p -> vm.setWifiAddress(hostText, p) } },
                    Modifier.weight(1f), label = { Text("Port") }, singleLine = true, isError = portNum == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("Join the adapter's Wi-Fi network (often \"OBDII\" or \"WiFi_OBDII\") in Android settings first. " +
                "Most adapters use 192.168.0.10 : 35000.", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { hostText = "192.168.0.10"; portText = "35000"; vm.setWifiAddress("192.168.0.10", 35000) }) {
                Text("RESET TO DEFAULT")
            }
        }
    }
}

/** Shows whether Android may cut trips short in the background, with a fix. Re-checked when the screen resumes. */
@Composable
private fun BackgroundCard() {
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(Background.isUnrestricted(context)) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) unrestricted = Background.isUnrestricted(context)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) {
            SettingRow("Run without battery restrictions",
                if (unrestricted) "Allowed – trips keep recording behind navigation apps and with the screen off"
                else "Restricted – Android may pause or close the app during long trips") {
                if (unrestricted) Icon(Icons.Filled.CheckCircle, "Allowed", tint = Orange)
                else TextButton(onClick = { Background.requestUnrestricted(context) }) { Text("ALLOW") }
            }
            Text(
                "A trip records in a foreground service (notification with STOP), so you can use a navigation app in front. " +
                    "If the adapter drops out, the app reconnects by itself while the GPS track continues." +
                    if (Background.isSamsung) "\n\nSamsung: Settings → Battery → Background usage limits – make sure OBD Scan " +
                        "is not in \"Sleeping\" or \"Deep sleeping\" apps." else "",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { Background.openAppBatterySettings(context) }, Modifier.padding(start = 4.dp)) {
                Text("APP BATTERY SETTINGS")
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, subtitle, Modifier.clickable { onChange(!checked) }) {
        Switch(checked = checked, onCheckedChange = onChange)
    }

private const val CONNECTION_HELP = """Bluetooth adapter
1. Plug the adapter into the OBD socket (under the dashboard, driver's side).
2. Turn the ignition ON (engine running is fine).
3. Pair it in Android Bluetooth settings – PIN is usually 1234 or 0000.
4. Settings → Connection: choose Bluetooth, tap Change and pick the adapter.
5. Tap the status pill at the top right ("Offline") and press Connect.

Wi-Fi adapter
1. Plug in, ignition ON.
2. In Android Wi-Fi settings join the adapter's network (e.g. "OBDII", "WiFi_OBDII"). Android may warn "no internet" – stay connected.
3. Settings → Connection: choose Wi-Fi and check the IP and port (usually 192.168.0.10 : 35000).
4. Tap the status pill at the top right and press Connect.

If it doesn't connect
• The first connect can take up to 15 s while the adapter searches for the protocol.
• "Car did not answer": check the ignition; set OBD protocol (Connection → Advanced) back to Automatic.
• Bluetooth connects but fails: turn off "Use secure Bluetooth connection" (Connection → Advanced).
• Old or slow cars (pre-2008, K-line): turn on "Wait longer for ECU responses" (Connection → Advanced).
• No VIN or "New car found" never appears: check "Read VIN number" is on; some older cars don't report a VIN – add the car by hand in My car.
• Cheap "v2.1" clones often drop commands – a PIC18F25K80-based v1.5, Vgate or OBDLink is more reliable."""

/** Raw Bluetooth traffic recorder + replay, for reproducing a real car without the car. */
@Composable
private fun DebugSection(vm: MainViewModel) {
    val context = LocalContext.current
    val recordRaw by vm.recordRaw.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val recordings by vm.recordings.collectAsStateWithLifecycle()
    val replay by vm.replayFile.collectAsStateWithLifecycle()
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importRecording(uri)
    }
    val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = !open },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SectionTitle("Debug") }
        if (recording != null) Text("● REC  ", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Hide debug tools" else "Show debug tools",
            Modifier.padding(top = 16.dp, end = 8.dp))
    }
    if (open) GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Record raw Bluetooth data", fontWeight = FontWeight.Bold)
                    Text(
                        recording?.let { "● Recording to ${it.name}" }
                            ?: "Saves every byte sent to and received from the adapter, starting with the next connect. " +
                            "Replay it later to simulate this car without it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (recording != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = recordRaw, onCheckedChange = vm::setRecordRaw)
            }
            HorizontalDivider()
            if (recordings.isEmpty()) {
                Text("No recordings yet.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            recordings.forEach { f ->
                val active = f == recording
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = if (f.name == replay) FontWeight.Bold else FontWeight.Normal)
                        Text(
                            "${dateFmt.format(Date(f.lastModified()))} · ${f.length() / 1024} KB" +
                                when { active -> " · recording…"; f.name == replay -> " · replaying"; else -> "" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (f.name == replay) {
                        IconButton(onClick = vm::stopReplay) { Icon(Icons.Default.Stop, "Stop replay") }
                    } else {
                        IconButton(onClick = { vm.startReplay(f) }, enabled = !active) { Icon(Icons.Default.PlayArrow, "Replay") }
                    }
                    IconButton(onClick = { vm.shareRecording(context, f) }, enabled = !active) { Icon(Icons.Default.Share, "Share") }
                    IconButton(onClick = { vm.deleteRecording(f) }, enabled = !active) { Icon(Icons.Default.Delete, "Delete") }
                }
            }
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { importer.launch(arrayOf("*/*")) }) { Text("IMPORT RECORDING") }
                TextButton(onClick = vm::refreshRecordings) { Text("REFRESH") }
            }
        }
    }
}

/** My car in Settings: just the car names; tap one for its details page. */
@Composable
private fun MyCarEntry(vm: MainViewModel, onOpen: (vin: String) -> Unit) {
    val car by vm.car.collectAsStateWithLifecycle()
    val all by vm.carList.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    SectionTitle("My car")
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) {
            // The car in use first.
            all.sortedByDescending { it.vin == car?.vin }.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(c.vin) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val inUse = c.vin == car?.vin
                    Icon(Icons.Filled.DirectionsCar, null, Modifier.size(24.dp),
                        tint = if (inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(c.title(), Modifier.weight(1f), fontWeight = if (inUse) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().clickable { adding = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Add, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(if (all.isEmpty()) "Add your car" else "Add car", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (adding) AddCarFlow(vm, onDismiss = { adding = false }) { vin -> adding = false; onOpen(vin) }
}
