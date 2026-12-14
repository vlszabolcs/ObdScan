package dev.obdscan.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.GlassCard
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.style.TextAlign
import dev.obdscan.DiagState
import dev.obdscan.obd.ConnState
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.obd.ObdParser
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.components.show
import dev.obdscan.ui.components.shownUnit
import dev.obdscan.ui.theme.Amber
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.Good
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Names for the most common standardised OBDMIDs (SAE J1979 Appendix D). */
private fun midName(mid: Int): String = when (mid) {
    0x01 -> "O2 sensor B1S1"; 0x02 -> "O2 sensor B1S2"; 0x03 -> "O2 sensor B1S3"
    0x05 -> "O2 sensor B2S1"; 0x06 -> "O2 sensor B2S2"
    0x21 -> "Catalyst B1"; 0x22 -> "Catalyst B2"
    in 0x31..0x34 -> "EGR / VVT monitor"
    0x39 -> "EVAP (cap off)"; 0x3A -> "EVAP 0.090\""; 0x3B -> "EVAP 0.040\""; 0x3C -> "EVAP 0.020\""
    0x3D -> "Purge flow"
    in 0x41..0x48 -> "O2 sensor heater"
    in 0x61..0x64 -> "Heated catalyst"
    in 0x71..0x74 -> "Secondary air"
    in 0x81..0x84 -> "Fuel system"
    0xA1 -> "Misfire (general)"
    in 0xA2..0xAD -> "Misfire cylinder ${mid - 0xA1}"
    else -> "OBDMID 0x%02X".format(mid)
}

/** Sub-tabs of the Diagnostics screen. */
private enum class DiagPage(val title: String, val needs: String) {
    Faults("Faults", "read faults"),
    FreezeFrame("Freeze Frame", "read the freeze frame"),
    Emission("Emission", "check emission readiness"),
    History("History", ""),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DiagnosticsScreen(vm: MainViewModel) {
    val diag by vm.diag.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val connected = conn is ConnState.Connected
    var confirmClear by remember { mutableStateOf(false) }
    val pager = rememberPagerState { DiagPage.entries.size }
    val scope = rememberCoroutineScope()

    // First visit after connecting: scan right away instead of showing an empty page.
    LaunchedEffect(connected) {
        if (connected && diag.lastRead == null && !diag.loading) vm.readDiagnostics()
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear fault codes?") },
        text = { Text("This also erases the freeze frame and resets all readiness monitors – the car may fail an emission test until it has completed a few drive cycles.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearDtcs() }) { Text("CLEAR") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("CANCEL") } },
    )

    Column {
        // Pill tabs, scrollable so long titles fit on small phones.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DiagPage.entries.forEachIndexed { i, page ->
                val selected = pager.currentPage == i
                Text(
                    page.title,
                    Modifier
                        .then(if (selected) Modifier.glass(CircleShape, strong = true) else Modifier.clip(CircleShape))
                        .clickable { scope.launch { pager.animateScrollToPage(i) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        if (diag.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { i ->
            val page = DiagPage.entries[i]
            when {
                page == DiagPage.History -> HistoryPage(vm)
                // Show the last scan even after disconnecting; only an empty page asks to connect.
                diag.lastRead == null && !connected -> ConnectHint("Connect to your OBD interface to ${page.needs}")
                diag.lastRead == null -> ScanHint(vm, diag.loading)
                page == DiagPage.Faults -> FaultsPage(vm, diag, connected) { confirmClear = true }
                page == DiagPage.FreezeFrame -> FreezeFramePage(diag)
                else -> EmissionPage(diag)
            }
        }
    }
}

/** Big engine icon in a ring with a one-line hint, centred on the page. */
@Composable
private fun EmptyState(text: String, content: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp).padding(bottom = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(120.dp).border(1.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(EngineIcon, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.height(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        content()
    }
}

@Composable
private fun ConnectHint(text: String) = EmptyState(text)

@Composable
private fun ScanHint(vm: MainViewModel, loading: Boolean) =
    EmptyState(if (loading) "Reading the car…" else "Scan fault codes, freeze frame, readiness monitors and on-board tests") {
        if (!loading) Button(onClick = vm::readDiagnostics, Modifier.padding(top = 16.dp)) {
            Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(6.dp)); Text("READ")
        }
    }

@Composable
private fun ErrorText(diag: DiagState) {
    diag.error?.let { Text(it, color = Bad, modifier = Modifier.padding(top = 8.dp)) }
}

@Composable
private fun LastRead(diag: DiagState) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    diag.lastRead?.let {
        Text("Last read ${fmt.format(Date(it))}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun FaultsPage(vm: MainViewModel, diag: DiagState, connected: Boolean, onClear: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = vm::readDiagnostics, modifier = Modifier.weight(1f), enabled = connected && !diag.loading) {
                    Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(6.dp)); Text("READ")
                }
                OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f), enabled = connected && !diag.loading) {
                    Icon(Icons.Filled.DeleteSweep, null); Spacer(Modifier.width(6.dp)); Text("CLEAR")
                }
            }
            ErrorText(diag)
            LastRead(diag)
        }
        diag.readiness?.let { r ->
            item {
                GlassCard(Modifier.fillMaxWidth().padding(top = 12.dp), tint = if (r.milOn) Bad else Good) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (r.milOn) Icons.Filled.Warning else Icons.Filled.CheckCircle, null,
                            tint = if (r.milOn) Bad else Good, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(if (r.milOn) "Check engine light ON" else "Check engine light OFF", fontWeight = FontWeight.Bold)
                            Text("${r.dtcCount} confirmed code(s) reported by the ECU · ${if (r.compressionIgnition) "diesel" else "petrol"}")
                        }
                    }
                }
            }
        }
        diag.dtcs?.let { d ->
            item { SectionTitle("Fault codes") }
            item { DtcGroup(vm, "Stored (confirmed)", d.stored, Bad) }
            item { DtcGroup(vm, "Pending", d.pending, Amber) }
            item { DtcGroup(vm, "Permanent", d.permanent, MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        item { Spacer(Modifier.height(88.dp)) }   // room for the CONNECT button
    }
}

@Composable
private fun FreezeFramePage(diag: DiagState) {
    val ff = diag.freezeFrame ?: return EmptyState("No freeze frame stored.\nThe ECU saves one when a fault code sets.")
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        item {
            LastRead(diag)
            GlassCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Snapshot when ${ff.dtc} was set", fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 6.dp))
                    ff.values.forEach { (pid, v) -> InfoRow(pid.name, "${pid.show(v)} ${pid.shownUnit}") }
                }
            }
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

@Composable
private fun EmissionPage(diag: DiagState) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        item { LastRead(diag) }
        diag.readiness?.let { r ->
            item {
                val ready = r.monitors.all { it.complete }
                SectionTitle("Readiness monitors")
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if (ready) "All monitors complete – ready for emission test"
                             else "${r.monitors.count { !it.complete }} monitor(s) not complete yet",
                            fontWeight = FontWeight.Bold, color = if (ready) Good else Amber,
                            modifier = Modifier.padding(bottom = 8.dp))
                        r.monitors.forEach { MonitorRow(it) }
                    }
                }
            }
        } ?: item { Text("The ECU did not report readiness monitors.", color = MaterialTheme.colorScheme.onSurfaceVariant) }

        item { SectionTitle("On-board tests (Mode 06)") }
        val tests = diag.mode06
        if (tests == null) item {
            Text("Mode 06 results are only standardised on CAN cars (2008+ in the EU / US).",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (tests.isEmpty()) item {
            Text("The ECU reported no Mode 06 results.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else items(tests) { Mode06Row(it) }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

@Composable
private fun HistoryPage(vm: MainViewModel) {
    val history by vm.dtcHistory.collectAsStateWithLifecycle()
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    if (history.isEmpty()) return EmptyState("No scans saved yet.\nEvery fault code read is kept here.")
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        items(history, key = { it.id }) { log ->
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(dateFmt.format(Date(log.timestamp)) + if (log.cleared) " · codes cleared" else "",
                        fontWeight = FontWeight.Bold)
                    if (!log.cleared) {
                        val all = listOf(log.stored, log.pending, log.permanent).filter { it.isNotBlank() }
                        Text(if (all.isEmpty()) "No codes" else "Stored: ${log.stored.ifBlank { "–" }}   Pending: ${log.pending.ifBlank { "–" }}   Permanent: ${log.permanent.ifBlank { "–" }}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { TextButton(onClick = { vm.clearHistory() }) { Text("DELETE HISTORY") } }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

/** Check-engine silhouette (Material Icons has no engine symbol). */
private val EngineIcon: ImageVector by lazy {
    ImageVector.Builder("Engine", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(7f, 4f); horizontalLineTo(13f); verticalLineTo(6f); horizontalLineTo(11f); verticalLineTo(8f)
            horizontalLineTo(15f); lineTo(17f, 10f); horizontalLineTo(18f); verticalLineTo(9f); horizontalLineTo(20f)
            verticalLineTo(16f); horizontalLineTo(18f); verticalLineTo(15f); horizontalLineTo(17f); lineTo(15f, 18f)
            horizontalLineTo(9f); lineTo(7f, 16f); horizontalLineTo(5f); verticalLineTo(14f); horizontalLineTo(3f)
            verticalLineTo(16f); horizontalLineTo(2f); verticalLineTo(10f); horizontalLineTo(3f); verticalLineTo(12f)
            horizontalLineTo(5f); verticalLineTo(8f); horizontalLineTo(9f); verticalLineTo(6f); horizontalLineTo(7f); close()
        }
    }.build()
}

@Composable
private fun DtcGroup(vm: MainViewModel, title: String, codes: List<String>, color: Color) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text("$title (${codes.size})", style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (codes.isEmpty()) Text("None", Modifier.padding(top = 4.dp))
        codes.forEach { code ->
            GlassCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.background(color.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(code, color = color, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(vm.dictionary.describe(code))
                }
            }
        }
    }
}

@Composable
private fun MonitorRow(m: ObdParser.Monitor) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (m.complete) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null,
            tint = if (m.complete) Good else Amber, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(m.name, Modifier.weight(1f))
        Text(if (m.complete) "Complete" else "Incomplete", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Mode06Row(t: ObdParser.TestResult) {
    fun f(v: Double) = String.format(Locale.US, if (kotlin.math.abs(v) >= 100) "%.0f" else "%.3f", v)
    GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${midName(t.mid)} · TID %02X".format(t.tid), fontWeight = FontWeight.Bold)
                Text("${f(t.value)} ${t.unit}   (limits ${f(t.min)} … ${f(t.max)})",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (t.passed) "PASS" else "FAIL", color = if (t.passed) Good else Bad, fontWeight = FontWeight.Bold)
        }
    }
}
