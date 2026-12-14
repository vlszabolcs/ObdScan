package dev.obdscan.ui.screens

import android.annotation.SuppressLint
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.obdscan.data.TripPlayback
import dev.obdscan.obd.Pids
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.components.LineChart
import dev.obdscan.data.Units
import dev.obdscan.ui.components.show
import dev.obdscan.ui.components.shownUnit
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.Good
import dev.obdscan.ui.theme.Orange
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SPEEDS = listOf(1, 2, 5, 10, 30, 60)

/** Label + unit for a data box field (a PID or one of the GPS pseudo fields). */
private data class FieldInfo(val short: String, val name: String, val unit: String, val format: (Double) -> String)

private fun fieldInfo(id: Int): FieldInfo? = when (id) {
    TripPlayback.GPS_SPEED -> FieldInfo("GPS speed", "GPS speed", Units.unit("km/h")) {
        String.format(Locale.US, "%.0f", Units.convert(it, "km/h").first) }
    TripPlayback.GPS_ALTITUDE -> FieldInfo("Altitude", "GPS altitude", Units.unit("m")) {
        String.format(Locale.US, "%.0f", Units.convert(it, "m").first) }
    TripPlayback.GPS_ACCURACY -> FieldInfo("Accuracy", "GPS accuracy", Units.unit("m")) {
        String.format(Locale.US, "±%.0f", Units.convert(it, "m").first) }
    TripPlayback.GPS_SATS -> FieldInfo("Satellites", "Satellites used", "") { String.format(Locale.US, "%.0f", it) }
    else -> Pids.byId[id]?.let { p -> FieldInfo(p.short, p.name, p.shownUnit) { v -> p.show(v) } }
}

private val GlassRim = androidx.compose.foundation.BorderStroke(1.dp,
    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x0FFFFFFF))))
private val OverlayShape = RoundedCornerShape(24.dp)

/** Smoked glass over the map: the map can't be backdrop-blurred (it is a View), so a darker tint keeps text readable. */
@Composable
private fun overlayColor() = Color(0xC22E3850)

/** Plays a recorded trip on a full-screen OpenStreetMap map, with the OBD values floating on top. */
@Composable
fun TripPlayerScreen(vm: MainViewModel, tripId: Long, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    DisposableEffect(Unit) {
        vm.fullscreen.value = true
        onDispose { vm.fullscreen.value = false }
    }
    var playback by remember { mutableStateOf<TripPlayback?>(null) }
    LaunchedEffect(tripId) { playback = vm.loadPlayback(tripId) }

    val p = playback
    when {
        p == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        !p.hasTrack -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("This trip has no GPS track. Turn on \"Record GPS position\" before recording.")
        }
        else -> Player(vm, p, onClose)
    }
}

@Composable
private fun Player(vm: MainViewModel, p: TripPlayback, onClose: () -> Unit) {
    var t by rememberSaveable { mutableLongStateOf(p.start) }
    var playing by rememberSaveable { mutableStateOf(false) }
    // Default speed: the whole trip plays in about two minutes.
    var speed by rememberSaveable { mutableIntStateOf(SPEEDS.firstOrNull { p.durationMs / it <= 120_000 } ?: SPEEDS.last()) }
    var colorBy by rememberSaveable { mutableIntStateOf(TripPlayback.GPS_SPEED) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var boxOpen by rememberSaveable { mutableStateOf(true) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    val chosen by vm.playerFields.collectAsStateWithLifecycle()

    val allFields = remember(p) { TripPlayback.GPS_FIELDS + p.pids }
    val fields = chosen?.let { c -> allFields.filter { it in c } } ?: allFields

    LaunchedEffect(playing, speed) {
        if (!playing) return@LaunchedEffect
        if (t >= p.end) t = p.start
        var last = withFrameMillis { it }
        while (playing) {
            withFrameMillis { now ->
                t = (t + (now - last) * speed).coerceAtMost(p.end)
                last = now
            }
            if (t >= p.end) playing = false
        }
    }

    // clipToBounds: osmdroid otherwise paints tiles over the views around it.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        TripMap(p, t, colorBy, follow, onUserMoved = { follow = false }, Modifier.fillMaxSize())

        // ---- Top: back + title, data box on the right ----
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = overlayColor(), border = GlassRim) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
                Spacer(Modifier.width(8.dp))
                Surface(shape = OverlayShape, color = overlayColor(), border = GlassRim) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(p.trip.startedAt)),
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Text(buildString {
                            append(fmtDuration(p.durationMs))
                            p.trip.distanceM?.let { append(" · " + Units.distance(it)) }
                            append(" · ${p.trip.sampleCount} readings")
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            DataBox(p, t, fields, colorBy, open = boxOpen,
                onToggle = { boxOpen = !boxOpen }, onFilter = { showFilter = true }, onSelect = { colorBy = it },
                modifier = Modifier.align(Alignment.End))
        }

        // ---- Bottom: attribution + follow button, then the playback panel ----
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("© OpenStreetMap contributors", Modifier.background(Color.White.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp), color = Color.Black, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                if (!follow) SmallFloatingActionButton(onClick = { follow = true }) { Icon(Icons.Filled.MyLocation, "Follow") }
            }
            Spacer(Modifier.height(6.dp))
            Surface(shape = OverlayShape, color = overlayColor(), border = GlassRim, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Legend(p, colorBy)
                    if (colorBy >= 0) LineChart(p.samplesBetween(colorBy, t - 60_000, t), 60_000, Orange,
                        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp, vertical = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { playing = !playing }) {
                            Icon(when { playing -> Icons.Filled.Pause; t >= p.end -> Icons.Filled.Replay; else -> Icons.Filled.PlayArrow },
                                if (playing) "Pause" else "Play")
                        }
                        Slider(
                            value = ((t - p.start).toFloat() / p.durationMs).coerceIn(0f, 1f),
                            onValueChange = { t = p.start + (it * p.durationMs).toLong(); follow = true },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size] }) { Text("${speed}×") }
                    }
                    Text("${fmtDuration(t - p.start)} / ${fmtDuration(p.durationMs)}",
                        Modifier.padding(start = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showFilter) FieldFilterSheet(allFields, chosen, onChange = { set ->
        vm.setPlayerFields(if (set.size == allFields.size) null else set)
    }, onDismiss = { showFilter = false })
}

/** Floating, collapsible list of values at the playback moment. Tap a row to colour the route by it. */
@Composable
private fun DataBox(
    p: TripPlayback, t: Long, fields: List<Int>, colorBy: Int, open: Boolean,
    onToggle: () -> Unit, onFilter: () -> Unit, onSelect: (Int) -> Unit, modifier: Modifier,
) {
    Surface(shape = OverlayShape, color = overlayColor(), border = GlassRim, modifier = modifier.width(210.dp)) {
        Column {
            Row(Modifier.clickable(onClick = onToggle).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Data (${fields.size})", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onFilter, Modifier.size(36.dp)) { Icon(Icons.Filled.FilterList, "Choose fields", Modifier.size(20.dp)) }
                IconButton(onClick = onToggle, Modifier.size(36.dp)) {
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Collapse" else "Expand")
                }
            }
            if (open) Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                if (fields.isEmpty()) Text("No fields – tap the filter to pick some.", Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall)
                fields.forEach { id ->
                    val info = fieldInfo(id) ?: return@forEach
                    val selected = id == colorBy
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(id) }
                            .background(if (selected) Orange.copy(alpha = 0.18f) else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(info.short, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = if (selected) Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.fieldAt(id, t)?.let(info.format) ?: "—", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium)
                        if (info.unit.isNotEmpty()) Text(" " + info.unit, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Pick which fields the data box shows. Saved, so the next trip opens the same way. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldFilterSheet(all: List<Int>, chosen: Set<Int>?, onChange: (Set<Int>) -> Unit, onDismiss: () -> Unit) {
    val selected = chosen ?: all.toSet()
    var query by rememberSaveable { mutableStateOf("") }
    val visible = all.filter { id ->
        val i = fieldInfo(id) ?: return@filter false
        query.isBlank() || i.name.contains(query.trim(), true) || i.short.contains(query.trim(), true) ||
            i.unit.contains(query.trim(), true)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Data box fields", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { onChange(selected + visible) }) { Text("ALL") }
                TextButton(onClick = { onChange(selected - visible.toSet()) }) { Text("NONE") }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Filled.Search, null) })
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = 8.dp)) {
                items(visible, key = { it }) { id ->
                    val info = fieldInfo(id)!!
                    Row(Modifier.fillMaxWidth().clickable {
                        onChange(if (id in selected) selected - id else selected + id)
                    }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(info.name)
                            Text((if (id < 0) "GPS" else Pids.byId[id]?.let { if (it.viaAdapter) "Adapter (ATRV)" else "PID 0x" + it.hex }) +
                                if (info.unit.isNotEmpty()) " · ${info.unit}" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Checkbox(checked = id in selected, onCheckedChange = { on -> onChange(if (on) selected + id else selected - id) })
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Legend(p: TripPlayback, colorBy: Int) {
    val values = remember(p, colorBy) { p.colorValues(colorBy).filterNotNull() }
    val info = fieldInfo(colorBy)
    Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Route: ${info?.short ?: "?"}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        if (values.isEmpty() || info == null) {
            Text("no data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Row
        }
        Text(info.format(values.min()), style = MaterialTheme.typography.bodySmall)
        Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(6.dp)
            .background(Brush.horizontalGradient(listOf(Good, Color(0xFFFFEB3B), Bad)), RoundedCornerShape(3.dp)))
        Text("${info.format(values.max())} ${info.unit}", style = MaterialTheme.typography.bodySmall)
    }
}

/** osmdroid MapView in Compose: coloured route, start/end dots, and the moving car marker. */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun TripMap(p: TripPlayback, t: Long, colorBy: Int, follow: Boolean, onUserMoved: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val points = remember(p) { p.locations.map { GeoPoint(it.lat, it.lon) } }
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            controller.setZoom(16.0)                   // sane start until the route is fitted
            controller.setCenter(points.first())
        }
    }
    fun dot(color: Int, sizeDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(with(density) { 2.dp.roundToPx() }, android.graphics.Color.WHITE)
        with(density) { setSize(sizeDp.dp.roundToPx(), sizeDp.dp.roundToPx()) }
    }
    val car = remember {
        Marker(map).apply {
            setIcon(dot(Orange.toArgb(), 20))
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> true }
        }
    }

    // Keep osmdroid's tile loading in step with the screen lifecycle.
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        map.onResume()
        onDispose { lifecycle.removeObserver(obs); map.onPause(); map.onDetach() }
    }

    // Route + start/end markers, rebuilt only when the colour source changes.
    LaunchedEffect(p, colorBy) {
        map.overlays.removeAll { it is Polyline || (it is Marker && it !== car) }
        val width = with(density) { 5.dp.toPx() }
        routeSegments(p.colorValues(colorBy)).forEach { (from, to, color) ->
            map.overlays.add(Polyline(map).apply {
                setPoints(points.subList(from, to + 1))
                outlinePaint.color = color
                outlinePaint.strokeWidth = width
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                infoWindow = null
            })
        }
        listOf(points.first() to Good, points.last() to Bad).forEach { (pt, c) ->
            map.overlays.add(Marker(map).apply {
                position = pt
                setIcon(dot(c.toArgb(), 14))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> true }
            })
        }
        map.overlays.remove(car)
        map.overlays.add(car)            // car on top
        map.invalidate()
    }

    AndroidView(
        factory = {
            map.setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_MOVE) onUserMoved(); false }
            map.addOnFirstLayoutListener { _, _, _, _, _ ->
                map.zoomToBoundingBox(routeBox(points), false, with(density) { 96.dp.roundToPx() })   // room for the overlays
            }
            map
        },
        modifier = modifier,
        update = { m ->
            p.positionAt(t)?.let { pos ->
                val gp = GeoPoint(pos.lat, pos.lon)
                car.position = gp
                if (follow && m.isLayoutOccurred) m.controller.setCenter(gp)
            }
            m.invalidate()
        },
    )
}

/**
 * Splits the route into runs of the same colour (8 steps from green = low to red = high), so a
 * long trip becomes a handful of polylines instead of one per GPS fix.
 */
private fun routeSegments(values: List<Double?>): List<Triple<Int, Int, Int>> {
    if (values.size < 2) return emptyList()
    val known = values.filterNotNull()
    val lo = known.minOrNull() ?: 0.0
    val hi = known.maxOrNull() ?: 1.0
    val steps = 8
    fun bucket(v: Double?): Int = if (v == null || hi - lo < 1e-9) -1 else (((v - lo) / (hi - lo)) * (steps - 1)).toInt()
    fun color(b: Int): Int = if (b < 0) Color.Gray.toArgb() else {
        val f = b / (steps - 1f)
        (if (f < 0.5f) lerp(Good, Color(0xFFFFEB3B), f * 2) else lerp(Color(0xFFFFEB3B), Bad, (f - 0.5f) * 2)).toArgb()
    }
    val out = mutableListOf<Triple<Int, Int, Int>>()
    var start = 0
    var b = bucket(values[0])
    for (i in 1 until values.size) {
        val nb = bucket(values[i])
        if (nb != b || i == values.size - 1) {
            out += Triple(start, i, color(b))      // segment ends on the point where the colour changes
            start = i; b = nb
        }
    }
    return out
}

private fun gpsSummary(p: TripPlayback.Position) = buildString {
    p.speedKmh?.let { append(String.format(Locale.US, "%.0f km/h", it)) }
    p.altitude?.let { append(String.format(Locale.US, " · %.0f m", it)) }
    p.accuracy?.let { append(String.format(Locale.US, " · ±%.0f m", it)) }
    p.satsUsed?.takeIf { it > 0 }?.let { append(" · $it sats") }
}

private fun fmtDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/** Route bounds, at least ~200 m each way so a straight or very short route doesn't zoom to infinity. */
private fun routeBox(points: List<GeoPoint>): BoundingBox {
    val pad = 0.002
    val n = points.maxOf { it.latitude }; val s = points.minOf { it.latitude }
    val e = points.maxOf { it.longitude }; val w = points.minOf { it.longitude }
    val cLat = (n + s) / 2; val cLon = (e + w) / 2
    val hLat = maxOf((n - s) / 2, pad); val hLon = maxOf((e - w) / 2, pad)
    return BoundingBox(cLat + hLat, cLon + hLon, cLat - hLat, cLon - hLon)
}
