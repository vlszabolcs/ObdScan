package dev.obdscan.ui.screens

import androidx.compose.material3.LocalContentColor
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.Good
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.GlassCard
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.obd.ConnState
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.theme.Amber
import dev.obdscan.ui.theme.Orange
import java.util.Locale

/** Quiet section label – the glass panels carry the hierarchy, not big headings. */
@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 1.4.sp, modifier = Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.weight(0.42f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.58f), fontWeight = FontWeight.Medium)
    }
}

@Composable
fun HomeScreen(vm: MainViewModel, onConnect: () -> Unit, onConfigure: () -> Unit) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val car by vm.car.collectAsStateWithLifecycle()
    val adapterName by vm.adapterName.collectAsStateWithLifecycle()
    val battery by vm.battery.collectAsStateWithLifecycle()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = BottomBarSpace)) {
        Spacer(Modifier.height(8.dp))
        val connected = conn is ConnState.Connected
        GlassCard(tint = if (connected) Good else Orange) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
                        Icon(if (demo) Icons.Filled.DirectionsCar else Icons.Filled.Bluetooth, null)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (demo) "Demo car" else adapterName ?: "No adapter chosen", style = MaterialTheme.typography.titleLarge)
                        Text(if (demo) "Simulated CAN car" else "ELM327 adapter",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    when (val c = conn) {
                        is ConnState.Connected -> "Connected"
                        is ConnState.Connecting -> c.step
                        is ConnState.Failed -> c.message
                        ConnState.Disconnected -> "Not connected"
                    },
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 22.dp),
                )
                if (conn is ConnState.Connecting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp),
                    color = LocalContentColor.current, trackColor = LocalContentColor.current.copy(alpha = 0.13f))
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onConfigure) { Text("Configure", color = LocalContentColor.current) }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.height(46.dp).glass(CircleShape, strong = true)
                            .clickable(enabled = conn !is ConnState.Connecting) { if (connected) vm.disconnect() else onConnect() }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (connected) "Disconnect" else "Connect", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        (conn as? ConnState.Connected)?.let { c ->
            SectionTitle("Vehicle")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(Modifier.weight(1f), onClick = vm::refreshBattery) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Battery", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(battery?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                                style = MaterialTheme.typography.displaySmall)
                            Text(" V", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 6.dp))
                        }
                        Text("Tap to refresh", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                GlassCard(Modifier.weight(1f)) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Sensors", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.supportedPidCount.toString(), style = MaterialTheme.typography.displaySmall)
                        Text("supported PIDs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassCard {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    car?.takeIf { it.vin == c.vin }?.let { InfoRow("Car", it.title()) }
                    InfoRow("VIN", c.vin ?: "Not reported")
                    InfoRow("Protocol", c.protocol)
                    InfoRow("Adapter", c.elmVersion)
                }
            }
        }

        SectionTitle("How to connect")
        GlassCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("1. Plug the ELM327 adapter into the OBD-II port (usually under the dashboard, driver side).")
                Text("2. Turn the ignition ON (engine running is fine).")
                Text("3. Pair the adapter in Android Bluetooth settings – PIN is usually 1234 or 0000.")
                Text("4. In Settings → Connection choose Bluetooth, tap Change and pick the adapter, then tap Connect here.")
            }
        }
    }
}
