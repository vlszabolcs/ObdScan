package dev.obdscan.ui.screens

import androidx.compose.runtime.LaunchedEffect
import dev.obdscan.ui.theme.Good
import dev.obdscan.ui.theme.Amber
import dev.obdscan.data.MaintenanceDue
import dev.obdscan.data.MaintenanceItem
import dev.obdscan.data.Maintenance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.data.CarProfile
import dev.obdscan.data.Units
import dev.obdscan.data.VinDecoder
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.GlassCard
import dev.obdscan.ui.theme.Orange
import dev.obdscan.ui.theme.TextDim
import dev.obdscan.ui.theme.glass

/** "My car" in Settings: the profile built from the VIN, editable, with an optional online lookup. */
@Composable
fun MyCarSection(
    vm: MainViewModel,
    showTitle: Boolean = true,
    /** Show just this car (its own details page); null = the car in use plus the other saved cars. */
    onlyVin: String? = null,
    /** Called when [onlyVin]'s profile was deleted. */
    onGone: () -> Unit = {},
) {
    val active by vm.car.collectAsStateWithLifecycle()
    val all by vm.carList.collectAsStateWithLifecycle()
    val car = if (onlyVin != null) all.firstOrNull { it.vin == onlyVin } else active
    if (onlyVin != null && car == null) { LaunchedEffect(Unit) { onGone() }; return }
    val busy by vm.carLookupBusy.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CarProfile?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }

    if (showTitle) SectionTitle("My car") else Spacer(Modifier.padding(top = 12.dp))
    val c = car
    if (c == null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("No car profile yet", style = MaterialTheme.typography.titleMedium)
                Text("Connect to your car: the app reads the VIN and builds the profile. Or enter the VIN yourself " +
                    "(windscreen corner, door frame, registration document).",
                    style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 4.dp))
                Text("Enter VIN", Modifier.padding(top = 12.dp).glass(CircleShape, tint = Orange).clickable { adding = true }
                    .padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.titleSmall)
            }
        }
    } else {
        val info = remember(c.vin) { VinDecoder.decode(c.vin) }
        val trips by vm.tripList.collectAsStateWithLifecycle(emptyList())
        val odoNow = Maintenance.estimateOdometer(c, trips.filter { it.vin == c.vin && it.endedAt != null }.map { it.startedAt to it.distanceM })
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DirectionsCar, null, Modifier.size(28.dp), tint = Orange)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title(), style = MaterialTheme.typography.titleMedium)
                        Text(c.vin, style = MaterialTheme.typography.bodySmall, color = TextDim)
                    }
                    IconButton(onClick = { editing = c }) { Icon(Icons.Filled.Edit, "Edit car profile") }
                }
                Column(Modifier.padding(top = 8.dp, end = 10.dp)) {
                    InfoRow("Make", c.make.ifBlank { "—" })
                    InfoRow("Model", c.model.ifBlank { "—" })
                    InfoRow("Model year", c.year?.toString() ?: "—")
                    InfoRow("Engine", c.engine.ifBlank { "—" })
                    InfoRow("Fuel", c.fuel.ifBlank { "—" })
                    InfoRow("Gearbox", c.transmission.ifBlank { "—" })
                    InfoRow("Odometer", odoNow?.let { now ->
                        Units.distance(now * 1000.0, 0) + if (now != c.odometerKm) " (estimated with trips)" else ""
                    } ?: "— (set it to track services by distance)")
                    if (c.body.isNotBlank()) InfoRow("Body", c.body)
                    InfoRow("Built in", listOfNotNull(c.country.ifBlank { null }, info.region).distinct().joinToString(", ").ifBlank { "—" })
                    if (c.notes.isNotBlank()) InfoRow("Notes", c.notes)
                }
                Row(Modifier.padding(top = 10.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (c.onlineLookupAt == null) "Fill in details from the free NHTSA VIN database"
                            else "Details looked up online", style = MaterialTheme.typography.bodySmall, color = TextDim)
                        Text("Sends the VIN to vpic.nhtsa.dot.gov. Best for cars sold in North America.",
                            style = MaterialTheme.typography.labelSmall, color = TextDim)
                    }
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Orange)
                    else Text("Look up", Modifier.glass(CircleShape, tint = Orange).clickable { vm.lookupCar(c) }
                        .padding(horizontal = 16.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge)
                }
                // Trips and maintenance are part of this car's card, so it is clear whose they are.
                CarPart("Trips of this car") { CarTrips(vm, c) }
                CarPart("Maintenance") { CarMaintenance(vm, c, odoNow) }
            }
        }
        if (onlyVin != null && active?.vin != c.vin) Text("Use this car", Modifier.padding(top = 10.dp)
            .glass(CircleShape, tint = Orange).clickable { vm.selectCar(c.vin) }.padding(horizontal = 18.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleSmall)
        // Other saved cars: tap to switch.
        if (onlyVin == null) all.filter { it.vin != c.vin }.forEach { other ->
            GlassCard(Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { vm.selectCar(other.vin) }) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DirectionsCar, null, Modifier.size(20.dp), tint = TextDim)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(other.title(), style = MaterialTheme.typography.bodyMedium)
                        Text(other.vin, style = MaterialTheme.typography.labelSmall, color = TextDim)
                    }
                    Text("Use", color = Orange, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (onlyVin == null) Text("+ Add another car", Modifier.padding(top = 8.dp).clickable { adding = true }.padding(vertical = 6.dp),
            color = Orange, style = MaterialTheme.typography.labelLarge)
    }

    if (adding) VinEntryDialog(onDismiss = { adding = false }) { vin ->
        adding = false
        val existing = all.firstOrNull { it.vin == vin }
        if (existing != null) vm.selectCar(vin) else editing = CarProfile.fromVin(VinDecoder.decode(vin))
    }
    editing?.let { p ->
        CarEditDialog(p, isNew = all.none { it.vin == p.vin },
            onDismiss = { editing = null },
            onDelete = { vm.deleteCar(p.vin); editing = null },
            onSave = { vm.saveCar(it); editing = null })
    }
}

@Composable
private fun VinEntryDialog(onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val info = VinDecoder.decode(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter VIN") },
        text = {
            Column {
                OutlinedTextField(text, { text = VinDecoder.clean(it).take(17) }, singleLine = true,
                    label = { Text("17 characters") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii))
                Text(
                    when {
                        text.isEmpty() -> "Windscreen corner, driver's door frame, or the registration document (field E)."
                        !info.valid -> info.problem.orEmpty()
                        else -> listOfNotNull(info.manufacturer, info.modelYear?.let { "model year $it" }, info.country)
                            .joinToString(" · ").ifBlank { "Valid VIN" }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (text.isNotEmpty() && !info.valid) Bad else TextDim, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onOk(info.vin) }, enabled = info.valid) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun CarEditDialog(p: CarProfile, isNew: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (CarProfile) -> Unit,
                           found: Boolean = false) {
    var name by rememberSaveable { mutableStateOf(p.name) }
    var make by rememberSaveable { mutableStateOf(p.make) }
    var model by rememberSaveable { mutableStateOf(p.model) }
    var year by rememberSaveable { mutableStateOf(p.year?.toString().orEmpty()) }
    var engine by rememberSaveable { mutableStateOf(p.engine) }
    var fuel by rememberSaveable { mutableStateOf(p.fuel) }
    var gearbox by rememberSaveable { mutableStateOf(p.transmission) }
    val miles = Units.imperial
    // Typed in the unit the app shows; stored in km.
    var odo by rememberSaveable { mutableStateOf(p.odometerKm?.let { if (miles) Math.round(it / 1.609344).toString() else it.toString() }.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(p.notes) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (found) "New car found" else if (isNew) "New car" else "Edit car") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (found) Text("This car isn't in My car yet. Add it to keep its trips, odometer and maintenance together. " +
                    "Check what was read from the VIN and fill in the rest.", style = MaterialTheme.typography.bodyMedium)
                Text("VIN ${p.vin}", style = MaterialTheme.typography.bodySmall, color = TextDim)
                OutlinedTextField(name, { name = it }, label = { Text("Nickname (optional)") }, singleLine = true)
                OutlinedTextField(make, { make = it }, label = { Text("Make") }, singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true)
                OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4) }, label = { Text("Model year") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(engine, { engine = it }, label = { Text("Engine, e.g. 1.6 TDI 105 hp") }, singleLine = true)
                OutlinedTextField(fuel, { fuel = it }, label = { Text("Fuel: petrol, diesel, hybrid, LPG…") }, singleLine = true)
                OutlinedTextField(gearbox, { gearbox = it }, label = { Text("Gearbox: manual, automatic, DSG…") }, singleLine = true)
                OutlinedTextField(odo, { odo = it.filter(Char::isDigit).take(7) }, label = { Text(if (miles) "Odometer (mi)" else "Odometer (km)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text(if (found && p.odometerKm != null) "Read from the car" else "Updated automatically on connect if the car reports it") })
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes for the AI (service history, known issues…)") })
                if (!isNew) Text(if (confirmDelete) "Tap again to delete this profile" else "Delete profile",
                    Modifier.padding(top = 6.dp).clickable { if (confirmDelete) onDelete() else confirmDelete = true }.padding(vertical = 6.dp),
                    color = Bad, style = MaterialTheme.typography.labelLarge)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(p.copy(name = name.trim(), make = make.trim(), model = model.trim(), year = year.toIntOrNull(),
                    engine = engine.trim(), fuel = fuel.trim(), notes = notes.trim(), transmission = gearbox.trim(),
                    odometerKm = odo.toIntOrNull()?.let { if (miles) Math.round(it * 1.609344).toInt() else it }).let { n ->
                        if (n.odometerKm != p.odometerKm) n.copy(odometerAt = System.currentTimeMillis()) else n
                    })
            }) { Text(if (found) "Add to My car" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (found) "Not now" else "Cancel") } },
    )
}

/** The trips recorded with this car (matched by VIN), plus a way to add trips that were saved without one. */
@Composable
private fun CarTrips(vm: MainViewModel, car: CarProfile) {
    val all by vm.tripList.collectAsStateWithLifecycle(emptyList())
    val ai: dev.obdscan.ui.AiViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val mine = all.filter { it.vin == car.vin && it.endedAt != null }
    val unassigned = all.count { it.vin.isNullOrBlank() && it.endedAt != null }
    var showAll by rememberSaveable(car.vin) { mutableStateOf(false) }
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()) }

    run {
        Column {
            val km = mine.sumOf { it.distanceM ?: 0.0 }
            val secs = mine.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 1000 }
            Text(
                if (mine.isEmpty()) "None yet. Trips you record with this car connected (or selected) are saved here."
                else buildString {
                    append(if (mine.size == 1) "1 trip" else "${mine.size} trips")
                    append(" · %d h %02d min".format(secs / 3600, secs / 60 % 60))
                    if (km > 0) append(" · ${Units.distance(km)} GPS")
                },
                style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 2.dp, end = 10.dp))
            (if (showAll) mine else mine.take(3)).forEach { t ->
                val dur = ((t.endedAt ?: t.startedAt) - t.startedAt) / 1000
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fmt.format(java.util.Date(t.startedAt)), style = MaterialTheme.typography.bodyMedium)
                        Text("%d min %02d s".format(dur / 60, dur % 60) + (t.distanceM?.let { " · ${Units.distance(it)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall, color = TextDim)
                    }
                    IconButton(onClick = { ai.analyseTrip(t.id); vm.tab.value = dev.obdscan.ui.Tab.Ai }, enabled = t.sampleCount > 0) {
                        Icon(Icons.Filled.AutoAwesome, "Analyse with AI", tint = Orange)
                    }
                    IconButton(onClick = { vm.openTrip.value = t.id; vm.tab.value = dev.obdscan.ui.Tab.Dashboard },
                        enabled = t.locationCount > 1) { Icon(Icons.Filled.Map, "Play on map") }
                }
            }
            if (mine.size > 3) Text(if (showAll) "Show fewer" else "Show all ${mine.size}",
                Modifier.padding(top = 4.dp).clickable { showAll = !showAll }.padding(vertical = 6.dp),
                color = Orange, style = MaterialTheme.typography.labelLarge)
            if (unassigned > 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (unassigned == 1) "1 saved trip has no car" else "$unassigned saved trips have no car",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextDim)
                Text("Add to this car", Modifier.glass(CircleShape, tint = Orange).clickable { vm.claimUnassignedTrips(car.vin) }
                    .padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** A section inside the car card: divider, small heading, content. */
@Composable
private fun CarPart(title: String, content: @Composable () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 14.dp, end = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (title.startsWith("Trips")) Icons.Filled.Route else Icons.Filled.Build, null, Modifier.size(18.dp), tint = Orange)
        Spacer(Modifier.width(8.dp))
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Orange)
    }
    content()
}

/** Service items with what is due; "Done" records today and the current odometer. */
@Composable
private fun CarMaintenance(vm: MainViewModel, car: CarProfile, odoNow: Int?) {
    var editing by remember { mutableStateOf<MaintenanceItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val dayFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()) }
    // Most urgent first; items never recorded at the end.
    val order = listOf(MaintenanceDue.Level.Overdue, MaintenanceDue.Level.Soon, MaintenanceDue.Level.Ok, MaintenanceDue.Level.Unknown)
    val rows = car.maintenance.map { it to Maintenance.due(it, odoNow, now) }
        .sortedWith(compareBy({ order.indexOf(it.second.level) }, { minOf(it.second.kmLeft?.div(50) ?: Int.MAX_VALUE, it.second.daysLeft ?: Int.MAX_VALUE) }))
    val overdue = rows.count { it.second.level == MaintenanceDue.Level.Overdue }
    val soon = rows.count { it.second.level == MaintenanceDue.Level.Soon }
    Text(when {
            overdue > 0 -> "$overdue overdue" + if (soon > 0) ", $soon due soon" else ""
            soon > 0 -> "$soon due soon"
            rows.all { it.second.level == MaintenanceDue.Level.Unknown } -> "Tap Done after a service, or tap an item to enter when it was last done."
            else -> "Nothing due"
        },
        style = MaterialTheme.typography.bodySmall, color = if (overdue > 0) Bad else TextDim, modifier = Modifier.padding(top = 2.dp, end = 10.dp))
    rows.forEach { (item, due) ->
        val color = when (due.level) {
            MaintenanceDue.Level.Overdue -> Bad
            MaintenanceDue.Level.Soon -> Amber
            MaintenanceDue.Level.Ok -> Good
            MaintenanceDue.Level.Unknown -> TextDim.copy(alpha = 0.5f)
        }
        Row(Modifier.fillMaxWidth().clickable { editing = item }.padding(top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium)
                val status = listOfNotNull(
                    due.kmLeft?.let { if (it < 0) "overdue by ${Units.distance(-it * 1000.0, 0)}" else "in ${Units.distance(it * 1000.0, 0)}" },
                    due.daysLeft?.let { d -> if (d < 0) "overdue by ${span(-d)}" else "in ${span(d)}" },
                ).joinToString(" · ").ifBlank { if (item.lastDate == null && item.lastKm == null) "Not recorded" else "Set the odometer to track by distance" }
                val every = listOfNotNull(item.everyKm?.let { Units.distance(it * 1000.0, 0) }, item.everyMonths?.let { "$it months" })
                    .joinToString(" / ")
                Text(status, style = MaterialTheme.typography.labelMedium, color = if (due.level == MaintenanceDue.Level.Unknown) TextDim else color)
                Text("Every $every" + (item.lastDate?.let { " · last ${dayFmt.format(java.util.Date(it))}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall, color = TextDim)
            }
            Text("Done", Modifier.padding(end = 10.dp).glass(CircleShape, strong = true).clickable {
                vm.saveCar(car.copy(maintenance = car.maintenance.map {
                    if (it.id == item.id) it.copy(lastDate = System.currentTimeMillis(), lastKm = odoNow ?: it.lastKm) else it }))
                vm.message.value = "${item.name}: recorded as done today" + (odoNow?.let { " at ${Units.distance(it * 1000.0, 0)}" } ?: "")
            }.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
    Text("+ Add service item", Modifier.padding(top = 6.dp).clickable { adding = true }.padding(vertical = 6.dp),
        color = Orange, style = MaterialTheme.typography.labelLarge)

    val target = editing ?: if (adding) MaintenanceItem(name = "") else null
    if (target != null) MaintenanceDialog(target, isNew = adding, odoNow = odoNow,
        onDismiss = { editing = null; adding = false },
        onDelete = { vm.saveCar(car.copy(maintenance = car.maintenance.filterNot { it.id == target.id })); editing = null },
        onSave = { m ->
            vm.saveCar(car.copy(maintenance = if (adding) car.maintenance + m else car.maintenance.map { if (it.id == m.id) m else it }))
            editing = null; adding = false
        })
}

private fun span(days: Int): String = when {
    days >= 60 -> "${days / 30} months"
    days == 1 -> "1 day"
    else -> "$days days"
}

@Composable
private fun MaintenanceDialog(m: MaintenanceItem, isNew: Boolean, odoNow: Int?, onDismiss: () -> Unit, onDelete: () -> Unit,
                              onSave: (MaintenanceItem) -> Unit) {
    val miles = Units.imperial
    fun toUser(km: Int?) = km?.let { if (miles) Math.round(it / 1.609344).toString() else it.toString() }.orEmpty()
    fun fromUser(t: String) = t.toIntOrNull()?.let { if (miles) Math.round(it * 1.609344).toInt() else it }
    val unit = if (miles) "mi" else "km"
    val dayFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { isLenient = false } }
    var name by rememberSaveable { mutableStateOf(m.name) }
    var everyKm by rememberSaveable { mutableStateOf(toUser(m.everyKm)) }
    var months by rememberSaveable { mutableStateOf(m.everyMonths?.toString().orEmpty()) }
    var lastKm by rememberSaveable { mutableStateOf(toUser(m.lastKm)) }
    var lastDate by rememberSaveable { mutableStateOf(m.lastDate?.let { dayFmt.format(java.util.Date(it)) }.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val parsedDate = lastDate.trim().takeIf { it.isNotEmpty() }?.let { runCatching { dayFmt.parse(it)?.time }.getOrNull() }
    val dateBad = lastDate.isNotBlank() && parsedDate == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New service item" else m.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Interval – whichever comes first", style = MaterialTheme.typography.labelMedium, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(everyKm, { everyKm = it.filter(Char::isDigit).take(6) }, label = { Text("Every $unit") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(months, { months = it.filter(Char::isDigit).take(3) }, label = { Text("Every months") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                Text("Last done", style = MaterialTheme.typography.labelMedium, color = TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(lastDate, { lastDate = it.take(10) }, label = { Text("Date") }, placeholder = { Text("2026-05-31") },
                        isError = dateBad, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(lastKm, { lastKm = it.filter(Char::isDigit).take(7) }, label = { Text("At $unit") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                if (odoNow != null) Text("Now: about ${toUser(odoNow)} $unit", style = MaterialTheme.typography.labelSmall, color = TextDim)
                if (!isNew) TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                    Text(if (confirmDelete) "Tap again to delete" else "Delete item", color = Bad)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !dateBad && (everyKm.isNotBlank() || months.isNotBlank()), onClick = {
                onSave(m.copy(name = name.trim(), everyKm = fromUser(everyKm), everyMonths = months.toIntOrNull(),
                    lastKm = fromUser(lastKm), lastDate = parsedDate))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Enter a VIN, then check the details: adds a car (or selects it, if it's already saved). */
@Composable
fun AddCarFlow(vm: MainViewModel, onDismiss: () -> Unit, onAdded: (vin: String) -> Unit) {
    val all by vm.carList.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CarProfile?>(null) }
    val e = editing
    if (e == null) VinEntryDialog(onDismiss = onDismiss) { vin ->
        if (all.any { it.vin == vin }) { vm.selectCar(vin); onAdded(vin) }
        else editing = CarProfile.fromVin(VinDecoder.decode(vin))
    } else CarEditDialog(e, isNew = true, onDismiss = onDismiss, onDelete = {}, onSave = { vm.saveCar(it); onAdded(it.vin) })
}
