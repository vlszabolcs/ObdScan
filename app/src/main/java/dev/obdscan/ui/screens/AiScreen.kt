package dev.obdscan.ui.screens

import androidx.compose.material3.LocalContentColor
import dev.obdscan.ai.CloudLlm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Cloud
import dev.obdscan.ai.ChatSummary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.History
import androidx.compose.foundation.layout.imePadding
import dev.obdscan.ui.theme.frosted
import dev.obdscan.ui.theme.TextDim
import dev.obdscan.ui.theme.Orange
import dev.obdscan.ui.theme.Amber
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.foundation.layout.PaddingValues
import dev.obdscan.ui.theme.glass
import dev.obdscan.ui.theme.BottomBarSpace
import dev.obdscan.ui.theme.GlassCard
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.obdscan.ai.LocalLlm
import dev.obdscan.ui.AiViewModel
import dev.obdscan.ui.ChatMsg
import dev.obdscan.ui.theme.Bad
import dev.obdscan.ui.theme.Good

/** The AI tab is the local chat; model and MCP server settings live in its settings sheet. */
@Composable
fun AiScreen(ai: AiViewModel, modifier: Modifier = Modifier, statusPill: @Composable () -> Unit = {}) =
    LocalSection(ai, modifier, statusPill)

// =====================================================================================
// MCP server: lets Claude / Gemini / ChatGPT read the car and drive the app
// =====================================================================================

@Composable
private fun McpSection(ai: AiViewModel) {
    val status by ai.mcpStatus.collectAsStateWithLifecycle()
    val log by ai.mcpLog.collectAsStateWithLifecycle()
    val token by ai.token.collectAsStateWithLifecycle()
    var showToken by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ai.setServer(true) }

    val url = status.urls.firstOrNull() ?: "http://<phone-ip>:${status.port}/mcp"

    LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("MCP server", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(if (status.running) "Running – AI clients can connect" else "Stopped",
                                color = if (status.running) Good else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = status.running, onCheckedChange = { on ->
                            if (on && Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else ai.setServer(on)
                        })
                    }
                    status.error?.let { Text(it, color = Bad, modifier = Modifier.padding(top = 6.dp)) }
                    Text("Exposes 15 tools: status, connect, full diagnostic scan, live data, history, dashboard PIDs, " +
                        "screen navigation, trip recording & export, fault history and clearing codes (needs your approval here).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        if (status.running) item {
            SectionTitle("Endpoint")
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    if (status.urls.isEmpty()) Text("No network address – connect the phone to Wi-Fi or a VPN.")
                    status.urls.forEach { u ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(u, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                            IconButton(onClick = { clipboard.setText(AnnotatedString(u)) }) { Icon(Icons.Filled.ContentCopy, "Copy") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Token: " + if (showToken) token else "•".repeat(12), Modifier.weight(1f),
                            fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show token")
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString(token)) }) { Icon(Icons.Filled.ContentCopy, "Copy token") }
                    }
                    TextButton(onClick = ai::regenerateToken) { Text("NEW TOKEN (disconnects old clients)") }
                }
            }
        }

        item {
            SectionTitle("Connect your AI")
            SetupCard("Claude Code (same Wi-Fi)",
                "claude mcp add --transport http obdscan $url \\\n  --header \"Authorization: Bearer $token\"") {
                clipboard.setText(AnnotatedString(it))
            }
            SetupCard("Gemini CLI – ~/.gemini/settings.json",
                "\"mcpServers\": {\n  \"obdscan\": {\n    \"httpUrl\": \"$url\",\n    \"headers\": { \"Authorization\": \"Bearer $token\" }\n  }\n}") {
                clipboard.setText(AnnotatedString(it))
            }
            SetupCard("Claude.ai / Claude Desktop connector, ChatGPT developer mode",
                "These run in the cloud, so they need a public HTTPS address:\n" +
                    "1. Expose port ${status.port} with Tailscale Funnel, Cloudflare Tunnel or ngrok\n" +
                    "2. Add a custom connector with the URL\n   https://<your-tunnel>/mcp?key=$token") {
                clipboard.setText(AnnotatedString("https://<your-tunnel>/mcp?key=$token"))
            }
            Text("Only share the token with clients you trust – anyone with it can read your car data while the server runs.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        item { SectionTitle("Activity") }
        if (log.isEmpty()) item { Text("No requests yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(log.take(40)) { line ->
            Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SetupCard(title: String, snippet: String, onCopy: (String) -> Unit) {
    GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                IconButton(onClick = { onCopy(snippet) }) { Icon(Icons.Filled.ContentCopy, "Copy") }
            }
            SelectionContainer {
                Text(snippet, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(6.dp)).padding(8.dp))
            }
        }
    }
}

// =====================================================================================
// Local AI: Gemma running on the phone via LiteRT-LM. Chat first; model management in a sheet.
// =====================================================================================

private data class Suggestion(val title: String, val subtitle: String, val prompt: String, val icon: ImageVector)

private val SUGGESTIONS = listOf(
    Suggestion("Diagnose my car", "Causes, next checks, safe to drive?",
        "Analyse this vehicle data: summary, most likely causes ranked, checks to do next, and whether it is safe to drive.",
        Icons.Filled.Build),
    Suggestion("Explain fault codes", "In plain words",
        "Explain each fault code in simple words.", Icons.Filled.Warning),
    Suggestion("Check live data", "Are my readings normal?",
        "Look at the live sensor readings. Which values are normal, which are unusual, and why?", Icons.Filled.Speed),
    Suggestion("Fuel economy tips", "From how the engine runs",
        "Based on this data, how could I improve fuel economy?", Icons.Filled.LocalGasStation),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalSection(ai: AiViewModel, modifier: Modifier, statusPill: @Composable () -> Unit) {
    val state by ai.llmState.collectAsStateWithLifecycle()
    val models by ai.models.collectAsStateWithLifecycle()
    val messages by ai.messages.collectAsStateWithLifecycle()
    val generating by ai.generating.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val pendingPhotos by ai.pendingImages.collectAsStateWithLifecycle()
    var attachData by rememberSaveable { mutableStateOf(true) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showCar by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val backend by ai.backend.collectAsStateWithLifecycle()
    val hasKey by ai.hasCloudKey.collectAsStateWithLifecycle()
    val cloudModel by ai.cloudModel.collectAsStateWithLifecycle()
    val cloud = backend == "cloud"
    val ready = if (cloud) hasKey else state is LocalLlm.State.Ready
    var settingsPage by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1)
    }

    Column(Modifier.fillMaxSize()) {
        // Title row: model selector (opens AI settings) + history + new chat, adapter status on the right.
        Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // Left group takes the free width; inside it the model pill gives way first, so REC and the
            // status pill always fit on one line at the right edge.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).widthIn(max = 230.dp).glass(CircleShape).clickable { showSettings = true }
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val (dot, label) = if (cloud) (if (hasKey) Good else Amber) to cloudModel.substringAfter('/')
                else when (val st = state) {
                    is LocalLlm.State.Ready -> Good to st.model.substringBeforeLast('.')
                    is LocalLlm.State.Loading -> Amber to "Loading…"
                    is LocalLlm.State.Error -> Bad to "Model error"
                    LocalLlm.State.Idle -> TextDim to "No model loaded"
                    LocalLlm.State.NoModel -> TextDim to "No model"
                }
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Filled.ExpandMore, "Model settings", Modifier.size(18.dp).padding(start = 2.dp))
            }
            IconButton(onClick = { showHistory = true }, Modifier.size(40.dp)) { Icon(Icons.Filled.History, "Chat history") }
            if (messages.isNotEmpty()) IconButton(onClick = ai::newChat, Modifier.size(40.dp)) { Icon(Icons.Filled.EditNote, "New chat") }
            }
            statusPill()
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                messages.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(messages) { Message(it, ai.images::file) }
                    // An old chat can be read without a model; continuing it needs one.
                    if (!ready) item {
                        Text(if (state is LocalLlm.State.Loading) "Loading model…" else "Load a model to continue this chat",
                            Modifier.fillMaxWidth().glass(CircleShape).clickable { showSettings = true }.padding(12.dp),
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                    }
                }
                !ready && cloud -> CloudNotReady { settingsPage = 1; showSettings = true }
                !ready -> NotReady(state, hasModels = models.isNotEmpty(),
                    onSetup = { showSettings = true },
                    onLoad = { models.firstOrNull()?.let(ai::load) })
                else -> Welcome(enabled = !generating) { ai.send(it, withFreshData = true) }
            }
        }

        if (ready) Composer(
            input = input, onInput = { input = it }, attachData = attachData, onAttach = { showCar = true },
            generating = generating, onStop = ai::stop,
            photos = pendingPhotos, photoFile = ai.images::file, onPhoto = ai::addImage, onRemovePhoto = ai::removePendingImage,
            onSend = { if (ai.send(input.trim(), withFreshData = attachData, photos = pendingPhotos)) input = "" },
        ) else Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }

    if (showSettings) LocalModelSheet(ai, initialPage = if (cloud) 1 else settingsPage, onDismiss = { showSettings = false; settingsPage = 0 })
    if (showHistory) ChatHistorySheet(ai, onDismiss = { showHistory = false })
    if (showCar) CarSheet(attachData, onAttach = { attachData = it }, onDismiss = { showCar = false })
}

/** The composer's car button: car profiles (VIN-based or typed in) and the car-data switch. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CarSheet(attachData: Boolean, onAttach: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val vm: dev.obdscan.ui.MainViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("My car", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).glass(RoundedCornerShape(20.dp))
                .clickable { onAttach(!attachData) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Send car data with questions", style = MaterialTheme.typography.titleSmall)
                    Text("Car profile, fault codes, freeze frame and live values", style = MaterialTheme.typography.bodySmall, color = TextDim)
                }
                Switch(attachData, onAttach)
            }
            MyCarSection(vm, showTitle = false)
        }
    }
}

@Composable
private fun NotReady(state: LocalLlm.State, hasModels: Boolean, onSetup: () -> Unit, onLoad: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
            if (state is LocalLlm.State.Loading) CircularProgressIndicator(Modifier.size(36.dp), color = LocalContentColor.current, strokeWidth = 3.dp)
            else Icon(Icons.Filled.AutoAwesome, null, Modifier.size(38.dp))
        }
        Text(if (state is LocalLlm.State.Loading) "Loading model…" else "Local AI",
            style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp))
        Text(
            when (state) {
                is LocalLlm.State.Error -> state.message
                is LocalLlm.State.Loading -> "${state.model} – this takes a few seconds."
                else -> "Ask about your car with a model that runs entirely on this phone. Nothing leaves the device."
            },
            style = MaterialTheme.typography.bodyMedium, color = if (state is LocalLlm.State.Error) Bad else TextDim,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
        )
        if (state !is LocalLlm.State.Loading) Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasModels) Text("Load model", Modifier.glass(CircleShape, tint = Orange).clickable(onClick = onLoad)
                .padding(horizontal = 22.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
            Text(if (hasModels) "Models" else "Set up a model", Modifier.glass(CircleShape, strong = true).clickable(onClick = onSetup)
                .padding(horizontal = 22.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun Welcome(enabled: Boolean, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.Bottom) {
        Spacer(Modifier.height(24.dp))
        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(30.dp), tint = Orange)
        Text("How can I help\nwith your car?", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
        SUGGESTIONS.chunked(2).forEach { row ->
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { sg ->
                    GlassCard(Modifier.weight(1f), onClick = { if (enabled) onPick(sg.prompt) }) {
                        Column(Modifier.padding(14.dp)) {
                            Icon(sg.icon, null, Modifier.size(20.dp), tint = Orange)
                            Text(sg.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                            Text(sg.subtitle, style = MaterialTheme.typography.bodySmall, color = TextDim)
                        }
                    }
                }
            }
        }
        Text("Tip: read faults on Diagnostics and open Live Data first – the model then gets real numbers.",
            style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
    }
}

/** User: tinted glass bubble on the right. Assistant: plain text with a small mark – easier to read long answers. */
@Composable
private fun Message(m: ChatMsg, photoFile: (String) -> java.io.File) {
    if (m.fromUser) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (m.images.isNotEmpty()) MessagePhotos(m.images, photoFile)
            if (m.attachedData) Row(Modifier.padding(bottom = 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AttachFile, null, Modifier.size(13.dp), tint = TextDim)
                Text(m.dataLabel ?: "Car data", style = MaterialTheme.typography.labelSmall, color = TextDim)
            }
            Box(Modifier.widthIn(max = 300.dp)
                .glass(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp), tint = Orange)
                .padding(horizontal = 16.dp, vertical = 11.dp)) {
                SelectionContainer { Text(m.text) }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.size(28.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(15.dp), tint = Orange)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(top = 3.dp)) {
                if (m.text.isEmpty() && m.streaming) TypingDots()
                else SelectionContainer {
                    Text(m.text.replace("**", ""), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp))
                }
                if (m.streaming && m.text.isNotEmpty()) TypingDots(Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun TypingDots(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "typing")
    Row(modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(7.dp).background(LocalContentColor.current.copy(alpha = a), CircleShape))
        }
    }
}

@Composable
private fun Composer(
    input: String, onInput: (String) -> Unit, attachData: Boolean, onAttach: () -> Unit,
    generating: Boolean, onStop: () -> Unit, onSend: () -> Unit,
    photos: List<String>, photoFile: (String) -> java.io.File, onPhoto: (android.net.Uri, java.io.File?) -> Unit,
    onRemovePhoto: (String) -> Unit,
) {
    // Sits at the bottom edge, above the gesture bar (the tab bar is at the top) and the keyboard.
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp).navigationBarsPadding().imePadding()
        // Clear glass capsule only – no blurred, tinted backdrop panel behind it.
        .glass(RoundedCornerShape(30.dp), strong = true).padding(6.dp)) {
    if (photos.isNotEmpty()) PendingPhotos(photos, photoFile, onRemovePhoto)
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Car button: opens "My car" (profiles + whether car data goes with questions). Orange = data attached.
        Box(Modifier.size(44.dp).clip(CircleShape)
            .then(if (attachData) Modifier.glass(CircleShape, tint = Orange) else Modifier)
            .clickable(onClick = onAttach), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.DirectionsCar, "My car and car data",
                tint = if (attachData) LocalContentColor.current else TextDim, modifier = Modifier.size(20.dp))
        }
        PhotoButton(enabled = !generating, onPicked = onPhoto)
        TextField(input, onInput, Modifier.weight(1f),
            placeholder = { Text(if (photos.isEmpty()) "Ask about your car…" else "Ask about the photo…", maxLines = 1) }, maxLines = 5,
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Orange))
        val canSend = input.isNotBlank() || photos.isNotEmpty()
        Box(Modifier.size(44.dp).clip(CircleShape)
            .background(if (generating || canSend) Orange else LocalContentColor.current.copy(alpha = 0.12f))
            .clickable(enabled = generating || canSend) { if (generating) onStop() else onSend() },
            contentAlignment = Alignment.Center) {
            Icon(if (generating) Icons.Filled.Stop else Icons.Filled.ArrowUpward, if (generating) "Stop" else "Send",
                tint = if (generating || canSend) Color(0xFF1A0E05) else TextDim)
        }
    }
    }
}

/** Everything about the model lives here, out of the way of the chat. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalModelSheet(ai: AiViewModel, initialPage: Int = 0, onDismiss: () -> Unit) {
    val state by ai.llmState.collectAsStateWithLifecycle()
    val models by ai.models.collectAsStateWithLifecycle()
    val gpu by ai.useGpu.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(ai::importModel) }
    val loaded = (state as? LocalLlm.State.Ready)?.model

    var page by rememberSaveable { mutableIntStateOf(initialPage) }
    val backend by ai.backend.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("AI settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).glass(CircleShape).padding(4.dp)) {
            listOf("Local model", "Cloud", "MCP server").forEachIndexed { i, label ->
                val on = page == i
                Text(label,
                    Modifier.weight(1f).then(if (on) Modifier.glass(CircleShape, strong = true) else Modifier.clip(CircleShape))
                        .clickable {
                            page = i
                            // Local model / Cloud also decide which model answers in the chat; MCP doesn't.
                            if (i == 0) ai.setBackend("local") else if (i == 1) ai.setBackend("cloud")
                        }.padding(vertical = 9.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall,
                    color = if (on) LocalContentColor.current else TextDim)
            }
        }
        if (page == 2) { McpSection(ai); return@ModalBottomSheet }
        if (page == 1) { CloudSettings(ai); return@ModalBottomSheet }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text(
                when (val st = state) {
                    is LocalLlm.State.Ready -> "Ready on ${st.backend} · loaded in ${"%.1f".format(st.loadMs / 1000.0)} s · " +
                        if (st.vision) "sees photos 📷" else "text only"
                    is LocalLlm.State.Loading -> "Loading ${st.model}…"
                    is LocalLlm.State.Error -> st.message
                    LocalLlm.State.Idle -> "Pick a model to load"
                    LocalLlm.State.NoModel -> "No model installed yet"
                },
                style = MaterialTheme.typography.bodySmall, color = if (state is LocalLlm.State.Error) Bad else TextDim,
            )
            if (state is LocalLlm.State.Loading || busy != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp), color = Orange)
                busy?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 4.dp)) }
            }

            SectionTitle("Models")
            if (models.isEmpty()) Text("None yet – import a .litertlm file below.", color = TextDim,
                style = MaterialTheme.typography.bodyMedium)
            models.forEach { f ->
                val isLoaded = f.name == loaded
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    .glass(RoundedCornerShape(20.dp), tint = if (isLoaded) Good else null)
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name.substringBeforeLast('.'), style = MaterialTheme.typography.titleSmall)
                        Text("%.2f GB".format(f.length() / 1e9) + if (isLoaded) " · loaded" else "",
                            style = MaterialTheme.typography.bodySmall, color = TextDim)
                    }
                    if (isLoaded) TextButton(onClick = ai::unload) { Text("Unload") }
                    else TextButton(onClick = { ai.load(f) }, enabled = state !is LocalLlm.State.Loading) { Text("Load") }
                    IconButton(onClick = { ai.deleteModel(f) }, enabled = !isLoaded) { Icon(Icons.Filled.DeleteOutline, "Delete model") }
                }
            }

            SectionTitle("Run on")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = !gpu, onClick = { ai.setUseGpu(false) }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("CPU") }
                SegmentedButton(selected = gpu, onClick = { ai.setUseGpu(true) }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("GPU") }
            }
            Text("GPU is much faster on recent phones. Takes effect the next time a model loads.",
                style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 6.dp))

            SectionTitle("Add a model")
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), strong = true).clickable(enabled = busy == null) {
                picker.launch(arrayOf("*/*"))
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Import .litertlm file", style = MaterialTheme.typography.titleSmall)
                    Text("Recommended: gemma-4-E2B-it.litertlm (2.6 GB) from huggingface.co/litert-community",
                        style = MaterialTheme.typography.bodySmall, color = TextDim)
                }
            }
        }
    }
}

/** Saved chats, newest first, grouped by day. Tap to reopen; ⋮ to rename or delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatHistorySheet(ai: AiViewModel, onDismiss: () -> Unit) {
    val chats by ai.chats.collectAsStateWithLifecycle()
    val current by ai.currentChatId.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ChatSummary?>(null) }
    var deleting by remember { mutableStateOf<ChatSummary?>(null) }
    val shown = chats.filter { query.isBlank() || it.title.contains(query.trim(), true) || it.preview.contains(query.trim(), true) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chats", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Row(Modifier.glass(CircleShape, tint = Orange).clickable { ai.newChat(); onDismiss() }
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.EditNote, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New chat", style = MaterialTheme.typography.labelLarge)
            }
        }
        if (chats.isNotEmpty()) TextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
            .glass(RoundedCornerShape(20.dp)), placeholder = { Text("Search chats") }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Orange))

        if (shown.isEmpty()) Text(if (chats.isEmpty()) "No chats yet. Your conversations are saved here automatically – only on this phone."
            else "No chat matches \"$query\".", color = TextDim, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))

        LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
            shown.groupBy { dayLabel(it.updatedAt) }.forEach { (day, list) ->
                item(key = "h_$day") { SectionTitle(day) }
                items(list, key = { it.id }) { chat ->
                    val isCurrent = chat.id == current
                    var menu by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        .glass(RoundedCornerShape(20.dp), tint = if (isCurrent) Orange else null)
                        .clickable { ai.openChat(chat.id); onDismiss() }
                        .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(chat.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (chat.preview.isNotEmpty()) Text(chat.preview, style = MaterialTheme.typography.bodySmall, color = TextDim,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                            Text(timeLabel(chat.updatedAt) + " · ${chat.count} messages", style = MaterialTheme.typography.labelSmall,
                                color = TextDim, modifier = Modifier.padding(top = 4.dp))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Chat options") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                    onClick = { menu = false; renaming = chat })
                                DropdownMenuItem(text = { Text("Delete", color = Bad) }, leadingIcon = { Icon(Icons.Filled.DeleteOutline, null, tint = Bad) },
                                    onClick = { menu = false; deleting = chat })
                            }
                        }
                    }
                }
            }
        }
    }

    renaming?.let { chat ->
        var title by remember(chat.id) { mutableStateOf(chat.title) }
        AlertDialog(onDismissRequest = { renaming = null },
            title = { Text("Rename chat") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { ai.renameChat(chat.id, title); renaming = null }, enabled = title.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
    deleting?.let { chat ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Delete chat?") },
            text = { Text("\"${chat.title}\" will be removed from this phone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { ai.deleteChat(chat.id); deleting = null }) { Text("Delete", color = Bad) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

private fun dayLabel(t: Long): String {
    val cal = java.util.Calendar.getInstance()
    fun dayStart(offset: Int) = (cal.clone() as java.util.Calendar).apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        add(java.util.Calendar.DAY_OF_YEAR, -offset)
    }.timeInMillis
    return when {
        t >= dayStart(0) -> "Today"
        t >= dayStart(1) -> "Yesterday"
        t >= dayStart(7) -> "Previous 7 days"
        else -> java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(t))
    }
}

private fun timeLabel(t: Long): String =
    java.text.SimpleDateFormat(if (System.currentTimeMillis() - t < 86_400_000L) "HH:mm" else "MMM d, HH:mm",
        java.util.Locale.getDefault()).format(java.util.Date(t))

@Composable
private fun CloudNotReady(onSetup: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).glass(CircleShape, strong = true), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Cloud, null, Modifier.size(38.dp))
        }
        Text("Cloud AI", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp))
        Text("Chat with Claude, Gemini, GPT and more through OpenRouter, using your own API key.",
            style = MaterialTheme.typography.bodyMedium, color = TextDim, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp))
        Text("Add API key", Modifier.padding(top = 24.dp).glass(CircleShape, tint = Orange).clickable(onClick = onSetup)
            .padding(horizontal = 22.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
    }
}

/** OpenRouter key and model choice. */
@Composable
private fun CloudSettings(ai: AiViewModel) {
    val hasKey by ai.hasCloudKey.collectAsStateWithLifecycle()
    val status by ai.cloudStatus.collectAsStateWithLifecycle()
    val model by ai.cloudModel.collectAsStateWithLifecycle()
    val all by ai.cloudModels.collectAsStateWithLifecycle()
    var keyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var browse by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current

    LazyColumn(Modifier.padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            SectionTitle("OpenRouter API key")
            if (hasKey) {
                Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), tint = Good)
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Key, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Key saved (encrypted on this phone)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = ai::testCloudKey) { Text("Test") }
                    TextButton(onClick = { ai.saveCloudKey("") }) { Text("Remove", color = Bad) }
                }
            } else {
                OutlinedTextField(keyInput, { keyInput = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("sk-or-…") },
                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None
                        else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = { IconButton(onClick = { showKey = !showKey }) {
                        Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show key") } })
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Get a key at openrouter.ai/keys", Modifier.weight(1f).clickable { uri.openUri("https://openrouter.ai/keys") },
                        color = Orange, style = MaterialTheme.typography.bodySmall)
                    Text("Save", Modifier.glass(CircleShape, tint = Orange).clickable(enabled = keyInput.isNotBlank()) {
                        ai.saveCloudKey(keyInput); keyInput = "" }.padding(horizontal = 20.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleSmall)
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                color = if (it.startsWith("Key OK")) Good else if (it.startsWith("Checking")) TextDim else Bad) }

            SectionTitle("Model")
            CloudLlm.SUGGESTED.forEach { (id, label) -> ModelRow(label, id, selected = id == model) { ai.setCloudModel(id) } }
            Text(if (browse) "Hide other models" else "All OpenRouter models…",
                Modifier.padding(top = 4.dp).clip(CircleShape).clickable { browse = !browse; if (browse) ai.loadCloudModels() }
                    .padding(vertical = 8.dp), color = Orange, style = MaterialTheme.typography.labelLarge)
            if (browse) {
                TextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp).glass(RoundedCornerShape(20.dp)),
                    placeholder = { Text("Search, e.g. gemini, gpt, deepseek") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Orange))
                if (all.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Orange)
            }
        }
        if (browse) {
            val q = query.trim()
            items(all.filter { q.isEmpty() || it.id.contains(q, true) || it.name.contains(q, true) }.take(150), key = { it.id }) { m ->
                ModelRow(if (m.vision) "${m.name}  📷" else m.name, m.id + String.format(java.util.Locale.US, " · $%.2f / $%.2f per M tokens", m.inPerM, m.outPerM),
                    selected = m.id == model) { ai.setCloudModel(m.id) }
            }
        }
        item {
            Text("Your questions and the attached car data (fault codes, live values, VIN) are sent to OpenRouter and the " +
                "model's provider. Usage is billed to your OpenRouter account.",
                style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun ModelRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)
        .glass(RoundedCornerShape(20.dp), tint = if (selected) Orange else null)
        .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Filled.CheckCircle, "Selected", tint = LocalContentColor.current)
    }
}
