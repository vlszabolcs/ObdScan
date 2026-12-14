package dev.obdscan.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import dev.obdscan.ui.components.shownUnit
import dev.obdscan.ui.components.show
import dev.obdscan.ui.theme.Orange
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.foundation.layout.PaddingValues
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.GlassCard
import dev.obdscan.data.Background
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.core.content.ContextCompat
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Map
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.data.GnssTracker
import dev.obdscan.data.Units
import dev.obdscan.obd.ConnState
import dev.obdscan.obd.Pids
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.components.Gauge
import dev.obdscan.ui.theme.Bad
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(vm: MainViewModel) {
    // The trip player replaces the dashboard (and stops live polling) while it's open.
    var playTrip by rememberSaveable { mutableStateOf<Long?>(null) }
    // A trip opened from elsewhere (My car → trips).
    val requested by vm.openTrip.collectAsStateWithLifecycle()
    LaunchedEffect(requested) { requested?.let { playTrip = it; vm.openTrip.value = null } }
    playTrip?.let { id -> TripPlayerScreen(vm, id, onClose = { playTrip = null }); return }
    val ai: dev.obdscan.ui.AiViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    KeepPolling(vm.poller)
    val context = LocalContext.current
    val conn by vm.conn.collectAsStateWithLifecycle()
    val series by vm.poller.series.collectAsStateWithLifecycle()
    val selected by vm.poller.selected.collectAsStateWithLifecycle()
    val compact by vm.compactGauges.collectAsStateWithLifecycle()
    val gaugeOrder by vm.gaugeOrder.collectAsStateWithLifecycle()
    val activeTrip by vm.trips.activeTripId.collectAsStateWithLifecycle()
    val trips by vm.tripList.collectAsStateWithLifecycle()
    val cars by vm.carList.collectAsStateWithLifecycle()
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        // Gauges in the user's arrangement: long-press to resize, long-press and drag to move.
        item {
            GaugeGrid(
                ids = dev.obdscan.data.GaugeLayout.arrange(selected, gaugeOrder),
                compact = compact,
                value = { series[it]?.lastOrNull()?.v },
                onToggleSize = vm::toggleGaugeSize,
                onReorder = vm::setGaugeOrder,
            ) { pid, v, small -> if (small) NumberTile(v, pid) else Gauge(v, pid, Modifier.fillMaxWidth()) }
        }
        item {
            Text("Gauges follow the PIDs selected on the Live Data tab. Long-press a gauge to switch between dial and number; long-press and drag to move it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        item {
            SectionTitle("Saved trips")
            if (trips.isEmpty()) Text("No trips yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        items(trips, key = { it.id }) { trip ->
            GlassCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fmt.format(Date(trip.startedAt)), fontWeight = FontWeight.Bold)
                        val dur = trip.endedAt?.let { (it - trip.startedAt) / 1000 }
                        Text(
                            if (dur == null) "in progress" else
                                "%d min %02d s · %d readings".format(dur / 60, dur % 60, trip.sampleCount) + when {
                                    trip.distanceM != null -> " · ${Units.distance(trip.distanceM)} GPS"
                                    trip.locationCount > 0 -> " · ${trip.locationCount} GPS points"
                                    else -> ""
                                },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TripCarLabel(trip, cars, onPick = { vin -> vm.setTripCar(trip, vin) })
                    }
                    // Summarise the trip and ask the AI chat (local or cloud model) to analyse it.
                    IconButton(onClick = { ai.analyseTrip(trip.id); vm.tab.value = dev.obdscan.ui.Tab.Ai },
                        enabled = trip.endedAt != null && trip.sampleCount > 0) {
                        Icon(Icons.Filled.AutoAwesome, "Analyse with AI", tint = Orange)
                    }
                    IconButton(onClick = { playTrip = trip.id }, enabled = trip.endedAt != null && trip.locationCount > 1) {
                        Icon(Icons.Filled.Map, "Play on map")
                    }
                    IconButton(onClick = { vm.exportTrip(context, trip) }, enabled = trip.endedAt != null) {
                        Icon(Icons.Filled.Share, "Export CSV / GPX")
                    }
                    IconButton(onClick = { vm.deleteTrip(trip) }, enabled = trip.endedAt != null) {
                        Icon(Icons.Filled.Delete, "Delete")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}


/** Compact gauge: the value as a big number, half the height of a dial. */
@Composable
private fun NumberTile(value: Double?, pid: dev.obdscan.obd.Pid) {
    // A dial is square (as tall as the tile is wide); this is half of that.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().height(maxWidth / 2).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(pid.show(value), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(" " + pid.shownUnit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp), maxLines = 1)
            }
            Text(pid.short, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Which car the trip belongs to; tap to move it to another car. */
@Composable
private fun TripCarLabel(trip: dev.obdscan.data.Trip, cars: List<dev.obdscan.data.CarProfile>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val car = cars.firstOrNull { it.vin == trip.vin }
    Box {
        Row(Modifier.padding(top = 2.dp).clickable(enabled = trip.endedAt != null) { open = true }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DirectionsCar, null, Modifier.size(14.dp),
                tint = if (car != null) Orange else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text(car?.title() ?: trip.vin?.takeIf { it.isNotBlank() }?.let { "VIN $it" } ?: "No car – tap to choose",
                style = MaterialTheme.typography.labelMedium,
                color = if (car != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            cars.forEach { c ->
                DropdownMenuItem(text = { Text(c.title()) }, onClick = { open = false; onPick(c.vin) },
                    trailingIcon = { if (c.vin == trip.vin) Icon(Icons.Filled.Check, null) })
            }
            DropdownMenuItem(text = { Text("No car") }, onClick = { open = false; onPick(null) })
        }
    }
}
