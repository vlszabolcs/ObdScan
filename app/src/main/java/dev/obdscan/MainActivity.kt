package dev.obdscan

import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import dev.obdscan.ui.screens.OnboardingScreen
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.frosted
import dev.obdscan.ui.theme.GlassBackground
import dev.obdscan.ui.theme.TextDim
import dev.obdscan.ui.theme.Orange
import dev.obdscan.ui.theme.Good
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.Amber
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.obdscan.obd.ConnState
import dev.obdscan.ui.MainViewModel
import dev.obdscan.ui.Tab
import dev.obdscan.ui.screens.AiScreen
import dev.obdscan.ui.screens.DashboardScreen
import dev.obdscan.ui.screens.DiagnosticsScreen
import dev.obdscan.ui.screens.HomeScreen
import dev.obdscan.ui.screens.LiveScreen
import dev.obdscan.ui.screens.SettingsScreen
import dev.obdscan.ui.theme.ObdTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openTabFrom(intent)
        setContent {
            val vm: MainViewModel = viewModel()
            val theme by vm.theme.collectAsStateWithLifecycle()
            ObdTheme(dark = when (theme) { "light" -> false; "dark" -> true; else -> null }) { AppRoot(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTabFrom(intent)
    }

    /** Notifications (e.g. the trip recording one) open a specific tab. */
    private fun openTabFrom(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_TAB) ?: return
        Tab.entries.firstOrNull { it.id == id }?.let { (application as ObdApp).controller.tab.value = it }
    }

    companion object {
        const val EXTRA_TAB = "tab"
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val tab by vm.tab.collectAsStateWithLifecycle()   // shared with MCP navigate_app
    val confirm by vm.confirm.collectAsStateWithLifecycle()
    // A car connected for the first time: ask to add it to My car.
    val newCar by vm.newCar.collectAsStateWithLifecycle()
    newCar?.let { found ->
        androidx.compose.runtime.key(found.vin) {
            dev.obdscan.ui.screens.CarEditDialog(found, isNew = true, found = true,
                onDismiss = vm::dismissNewCar, onDelete = {}, onSave = vm::addNewCar)
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val fullscreen by vm.fullscreen.collectAsStateWithLifecycle()
    val connectionType by vm.connectionType.collectAsStateWithLifecycle()
    val keepScreenOn by vm.keepScreenOn.collectAsStateWithLifecycle()

    // Settings → "Keep screen on when reading live data": Live, Gauges (incl. trip player) and while a trip records.
    val view = LocalView.current
    val tripActive by vm.trips.activeTripId.collectAsStateWithLifecycle()
    val screenOn = keepScreenOn && (tab == Tab.Live || tab == Tab.Dashboard || tripActive != null)
    DisposableEffect(screenOn) {
        view.keepScreenOn = screenOn
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.message.value = null }
    }

    // Android 12+ needs the runtime BLUETOOTH_CONNECT permission; older versions get it at install.
    var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterGrant?.invoke() else vm.message.value = "Bluetooth permission is needed to talk to the adapter"
        afterGrant = null
    }
    val ensureBtPermission: (() -> Unit) -> Unit = { onGranted ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            afterGrant = onGranted
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else onGranted()
    }
    // Bluetooth needs the runtime permission; demo and Wi-Fi don't.
    val onConnect: () -> Unit = { if (demo || connectionType == "wifi") vm.connect() else ensureBtPermission { vm.connect() } }

    // An AI client asked for something destructive (e.g. clearing codes): the person decides.
    confirm?.let { req ->
        AlertDialog(
            onDismissRequest = { vm.answerConfirm(false) },
            title = { Text(req.title) },
            text = { Text(req.text) },
            confirmButton = { TextButton(onClick = { vm.answerConfirm(true) }) { Text("ALLOW") } },
            dismissButton = { TextButton(onClick = { vm.answerConfirm(false) }) { Text("DENY") } },
        )
    }

    val onboarding by vm.showOnboarding.collectAsStateWithLifecycle()
    var showConnection by remember { mutableStateOf(false) }
    if (onboarding) {
        GlassBackground {
            OnboardingScreen(
                onDemo = { vm.setDemoMode(true); vm.finishOnboarding(); vm.tab.value = Tab.Ai; vm.connect() },
                onAdapter = { vm.setDemoMode(false); vm.finishOnboarding(); vm.tab.value = Tab.Settings },
                onSkip = vm::finishOnboarding,
            )
        }
        return
    }
    if (showConnection) ConnectionSheet(vm, onConnect, onConfigure = { showConnection = false; vm.tab.value = Tab.Settings },
        onDismiss = { showConnection = false })

    GlassBackground(
        overlay = {
            if (!fullscreen) {
                // Tab bar floats at the top, just under the status bar.
                GlassTabBar(tab, onSelect = { vm.tab.value = it },
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp))
                Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.End) {
                    SnackbarHost(snackbar)
                    if (tab != Tab.Ai && tab != Tab.Settings && conn !is ConnState.Connected && conn !is ConnState.Connecting) {
                        GlassPillButton("Connect", Icons.Filled.DirectionsCar, onConnect, Modifier.padding(end = 20.dp), tint = Orange)
                    }
                }
            } else SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            // Room for the floating tab bar (8 dp gap + 66 dp bar), then the screen title.
            // The AI tab has no title: its model selector sits in the title row instead.
            if (!fullscreen && tab != Tab.Ai) Header(vm, tab.title, conn, Modifier.statusBarsPadding().padding(top = 74.dp)) { showConnection = true }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.Live -> LiveScreen(vm)
                    Tab.Dashboard -> DashboardScreen(vm)
                    Tab.Diagnostics -> DiagnosticsScreen(vm)
                    Tab.Ai -> AiScreen(viewModel(), Modifier.statusBarsPadding().padding(top = 74.dp)) {
                        dev.obdscan.ui.screens.RecordButton(vm, conn)
                        StatusPill(conn) { showConnection = true }
                    }
                    Tab.Settings -> SettingsScreen(vm, ensureBtPermission)
                }
            }
        }
    }
}

/** Large, light title with a small glass status pill – no bar behind it. */
@Composable
private fun Header(vm: MainViewModel, title: String, conn: ConnState, modifier: Modifier = Modifier, onStatus: () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, maxLines = 1)
        dev.obdscan.ui.screens.RecordButton(vm, conn)
        StatusPill(conn, onStatus)
    }
}

/** Small glass pill with the adapter connection state; tap opens the connection sheet. */
@Composable
fun StatusPill(conn: ConnState, onStatus: () -> Unit) {
    run {
        val (label, color) = when (conn) {
            is ConnState.Connected -> "Online" to Good
            is ConnState.Connecting -> "Connecting" to Amber
            is ConnState.Failed -> "Offline" to Bad
            ConnState.Disconnected -> "Offline" to TextDim
        }
        // Tap: connection & vehicle sheet (what used to be the Home tab).
        Row(Modifier.glass(CircleShape).clickable(onClick = onStatus).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // Same size as the REC button next to it: dot + one short word.
            Box(Modifier.size(9.dp).background(color, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Floating frosted capsule. A brighter glass "droplet" slides under the selected tab with a
 * springy motion – the liquid part of liquid glass.
 */
@Composable
private fun GlassTabBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val tabs = Tab.entries
    BoxWithConstraints(modifier.fillMaxWidth().height(66.dp).frosted(CircleShape)) {
        val itemW = maxWidth / tabs.size
        val x by animateDpAsState(itemW * tabs.indexOf(selected),
            spring(dampingRatio = 0.62f, stiffness = 380f), label = "droplet")
        Box(Modifier.offset(x = x).width(itemW).fillMaxHeight().padding(5.dp).glass(CircleShape, strong = true))
        Row(Modifier.fillMaxSize()) {
            tabs.forEach { t ->
                val on = t == selected
                val tint by animateColorAsState(if (on) Orange else TextDim, label = "tabTint")
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(t.icon, t.title, tint = tint, modifier = Modifier.size(22.dp))
                    Text(t.short, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
fun GlassPillButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color? = null) {
    Row(
        modifier.height(54.dp).frosted(CircleShape, tint).clickable(onClick = onClick).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = LocalContentColor.current)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = LocalContentColor.current)
    }
}

/** Connection and vehicle details, opened from the status pill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionSheet(vm: MainViewModel, onConnect: () -> Unit, onConfigure: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Connection", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        HomeScreen(vm, onConnect = onConnect, onConfigure = onConfigure)
    }
}
