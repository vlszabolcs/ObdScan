package dev.obdscan.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.ui.graphics.vector.ImageVector

/** `id` is what MCP clients pass to navigate_app. */
enum class Tab(val id: String, val title: String, val short: String, val icon: ImageVector) {
    // AI is the start screen. Connection & vehicle info: the status pill in every header.
    Ai("ai", "AI", "AI", Icons.Filled.AutoAwesome),
    Live("live", "Live Data", "Live", Icons.Filled.Timeline),
    Dashboard("dashboard", "Dashboard", "Gauges", Icons.Filled.Speed),
    Diagnostics("diagnostics", "Diagnostics", "Diag", Icons.Filled.Build),
    Settings("settings", "Settings", "Settings", Icons.Filled.Settings),
}
