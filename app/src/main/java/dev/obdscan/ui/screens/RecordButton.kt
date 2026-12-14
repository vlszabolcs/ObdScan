package dev.obdscan.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.data.Background
import dev.obdscan.data.Units
import dev.obdscan.data.GnssTracker
import dev.obdscan.obd.ConnState
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.glass
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Trip recording, next to the connection pill: hidden while offline, a REC button when connected,
 * and a red timer while a trip records (tap to stop). Stays visible while recording even if the
 * link drops, so the trip can always be stopped.
 */
@Composable
fun RecordButton(vm: MainViewModel, conn: ConnState) {
    val context = LocalContext.current
    val activeTrip by vm.trips.activeTripId.collectAsStateWithLifecycle()
    val stats by vm.trips.stats.collectAsStateWithLifecycle()
    val gpsWanted by vm.gpsInTrips.collectAsStateWithLifecycle()
    val gpsActive by vm.trips.gpsActive.collectAsStateWithLifecycle()
    val gnss by vm.trips.gnss.status.collectAsStateWithLifecycle()

    // Ask for location only when a trip with GPS starts; record anyway if the answer is no.
    // Also the notification permission: without it the trip still records, but the STOP / status notification is hidden.
    var askBattery by remember { mutableStateOf(false) }
    val beginTrip = {
        vm.startTrip()
        // Ask once per app run: a navigation app in front + screen off is exactly when Android trims background apps.
        if (!Background.isUnrestricted(context) && !vm.batteryAsked) { vm.batteryAsked = true; askBattery = true }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { beginTrip() }
    val startTrip = {
        val needed = buildList {
            if (gpsWanted && !vm.trips.gnss.hasPermission()) {
                add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) permissions.launch(needed.toTypedArray()) else beginTrip()
    }
    if (askBattery) AlertDialog(
        onDismissRequest = { askBattery = false },
        title = { Text("Keep recording in the background?") },
        text = { Text("While you drive with a navigation app in front, Android may pause or close OBD Scan to save " +
            "battery, which cuts the trip short. Allow it to run in the background without restrictions." +
            if (Background.isSamsung) "\n\nOn Samsung also check Settings → Battery → Background usage limits: " +
                "OBD Scan must not be in \"Sleeping\" or \"Deep sleeping\" apps." else "") },
        confirmButton = { TextButton(onClick = { askBattery = false; Background.requestUnrestricted(context) }) { Text("ALLOW") } },
        dismissButton = { TextButton(onClick = { askBattery = false }) { Text("NOT NOW") } },
    )

    val recording = activeTrip != null
    AnimatedVisibility(recording || conn is ConnState.Connected, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
        if (recording) {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
            val secs = ((now - (stats?.startedAt ?: now)) / 1000).coerceAtLeast(0)
            val time = if (secs >= 3600) String.format(Locale.US, "%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                else String.format(Locale.US, "%d:%02d", secs / 60, secs % 60)
            Row(Modifier.padding(end = 8.dp).glass(CircleShape, tint = Bad).clickable { vm.stopTrip() }
                .semantics { contentDescription = "Stop trip recording, $time recorded. ${gpsLine(gpsActive, gnss)}" }
                .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(7.dp))
                Text(time, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                if (gpsActive) Icon(Icons.Filled.SatelliteAlt, null, Modifier.padding(start = 5.dp).size(14.dp),
                    tint = if (gnss is GnssTracker.Status.Fixed) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Row(Modifier.padding(end = 8.dp).glass(CircleShape).clickable(onClick = startTrip)
                .semantics { contentDescription = "Record a trip" }
                .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(Bad, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text("REC", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun gpsLine(active: Boolean, s: GnssTracker.Status): String = when {
    !active -> "GPS off for this trip"
    s is GnssTracker.Status.Fixed -> s.fix.let { f ->
        "GPS fix" + (f.satsUsed?.let { u -> " · $u/${f.satsVisible ?: "?"} satellites" } ?: "") +
            (f.accuracy?.let { String.format(Locale.US, " · ±%.0f m", it) } ?: "") +
            (f.speed?.let { " · " + Units.speed(it.toDouble()) } ?: "")
    }
    s is GnssTracker.Status.Searching -> "Searching for satellites… (${s.satsVisible} visible)"
    else -> "GPS unavailable"
}
