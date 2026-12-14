package dev.obdscan.ui.screens

import dev.obdscan.ui.components.tapOrLongDrag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.GlassCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.obd.ConnState
import dev.obdscan.obd.LivePoller
import dev.obdscan.obd.Pid
import dev.obdscan.obd.Pids
import dev.obdscan.obd.ObdSession
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.components.LineChart
import dev.obdscan.ui.components.show
import dev.obdscan.ui.components.shownUnit
import java.util.Locale

/** Keeps the poller running while this composable is on screen. */
@Composable
fun KeepPolling(poller: LivePoller) {
    DisposableEffect(poller) {
        poller.acquire()
        onDispose { poller.release() }
    }
}

@Composable
fun NotConnectedHint() {
    GlassCard(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Connect to the car (or enable Demo mode in Settings) to see live data.", Modifier.padding(16.dp))
    }
}

/** PIDs the car supports, or every known PID before the first connection. */
fun availablePids(session: ObdSession): List<Pid> =
    Pids.all.filter { session.supports(it) }

@Composable
fun PidPicker(vm: MainViewModel) {
    val selected by vm.poller.selected.collectAsStateWithLifecycle()
    var showSheet by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { showSheet = true }) {
            Icon(Icons.Default.FilterList, contentDescription = null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sensors (${selected.size})")
        }
        Spacer(Modifier.width(8.dp))
        // Quick view of what is shown; tap a chip to hide that sensor.
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(selected.mapNotNull { Pids.byId[it] }, key = { it.id }) { p ->
                FilterChip(selected = true, onClick = { vm.poller.toggle(p.id) }, label = { Text(p.short) })
            }
        }
    }
    if (showSheet) SensorFilterSheet(vm) { showSheet = false }
}

/** Full-screen-ish checklist with search, so you choose exactly which sensors the Live tab shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SensorFilterSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val selected by vm.poller.selected.collectAsStateWithLifecycle()
    val supported = vm.session.supportedPids
    var query by rememberSaveable { mutableStateOf("") }
    // "available" = everything this car answers plus adapter data (12 V); "all" = every PID the app knows.
    var filter by rememberSaveable { mutableStateOf("available") }
    val available = Pids.all.filter { vm.session.supports(it) }
    val counts = mapOf("available" to available.size, "all" to Pids.all.size, "selected" to selected.size)

    val q = query.trim()
    val visible = Pids.all.filter { p ->
        when (filter) {
            "available" -> vm.session.supports(p)
            "selected" -> p.id in selected
            else -> true
        } &&
            (q.isEmpty() || p.name.contains(q, true) || p.short.contains(q, true) ||
                p.unit.contains(q, true) || p.shownUnit.contains(q, true) || p.hex.contains(q.removePrefix("0x").removePrefix("0X"), true))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Select sensors", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Text("${selected.size} shown", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search name, unit or PID (e.g. 0C)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                },
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                listOf("available" to "All available", "all" to "All sensors", "selected" to "Selected").forEach { (key, label) ->
                    FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text("$label (${counts[key]})") })
                }
            }
            Text(
                when {
                    filter != "available" -> "Tap ALL to show every sensor in this list."
                    supported.isEmpty() -> "Not connected yet: the car's own list appears after connecting. Until then every known sensor counts as available."
                    else -> "Everything your car reports, plus the adapter's 12 V reading. ALL shows them all on the Live tab."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    vm.poller.selected.value = (selected + visible.map { it.id }.filterNot { it in selected })
                }) { Text("ALL") }
                TextButton(onClick = {
                    val hide = visible.map { it.id }.toSet()
                    vm.poller.selected.value = selected.filterNot { it in hide }
                }) { Text("NONE") }
            }
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(visible, key = { it.id }) { p ->
                    val isSupported = vm.session.supports(p)
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.poller.toggle(p.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge,
                                color = if (isSupported) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text((if (p.viaAdapter) "Adapter (ATRV)" else "PID 0x${p.hex}") + " · ${p.shownUnit}" + if (isSupported) "" else " · not supported by this car",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Checkbox(checked = p.id in selected, onCheckedChange = { vm.poller.toggle(p.id) })
                    }
                }
                if (visible.isEmpty()) item {
                    Text("No sensors match.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun LiveScreen(vm: MainViewModel) {
    KeepPolling(vm.poller)
    val conn by vm.conn.collectAsStateWithLifecycle()
    val series by vm.poller.series.collectAsStateWithLifecycle()
    val selected by vm.poller.selected.collectAsStateWithLifecycle()
    val rate by vm.poller.rate.collectAsStateWithLifecycle()

    // Tap a chart to open it big with details; long-press and drag to change the order (saved with the selection).
    var expanded by rememberSaveable { mutableStateOf(listOf<Int>()) }
    val listState = rememberLazyListState()
    var dragKey by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current

    fun dragBy(dy: Float) {
        val key = dragKey ?: return
        dragOffset += dy
        val items = listState.layoutInfo.visibleItemsInfo
        val me = items.firstOrNull { it.key == key } ?: return
        val order = vm.poller.selected.value
        // Wait until the list has laid out the previous swap.
        val firstChart = items.firstOrNull { it.key is Int }?.let { it.index - order.indexOf(it.key as Int) } ?: return
        if (me.index != firstChart + order.indexOf(key)) return
        val center = me.offset + dragOffset + me.size / 2f
        val target = items.firstOrNull { it.key is Int && it.key != key && center > it.offset && center < it.offset + it.size }
            ?: return
        val down = target.index > me.index
        val newTop = if (down) target.offset + target.size - me.size else target.offset
        vm.poller.selected.value = dev.obdscan.data.GaugeLayout.move(order, order.indexOf(key), order.indexOf(target.key as Int))
        dragOffset -= newTop - me.offset
    }

    LazyColumn(Modifier.padding(horizontal = 16.dp), state = listState, contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(String.format(Locale.US, "%.1f readings/s", rate), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = vm.poller::clear) { Text("CLEAR CHARTS") }
            }
            PidPicker(vm)
            Text("Tap a chart for details · long-press and drag to reorder",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
        }
        items(selected.mapNotNull { Pids.byId[it] }, key = { it.id }) { pid ->
            val samples = series[pid.id].orEmpty()
            val isDragged = dragKey == pid.id
            val big = pid.id in expanded
            GlassCard(
                (if (isDragged) Modifier.zIndex(1f) else Modifier.animateItem())
                    .fillMaxWidth().padding(vertical = 6.dp)
                    .graphicsLayer {
                        if (isDragged) { translationY = dragOffset; scaleX = 1.03f; scaleY = 1.03f; alpha = 0.95f }
                    }
                    .tapOrLongDrag(
                        key = pid.id,
                        // Read the current state here: this lambda lives as long as the gesture handler, not one frame.
                        onTap = { expanded = if (pid.id in expanded) expanded - pid.id else expanded + pid.id },
                        onDragStart = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragKey = pid.id; dragOffset = 0f
                        },
                        onDrag = ::dragBy,
                        onDragEnd = { dragKey = null; dragOffset = 0f },
                    ),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(pid.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(pid.show(samples.lastOrNull()?.v), style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(" " + pid.shownUnit, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (big) ChartDetails(pid, samples, vm.poller.windowMs)
                    else {
                        LineChart(samples, vm.poller.windowMs, MaterialTheme.colorScheme.primary,
                            Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp))
                        if (samples.isNotEmpty()) {
                            Text("min ${pid.show(samples.minOf { it.v })} · max ${pid.show(samples.maxOf { it.v })} · last 60 s",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item(key = "end") { Spacer(Modifier.height(24.dp)) }
    }
}

/** The opened chart: taller, with a value scale, a time scale and statistics for the window. */
@Composable
private fun ChartDetails(pid: Pid, samples: List<dev.obdscan.obd.Sample>, windowMs: Long) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.labelSmall
    // Same scale LineChart uses: data range plus 10 % above and below.
    val lo0 = samples.minOfOrNull { it.v }; val hi0 = samples.maxOfOrNull { it.v }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(240.dp)) {
        if (samples.size >= 2 && lo0 != null && hi0 != null) {
            var lo = lo0; var hi = hi0
            if (hi - lo < 1e-6) { lo -= 1; hi += 1 }
            val pad = (hi - lo) * 0.1; lo -= pad; hi += pad
            Column(Modifier.fillMaxHeight().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                for (i in 0..3) Text(pid.show(hi - (hi - lo) * i / 3), style = small, color = dim)
            }
        }
        LineChart(samples, windowMs, MaterialTheme.colorScheme.primary, Modifier.weight(1f).fillMaxHeight())
    }
    Row(Modifier.fillMaxWidth()) {
        val secs = windowMs / 1000
        Text("-${secs} s", style = small, color = dim)
        Spacer(Modifier.weight(1f)); Text("-${secs / 2} s", style = small, color = dim)
        Spacer(Modifier.weight(1f)); Text("now", style = small, color = dim)
    }
    if (samples.isEmpty()) {
        Text("No readings yet.", Modifier.padding(top = 8.dp), color = dim)
        return
    }
    val values = samples.map { it.v }
    val spanS = (samples.last().t - samples.first().t) / 1000.0
    val stats = listOf(
        "Now" to pid.show(values.last()),
        "Min" to pid.show(values.min()),
        "Average" to pid.show(values.average()),
        "Max" to pid.show(values.max()),
        "Time span" to String.format(Locale.US, "%.0f s", spanS),
        "Readings" to String.format(Locale.US, "%d (%.1f/s)", values.size, if (spanS > 0) (values.size - 1) / spanS else 0.0),
    )
    Column(Modifier.padding(top = 10.dp)) {
        stats.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                row.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = small, color = dim)
                        Text(value + if (label in listOf("Now", "Min", "Average", "Max")) " " + pid.shownUnit else "",
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text((if (pid.viaAdapter) "Adapter (ATRV)" else "PID 0x${pid.hex}") + " · scale ${pid.show(pid.min)}–${pid.show(pid.max)} ${pid.shownUnit} · tap to close",
            style = small, color = dim, modifier = Modifier.padding(top = 4.dp))
    }
}
