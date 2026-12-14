package dev.obdscan.ui.screens

import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.LocalContentColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.obdscan.ui.theme.Good
import dev.obdscan.ui.theme.Orange
import dev.obdscan.ui.theme.TextDim
import dev.obdscan.ui.theme.glass
import kotlinx.coroutines.launch

private data class Point(val icon: ImageVector, val title: String, val text: String)

private class IntroPage(val icon: ImageVector, val title: String, val lead: String, val points: List<Point> = emptyList())

private val PAGES = listOf(
    IntroPage(Icons.Filled.DirectionsCar, "Welcome to OBD Scan",
        "Read your car's live data and fault codes, record trips with GPS, keep track of maintenance – " +
            "and ask AI what it all means. This short guide shows how to connect and what each screen does."),
    IntroPage(Icons.Filled.ElectricalServices, "1 · Plug in the adapter",
        "You need an ELM327 OBD-II adapter (Bluetooth or Wi-Fi).", listOf(
            Point(Icons.Filled.Build, "Find the OBD-II socket", "Under the dashboard on the driver's side, near the pedals or behind a small cover."),
            Point(Icons.Filled.ElectricalServices, "Plug the adapter in", "Its light should come on."),
            Point(Icons.Filled.DirectionsCar, "Ignition ON", "Turn the key to ON or start the engine – the car only answers with the ignition on."),
        )),
    IntroPage(Icons.Filled.Bluetooth, "2 · Pair and connect",
        "Then tell the app which adapter to use.", listOf(
            Point(Icons.Filled.Bluetooth, "Bluetooth adapter", "Pair it in Android Bluetooth settings (PIN 1234 or 0000), then in Settings → Connection tap Change and pick it."),
            Point(Icons.Filled.Wifi, "Wi-Fi adapter", "Join its Wi-Fi network (e.g. \"OBDII\"), then choose Wi-Fi in Settings → Connection."),
            Point(Icons.Filled.TouchApp, "Connect", "Tap the status pill at the top right (\"Offline\") and press Connect. The first connect can take up to 15 s."),
            Point(Icons.Filled.DirectionsCar, "New car found", "The first time a car connects, the app reads its VIN and offers to add it to My car."),
        )),
    IntroPage(Icons.Filled.TouchApp, "3 · The tabs",
        "Along the top of the screen:", listOf(
            Point(Icons.Filled.AutoAwesome, "AI", "Ask about your car – on-phone model or a cloud model with your OpenRouter key. The car button attaches your car data."),
            Point(Icons.Filled.Timeline, "Live", "Real-time charts of the sensors you pick. Tap a chart for details, long-press and drag to reorder."),
            Point(Icons.Filled.Speed, "Gauges", "Dials and numbers – long-press to change size, long-press and drag to move. REC records a trip with GPS."),
            Point(Icons.Filled.Build, "Diag", "Fault codes, freeze frame, emission readiness and history. Clear codes after a repair."),
            Point(Icons.Filled.Settings, "Settings", "My car, connection, theme, units and background recording."),
        )),
    IntroPage(Icons.Filled.DirectionsCar, "4 · My car",
        "Each car has its own page in Settings → My car.", listOf(
            Point(Icons.Filled.DirectionsCar, "Car profile", "Make, model, engine and odometer – filled from the VIN, completed by you."),
            Point(Icons.Filled.Map, "Trips", "Every trip is saved with the car it was driven with. Replay it on the map or let AI analyse it."),
            Point(Icons.Filled.Build, "Maintenance", "Oil, filters, brakes, timing belt… see what is due by distance or time; tap Done after a service."),
        )),
)

/**
 * First-start introduction: setup steps and a tour of the tabs, ending with a choice between the
 * demo car and a real adapter. Reopened from Settings → Help.
 */
@Composable
fun OnboardingScreen(onDemo: () -> Unit, onAdapter: () -> Unit, onSkip: () -> Unit) {
    val pages = PAGES.size + 1           // + the "get started" page
    val pager = rememberPagerState { pages }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages - 1

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            if (!last) Text("Skip", Modifier.clip(CircleShape).clickable(onClick = onSkip).padding(horizontal = 14.dp, vertical = 8.dp),
                color = TextDim, style = MaterialTheme.typography.labelLarge)
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            if (i < PAGES.size) Page(PAGES[i]) else GetStarted(onDemo, onAdapter)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pages) { i ->
                    val on = i == pager.currentPage
                    val w by animateDpAsState(if (on) 22.dp else 7.dp, label = "dotW")
                    val c by animateColorAsState(if (on) Orange else LocalContentColor.current.copy(alpha = 0.35f), label = "dotC")
                    Box(Modifier.height(7.dp).width(w).background(c, CircleShape))
                }
            }
            if (!last) Text("Next", Modifier.glass(CircleShape, tint = Orange)
                .clickable { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
                .padding(horizontal = 28.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun Page(p: IntroPage) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.size(72.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
            Icon(p.icon, null, Modifier.size(34.dp), tint = Orange)
        }
        Text(p.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 22.dp))
        Text(p.lead, style = MaterialTheme.typography.bodyLarge, color = TextDim, modifier = Modifier.padding(top = 10.dp, bottom = 18.dp))
        p.points.forEach { pt ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).glass().padding(16.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(36.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
                    Icon(pt.icon, null, Modifier.size(18.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(pt.title, style = MaterialTheme.typography.titleSmall)
                    Text(pt.text, style = MaterialTheme.typography.bodyMedium, color = TextDim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun GetStarted(onDemo: () -> Unit, onAdapter: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center) {
        Text("Ready?", style = MaterialTheme.typography.headlineMedium)
        Text("Try everything with a simulated car first, or set up your own adapter. You can switch any time in Settings → Connection.",
            style = MaterialTheme.typography.bodyLarge, color = TextDim, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
        Choice(Icons.Filled.DirectionsCar, "Try the demo car", "No adapter needed – live data, faults and trips from a simulated car.",
            tint = Orange, onClick = onDemo)
        Spacer(Modifier.height(12.dp))
        Choice(Icons.Filled.Bluetooth, "Use my adapter", "Opens Settings → Connection to pick your Bluetooth or Wi-Fi adapter.",
            tint = Good, onClick = onAdapter)
    }
}

@Composable
private fun Choice(icon: ImageVector, title: String, text: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass(tint = tint).clickable(onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) { Icon(icon, null) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = TextDim.copy(alpha = 0.95f), modifier = Modifier.padding(top = 2.dp))
        }
    }
}
