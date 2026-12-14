package dev.obdscan.mcp

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Minimal MCP server, "Streamable HTTP" transport (POST JSON-RPC to /mcp, JSON responses, no SSE).
 * Stateless: no session id is needed, so any number of clients can connect.
 *
 * Auth: `Authorization: Bearer <token>` header, or `?key=<token>` in the URL for clients
 * that can't set headers (e.g. web connectors).
 */
class McpServer(
    port: Int,
    private val tools: McpTools,
    private val token: () -> String,
    private val log: (String) -> Unit,
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        if (session.method == Method.OPTIONS) return cors(newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, ""))
        if (session.uri.trimEnd('/') != "/mcp") {
            return cors(newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "OBD Scan MCP server – endpoint is /mcp"))
        }
        if (!authorized(session)) {
            log("Rejected request from ${session.remoteIpAddress} (bad token)")
            return cors(json(Response.Status.UNAUTHORIZED, rpcError(null, -32001, "Missing or wrong token")))
        }
        return when (session.method) {
            Method.POST -> cors(post(session))
            Method.DELETE -> cors(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""))
            // We never push server->client messages, so no SSE stream.
            else -> cors(newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "Use POST"))
        }
    }

    private fun authorized(s: IHTTPSession): Boolean {
        val expected = token()
        val header = s.headers["authorization"]?.removePrefix("Bearer ")?.trim()
        val query = s.parameters["key"]?.firstOrNull()
        return header == expected || query == expected
    }

    private fun post(s: IHTTPSession): Response {
        val files = HashMap<String, String>()
        try { s.parseBody(files) } catch (e: Exception) {
            return json(Response.Status.BAD_REQUEST, rpcError(null, -32700, "Cannot read body: ${e.message}"))
        }
        val body = files["postData"] ?: return json(Response.Status.BAD_REQUEST, rpcError(null, -32700, "Empty body"))
        val parsed = try { JSONTokener(body).nextValue() } catch (e: Exception) {
            return json(Response.Status.BAD_REQUEST, rpcError(null, -32700, "Parse error"))
        }
        val client = s.remoteIpAddress
        return when (parsed) {
            is JSONObject -> handle(parsed, client)?.let { json(Response.Status.OK, it) } ?: accepted()
            is JSONArray -> { // JSON-RPC batch (older protocol revisions)
                val out = JSONArray()
                for (i in 0 until parsed.length()) parsed.optJSONObject(i)?.let { handle(it, client) }?.let { out.put(it) }
                if (out.length() == 0) accepted() else newFixedLengthResponse(Response.Status.OK, JSON_MIME, out.toString())
            }
            else -> json(Response.Status.BAD_REQUEST, rpcError(null, -32600, "Invalid request"))
        }
    }

    /** Returns the JSON-RPC response, or null for notifications. */
    private fun handle(req: JSONObject, client: String): JSONObject? {
        val method = req.optString("method")
        if (!req.has("id")) {               // notification, e.g. notifications/initialized
            return null
        }
        val id = req.get("id")
        val params = req.optJSONObject("params") ?: JSONObject()
        return try {
            val result: JSONObject = when (method) {
                "initialize" -> initialize(params, client)
                "ping" -> JSONObject()
                "tools/list" -> JSONObject().put("tools", tools.definitions())
                "tools/call" -> {
                    val name = params.optString("name")
                    if (!tools.has(name)) return rpcError(id, -32602, "Unknown tool: $name")
                    val args = params.optJSONObject("arguments") ?: JSONObject()
                    log("$client → $name ${if (args.length() > 0) args.toString() else ""}")
                    // NanoHTTPD gives each request its own thread, so blocking here is fine.
                    // 90 s covers the slowest case: waiting for the person to confirm on the phone.
                    runBlocking { withTimeout(90_000) { tools.call(name, args) } }
                        .also { if (it.optBoolean("isError")) log("   ✗ ${firstText(it)}") }
                }
                "resources/list" -> JSONObject().put("resources", JSONArray())
                "prompts/list" -> JSONObject().put("prompts", JSONArray())
                else -> return rpcError(id, -32601, "Method not found: $method")
            }
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        } catch (e: Exception) {
            rpcError(id, -32603, e.message ?: "Internal error")
        }
    }

    private fun initialize(params: JSONObject, client: String): JSONObject {
        val requested = params.optString("protocolVersion")
        val info = params.optJSONObject("clientInfo")
        log("$client connected: ${info?.optString("name") ?: "unknown client"} ${info?.optString("version") ?: ""} (protocol $requested)")
        return JSONObject()
            .put("protocolVersion", if (requested in SUPPORTED_VERSIONS) requested else SUPPORTED_VERSIONS.first())
            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
            .put("serverInfo", JSONObject().put("name", "obdscan").put("title", "OBD Scan").put("version", "0.2.0"))
            .put("instructions", INSTRUCTIONS)
    }

    private fun firstText(result: JSONObject) =
        result.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()

    private fun rpcError(id: Any?, code: Int, message: String) = JSONObject().put("jsonrpc", "2.0")
        .put("id", id ?: JSONObject.NULL)
        .put("error", JSONObject().put("code", code).put("message", message))

    private fun json(status: Response.Status, o: JSONObject) = newFixedLengthResponse(status, JSON_MIME, o.toString())

    private fun accepted() = newFixedLengthResponse(Response.Status.ACCEPTED, MIME_PLAINTEXT, "")

    private fun cors(r: Response) = r.apply {
        addHeader("Access-Control-Allow-Origin", "*")
        addHeader("Access-Control-Allow-Headers", "Authorization, Content-Type, Mcp-Session-Id, MCP-Protocol-Version")
        addHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS")
    }

    companion object {
        const val JSON_MIME = "application/json; charset=utf-8"

        /** Newest first. */
        val SUPPORTED_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")

        const val INSTRUCTIONS = """OBD Scan exposes a real car (or a demo car) through an ELM327 OBD-II adapter on the user's phone.
Typical flow: get_status → connect_vehicle if needed → read_diagnostics → read_live_data for the PIDs relevant to the codes.
For trends, call set_dashboard_pids and navigate_app("live"), wait a while, then get_recent_history.
Interpret codes together with freeze frame, fuel trims, readiness and Mode 06 results; rank likely causes and suggest cheap checks first.
Say clearly when it is not safe to drive. Only call clear_fault_codes when the user asked for it – they must approve it on the phone."""
    }
}
