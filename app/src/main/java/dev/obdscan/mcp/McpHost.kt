package dev.obdscan.mcp

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.ContextCompat
import dev.obdscan.AppController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owns the MCP server's lifecycle, token and activity log. The foreground service just keeps us alive. */
class McpHost(private val context: Context, controller: AppController) {

    data class Status(val running: Boolean, val port: Int, val urls: List<String>, val error: String? = null)

    private val prefs = context.getSharedPreferences("mcp", Context.MODE_PRIVATE)
    private val tools = McpTools(controller)
    private var server: McpServer? = null

    val port: Int get() = prefs.getInt("port", DEFAULT_PORT)

    val token: String
        get() = prefs.getString("token", null) ?: newToken()

    private val _status = MutableStateFlow(Status(false, port, emptyList()))
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun newToken(): String {
        val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
        val t = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs.edit().putString("token", t).apply()
        return t
    }

    fun addLog(line: String) {
        _log.value = (listOf("${time.format(Date())}  $line") + _log.value).take(100)
    }

    /** Called by [McpService]. */
    @Synchronized fun startServer() {
        if (server != null) return
        try {
            val s = McpServer(port, tools, { token }, ::addLog)
            s.start(30_000, false)  // 30 s socket read timeout, daemon threads off
            server = s
            _status.value = Status(true, port, lanUrls())
            addLog("Server started on port $port")
        } catch (e: Exception) {
            _status.value = Status(false, port, emptyList(), "Could not start: ${e.message}")
        }
    }

    @Synchronized fun stopServer() {
        server?.stop()
        server = null
        _status.value = Status(false, port, emptyList())
        addLog("Server stopped")
    }

    fun refreshUrls() {
        if (_status.value.running) _status.value = _status.value.copy(urls = lanUrls())
    }

    fun start() = ContextCompat.startForegroundService(context, Intent(context, McpService::class.java))
    fun stop() { context.stopService(Intent(context, McpService::class.java)) }

    /** http://<every IPv4 of Wi-Fi / hotspot / Tailscale interface>:port/mcp */
    private fun lanUrls(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { ni.name to it.hostAddress } }
            .sortedBy { (name, _) -> if (name.startsWith("wlan")) 0 else if (name.startsWith("tun")) 1 else 2 }
            .map { (_, ip) -> "http://$ip:$port/mcp" }
    }.getOrDefault(emptyList())

    companion object {
        const val DEFAULT_PORT = 8765
    }
}
