package dev.obdscan.mcp

import dev.obdscan.AppController
import dev.obdscan.ai.DiagnosticReport
import dev.obdscan.obd.ConnState
import dev.obdscan.obd.Pid
import dev.obdscan.obd.Pids
import dev.obdscan.ui.Tab
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Thrown for bad arguments; reported to the client as a tool error it can recover from. */
class ToolError(message: String) : Exception(message)

/**
 * The app's MCP tool surface. Every tool goes through [AppController], so an AI client
 * sees and changes exactly what the person sees on screen.
 */
class McpTools(private val c: AppController) {

    private data class Tool(
        val name: String,
        val title: String,
        val description: String,
        val schema: JSONObject,
        val readOnly: Boolean,
        val destructive: Boolean = false,
        val run: suspend (JSONObject) -> Any,
    )

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)

    // ---------- small JSON-schema helpers ----------
    private fun obj(vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()) =
        JSONObject().put("type", "object")
            .put("properties", JSONObject().apply { props.forEach { (k, v) -> put(k, v) } })
            .apply { if (required.isNotEmpty()) put("required", JSONArray(required)) }

    private fun str(desc: String, enum: List<String>? = null) = JSONObject().put("type", "string").put("description", desc)
        .apply { enum?.let { put("enum", JSONArray(it)) } }
    private fun int(desc: String) = JSONObject().put("type", "integer").put("description", desc)
    private fun strArray(desc: String) = JSONObject().put("type", "array").put("description", desc)
        .put("items", JSONObject().put("type", "string"))

    private val pidArgDesc = "PIDs as hex (\"0C\", \"0x0C\") or short names (\"RPM\", \"Coolant\", \"STFT B1\"). " +
        "Use list_supported_pids to see what this car offers."

    private val tools: List<Tool> = listOf(
        Tool("get_status", "Get scanner status",
            "Connection state, adapter, protocol, VIN, battery voltage, trip recording state and which screen the app shows. Call this first.",
            obj(), readOnly = true) { status() },

        Tool("connect_vehicle", "Connect to the car",
            "Connects to the OBD-II adapter chosen in the app (or the built-in demo car if Demo mode is on). Takes up to ~15 s.",
            obj(), readOnly = false) {
            val err = c.connect()
            if (err != null) throw ToolError(err)
            status()
        },

        Tool("disconnect_vehicle", "Disconnect", "Disconnects from the adapter. Stops trip recording if running.",
            obj(), readOnly = false) { c.disconnect(); status() },

        Tool("read_diagnostics", "Full diagnostic scan",
            "Reads stored/pending/permanent DTCs with descriptions, MIL status, freeze frame, readiness monitors and " +
                "Mode 06 on-board test results. Also saves the scan to the app's fault history and shows it on the Diagnostics screen.",
            obj(), readOnly = true) { diagnostics() },

        Tool("read_live_data", "Read live sensor values",
            "Reads current values directly from the ECU. Without arguments reads the PIDs shown on the app's dashboard.",
            obj("pids" to strArray(pidArgDesc)), readOnly = true) { args -> liveData(args) },

        Tool("get_recent_history", "Last minute of live data",
            "Min/max/avg/last and a downsampled series (up to 30 points) for each PID the app has polled in the last 60 s. " +
                "The app polls only while Live Data / Dashboard is open or a trip is recording – use navigate_app or start_trip_recording first.",
            obj(), readOnly = true) { recentHistory() },

        Tool("list_supported_pids", "List PIDs", "All Mode 01 PIDs this app can decode, and whether the connected car supports each.",
            obj(), readOnly = true) {
            JSONObject().put("pids", JSONArray(Pids.all.map { p ->
                JSONObject().put("pid", p.hex).put("short", p.short).put("name", p.name).put("unit", p.unit)
                    .put("supported", c.session.supports(p))
            }))
        },

        Tool("set_dashboard_pids", "Choose dashboard PIDs",
            "Sets which PIDs the Live Data charts, the Dashboard gauges and trip recordings use.",
            obj("pids" to strArray(pidArgDesc), required = listOf("pids")), readOnly = false) { args ->
            val ids = resolvePids(args.optJSONArray("pids")).map { it.id }
            if (ids.isEmpty()) throw ToolError("No valid PIDs given")
            c.poller.selected.value = ids
            JSONObject().put("dashboard_pids", JSONArray(ids.map { Pids.byId[it]!!.short }))
        },

        Tool("navigate_app", "Switch app screen", "Shows a screen in the app on the phone.",
            obj("screen" to str("Screen to show", Tab.entries.map { it.id }), required = listOf("screen")),
            readOnly = false) { args ->
            val id = args.optString("screen")
            val t = Tab.entries.firstOrNull { it.id == id } ?: throw ToolError("Unknown screen '$id'")
            c.tab.value = t
            JSONObject().put("screen", t.id)
        },

        Tool("start_trip_recording", "Start trip recording",
            "Records every reading of the dashboard PIDs, plus the phone's GNSS position if allowed, until stopped.",
            obj(), readOnly = false) {
            if (!c.session.isConnected) throw ToolError("Not connected to the car")
            val note = c.trips.start(c.tripVin())
            JSONObject().put("recording", true).put("gps", c.trips.gpsActive.value).apply { note?.let { put("note", it) } }
        },

        Tool("stop_trip_recording", "Stop trip recording", "Stops and saves the current trip.",
            obj(), readOnly = false) {
            c.trips.stop()
            JSONObject().put("recording", false)
        },

        Tool("list_trips", "List recorded trips", "Saved trips, newest first.", obj(), readOnly = true) {
            JSONObject().put("trips", JSONArray(c.db.trips().all().first().map { t ->
                JSONObject().put("trip_id", t.id).put("started", iso.format(Date(t.startedAt)))
                    .put("duration_s", t.endedAt?.let { (it - t.startedAt) / 1000 } ?: JSONObject.NULL)
                    .put("readings", t.sampleCount)
                    .put("gps_points", t.locationCount)
                    .put("distance_km", t.distanceM?.let { Math.round(it / 10) / 100.0 } ?: JSONObject.NULL)
                    .put("pids", JSONArray(t.pids.split(",").mapNotNull { it.toIntOrNull()?.let { id -> Pids.byId[id]?.short } }))
            }))
        },

        Tool("get_trip_data", "Get trip data as CSV",
            "Returns a recorded trip as CSV (elapsed_s,pid,value) and, if recorded, the GNSS track as gps_csv " +
                "(elapsed_s,lat,lon,alt_m,speed_kmh,accuracy_m,sats). Long trips are evenly downsampled to max_rows.",
            obj("trip_id" to int("From list_trips"), "max_rows" to int("Default 400, max 2000"),
                required = listOf("trip_id")), readOnly = true) { args -> tripData(args) },

        Tool("get_fault_history", "Fault code history", "Previous scans and code clears saved on the phone.",
            obj("limit" to int("Default 20")), readOnly = true) { args ->
            val limit = args.optInt("limit", 20).coerceIn(1, 200)
            JSONObject().put("scans", JSONArray(c.db.dtcLogs().all().first().take(limit).map { l ->
                JSONObject().put("time", iso.format(Date(l.timestamp))).put("cleared", l.cleared).put("mil_on", l.milOn)
                    .put("stored", l.stored).put("pending", l.pending).put("permanent", l.permanent)
                    .put("freeze_frame_dtc", l.freezeFrameDtc ?: JSONObject.NULL)
            }))
        },

        Tool("clear_fault_codes", "Clear fault codes",
            "Mode 04: erases stored DTCs and freeze frame and RESETS all readiness monitors (the car may fail an emission test " +
                "until it completes its drive cycles). The person must approve on the phone; only use when they asked for it.",
            obj("reason" to str("Why the codes should be cleared – shown to the person on the phone")),
            readOnly = false, destructive = true) { args ->
            if (!c.session.isConnected) throw ToolError("Not connected to the car")
            val reason = args.optString("reason").ifBlank { "An AI assistant asked to clear the fault codes." }
            val ok = c.askUser("Clear fault codes?",
                "$reason\n\nThis erases the freeze frame and resets all readiness monitors.")
            if (!ok) throw ToolError("The person declined (or didn't answer) on the phone. Codes were NOT cleared.")
            if (!c.clearDtcs()) throw ToolError("The ECU refused to clear the codes (engine running?)")
            JSONObject().put("cleared", true)
        },
    )

    private val byName = tools.associateBy { it.name }

    fun definitions(): JSONArray = JSONArray(tools.map { t ->
        JSONObject().put("name", t.name).put("title", t.title).put("description", t.description)
            .put("inputSchema", t.schema)
            .put("annotations", JSONObject()
                .put("title", t.title)
                .put("readOnlyHint", t.readOnly)
                .put("destructiveHint", t.destructive)
                .put("openWorldHint", false))
    })

    fun has(name: String) = name in byName

    /** MCP tools/call result: text content (JSON) + structuredContent, or isError on failure. */
    suspend fun call(name: String, args: JSONObject): JSONObject {
        val tool = byName[name] ?: throw IllegalArgumentException("Unknown tool: $name")
        return try {
            val out = tool.run(args)
            val json = out as? JSONObject ?: JSONObject().put("result", out.toString())
            JSONObject()
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", json.toString(2))))
                .put("structuredContent", json)
                .put("isError", false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JSONObject()
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Error: ${e.message}")))
                .put("isError", true)
        }
    }

    // ---------- implementations ----------

    private suspend fun status(): JSONObject {
        val s = c.session.state.value
        val o = JSONObject().put("demo_mode", c.prefs.demoMode).put("screen", c.tab.value.id)
            .put("trip_recording", c.trips.activeTripId.value != null)
            .put("car", c.currentCar()?.description() ?: JSONObject.NULL)
            .put("dashboard_pids", JSONArray(c.poller.selected.value.mapNotNull { Pids.byId[it]?.short }))
        when (s) {
            is ConnState.Connected -> {
                o.put("connection", "connected").put("adapter", s.adapter).put("elm_version", s.elmVersion)
                    .put("protocol", s.protocol).put("vin", s.vin ?: JSONObject.NULL)
                    .put("supported_pid_count", s.supportedPidCount)
                    .put("battery_v", runCatching { c.session.batteryVoltage() }.getOrNull() ?: JSONObject.NULL)
            }
            is ConnState.Connecting -> o.put("connection", "connecting").put("step", s.step)
            is ConnState.Failed -> o.put("connection", "failed").put("error", s.message)
            ConnState.Disconnected -> o.put("connection", "disconnected")
        }
        c.diag.value.lastRead?.let { o.put("last_scan", iso.format(Date(it))) }
        return o
    }

    private suspend fun diagnostics(): JSONObject {
        val d = c.runDiagnostics()
        fun codes(list: List<String>) = JSONArray(list.map {
            JSONObject().put("code", it).put("description", c.dictionary.describe(it))
        })
        val o = JSONObject()
        d.readiness?.let { r ->
            o.put("mil_on", r.milOn).put("ecu_dtc_count", r.dtcCount).put("engine", if (r.compressionIgnition) "diesel" else "petrol")
            o.put("readiness", JSONArray(r.monitors.map { JSONObject().put("monitor", it.name).put("complete", it.complete) }))
        }
        d.dtcs?.let { o.put("stored", codes(it.stored)).put("pending", codes(it.pending)).put("permanent", codes(it.permanent)) }
        o.put("freeze_frame", d.freezeFrame?.let { ff ->
            JSONObject().put("dtc", ff.dtc).put("values", JSONArray(ff.values.map { (p, v) -> reading(p, v) }))
        } ?: JSONObject.NULL)
        o.put("mode06", d.mode06?.let { tests ->
            JSONArray(tests.map {
                JSONObject().put("obdmid", "%02X".format(it.mid)).put("tid", "%02X".format(it.tid))
                    .put("value", it.value).put("min", it.min).put("max", it.max).put("unit", it.unit).put("passed", it.passed)
            })
        } ?: "not available (non-CAN protocol)")
        o.put("summary", DiagnosticReport.build(c.session, d, c.poller.series.value, c.dictionary, c.currentCar()))
        return o
    }

    private fun reading(p: Pid, v: Double) =
        JSONObject().put("pid", p.hex).put("name", p.name).put("value", Math.round(v * 1000) / 1000.0).put("unit", p.unit)

    private fun resolvePids(arr: JSONArray?): List<Pid> {
        if (arr == null || arr.length() == 0) return c.poller.selected.value.mapNotNull { Pids.byId[it] }
        return (0 until arr.length()).map { i ->
            val key = arr.optString(i).trim()
            val hex = key.removePrefix("0x").removePrefix("0X")
            hex.toIntOrNull(16)?.let { Pids.byId[it] }
                ?: Pids.all.firstOrNull { it.short.equals(key, true) || it.name.equals(key, true) }
                ?: throw ToolError("Unknown PID '$key'. Call list_supported_pids.")
        }.distinct()
    }

    private suspend fun liveData(args: JSONObject): JSONObject {
        if (!c.session.isConnected) throw ToolError("Not connected to the car. Call connect_vehicle first.")
        val out = JSONArray()
        for (p in resolvePids(args.optJSONArray("pids"))) {
            if (!c.session.supports(p)) {
                out.put(JSONObject().put("pid", p.hex).put("name", p.name).put("error", "not supported by this car"))
                continue
            }
            val v = c.session.readPid(p)
            out.put(if (v == null) JSONObject().put("pid", p.hex).put("name", p.name).put("error", "no data") else reading(p, v))
        }
        return JSONObject().put("time", iso.format(Date())).put("readings", out)
    }

    private fun recentHistory(): JSONObject {
        val out = JSONArray()
        for ((id, samples) in c.poller.series.value) {
            val p = Pids.byId[id] ?: continue
            if (samples.isEmpty()) continue
            val step = maxOf(1, samples.size / 30)
            val t0 = samples.first().t
            out.put(JSONObject().put("pid", p.hex).put("name", p.name).put("unit", p.unit)
                .put("last", samples.last().v).put("min", samples.minOf { it.v }).put("max", samples.maxOf { it.v })
                .put("avg", samples.sumOf { it.v } / samples.size)
                .put("series", JSONArray(samples.filterIndexed { i, _ -> i % step == 0 }.map {
                    JSONArray().put((it.t - t0) / 1000.0).put(Math.round(it.v * 100) / 100.0)
                })))
        }
        return JSONObject().put("window_s", c.poller.windowMs / 1000).put("polling", out.length() > 0).put("pids", out)
    }

    private suspend fun tripData(args: JSONObject): JSONObject {
        val id = args.optLong("trip_id", -1)
        val trip = c.db.trips().all().first().firstOrNull { it.id == id } ?: throw ToolError("No trip with id $id")
        val samples = c.db.trips().samples(id)
        val max = args.optInt("max_rows", 400).coerceIn(10, 2000)
        val step = maxOf(1, (samples.size + max - 1) / max)
        val csv = buildString {
            append("elapsed_s,pid,value\n")
            samples.filterIndexed { i, _ -> i % step == 0 }.forEach {
                append(String.format(Locale.US, "%.2f,%s,%.3f\n", (it.t - trip.startedAt) / 1000.0,
                    Pids.byId[it.pid]?.short ?: "%02X".format(it.pid), it.value))
            }
        }
        val locs = c.db.trips().locations(id)
        val locStep = maxOf(1, (locs.size + max - 1) / max)
        val gps = if (locs.isEmpty()) null else buildString {
            append("elapsed_s,lat,lon,alt_m,speed_kmh,accuracy_m,sats\n")
            locs.filterIndexed { i, _ -> i % locStep == 0 }.forEach { l ->
                append(String.format(Locale.US, "%.1f,%.6f,%.6f,%s,%s,%s,%s\n", (l.t - trip.startedAt) / 1000.0, l.lat, l.lon,
                    l.altitude?.let { "%.0f".format(Locale.US, it) }.orEmpty(),
                    l.speed?.let { "%.1f".format(Locale.US, it * 3.6) }.orEmpty(),
                    l.accuracy?.let { "%.0f".format(Locale.US, it) }.orEmpty(), l.satsUsed?.toString().orEmpty()))
            }
        }
        return JSONObject().put("trip_id", id).put("total_readings", samples.size).put("returned_every_nth", step).put("csv", csv)
            .put("distance_km", trip.distanceM?.let { Math.round(it / 10) / 100.0 } ?: JSONObject.NULL)
            .put("gps_points", locs.size).put("gps_csv", gps ?: JSONObject.NULL)
    }
}
