package dev.obdscan.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var adapterAddress: String?
        get() = sp.getString("adapter_address", null)
        set(v) = sp.edit().putString("adapter_address", v).apply()

    var adapterName: String?
        get() = sp.getString("adapter_name", null)
        set(v) = sp.edit().putString("adapter_name", v).apply()

    // ---------------- AI ----------------

    /** "local" (on-device model) or "cloud" (OpenRouter). */
    var aiBackend: String
        get() = sp.getString("ai_backend", "local") ?: "local"
        set(v) = sp.edit().putString("ai_backend", v).apply()

    /** OpenRouter model id, e.g. "anthropic/claude-sonnet-5.5". */
    var cloudModel: String
        get() = sp.getString("cloud_model", dev.obdscan.ai.CloudLlm.DEFAULT_MODEL) ?: dev.obdscan.ai.CloudLlm.DEFAULT_MODEL
        set(v) = sp.edit().putString("cloud_model", v).apply()


    /** File name of the model to load automatically when the app starts; null = none. */
    var llmModel: String?
        get() = sp.getString("llm_model", null)
        set(v) = sp.edit().putString("llm_model", v).apply()

    var llmGpu: Boolean
        get() = sp.getBoolean("llm_gpu", false)
        set(v) = sp.edit().putBoolean("llm_gpu", v).apply()

    /**
     * Set while a model is loading. Still set at the next start means that load took the whole
     * app down (a native crash, e.g. an unsupported GPU) – then don't auto-load again.
     * Committed synchronously: an async write might not land before such a crash.
     */
    var llmLoading: Boolean
        get() = sp.getBoolean("llm_loading", false)
        set(v) { sp.edit().putBoolean("llm_loading", v).commit() }

    /** The first-start introduction has been shown (or skipped). */
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    /** The user's gauge arrangement (PID ids, first = top left). Ids not listed go after these. */
    var gaugeOrder: List<Int>
        get() = sp.getString("gauge_order", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString("gauge_order", v.joinToString(",")).apply()

    /** Gauges shown as a half-height number tile instead of a dial (PID ids). */
    var compactGauges: Set<Int>
        get() = sp.getStringSet("compact_gauges", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("compact_gauges", v.map { it.toString() }.toSet()).apply()

    /** VIN of the car profile in use (the connected car's, or the one picked in Settings). */
    var activeCarVin: String?
        get() = sp.getString("active_car", null)
        set(v) = sp.edit().putString("active_car", v).apply()

    var demoMode: Boolean
        get() = sp.getBoolean("demo_mode", true)
        set(v) = sp.edit().putBoolean("demo_mode", v).apply()

    // ---------------- Connection ----------------

    /** "bluetooth" or "wifi" (Demo mode overrides both). */
    var connectionType: String
        get() = sp.getString("connection_type", "bluetooth") ?: "bluetooth"
        set(v) = sp.edit().putString("connection_type", v).apply()

    /** Most Wi-Fi ELM327 clones: 192.168.0.10:35000 (some use 192.168.1.10). */
    var wifiHost: String
        get() = sp.getString("wifi_host", "192.168.0.10") ?: "192.168.0.10"
        set(v) = sp.edit().putString("wifi_host", v).apply()

    var wifiPort: Int
        get() = sp.getInt("wifi_port", 35000)
        set(v) = sp.edit().putInt("wifi_port", v).apply()

    /** Secure (authenticated) RFCOMM socket; some clones only work insecure. */
    var secureBluetooth: Boolean
        get() = sp.getBoolean("secure_bt", true)
        set(v) = sp.edit().putBoolean("secure_bt", v).apply()

    // ---------------- General ----------------

    /** "system", "light" or "dark". */
    var theme: String
        get() = sp.getString("theme", "system")!!
        set(v) = sp.edit().putString("theme", v).apply()

    var imperialUnits: Boolean
        get() = sp.getBoolean("imperial", false)
        set(v) = sp.edit().putBoolean("imperial", v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("keep_screen_on", false)
        set(v) = sp.edit().putBoolean("keep_screen_on", v).apply()

    // ---------------- Advanced ----------------

    /** ELM327 protocol number for ATSP: 0 = automatic, 1..C = a specific protocol. */
    var obdProtocol: Int
        get() = sp.getInt("obd_protocol", 0)
        set(v) = sp.edit().putInt("obd_protocol", v).apply()

    /** Longer ECU timeouts for slow / old ECUs. */
    var slowEcu: Boolean
        get() = sp.getBoolean("slow_ecu", false)
        set(v) = sp.edit().putBoolean("slow_ecu", v).apply()

    var readVin: Boolean
        get() = sp.getBoolean("read_vin", true)
        set(v) = sp.edit().putBoolean("read_vin", v).apply()

    /** Debug: write every byte to/from the adapter to a log file on the next connect. */
    var recordRaw: Boolean
        get() = sp.getBoolean("record_raw", false)
        set(v) = sp.edit().putBoolean("record_raw", v).apply()

    /** Debug: name of a recording in the recordings folder to replay instead of a real adapter. */
    var replayFile: String?
        get() = sp.getString("replay_file", null)
        set(v) = sp.edit().putString("replay_file", v).apply()

    /** Log the phone's GNSS position with trips. */
    var gpsInTrips: Boolean
        get() = sp.getBoolean("gps_in_trips", true)
        set(v) = sp.edit().putBoolean("gps_in_trips", v).apply()

    /** Trip player data box: chosen fields (PIDs, negative = GPS fields); null = show all. */
    var playerFields: Set<Int>?
        get() = sp.getString("player_fields", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.toSet()
        set(v) = sp.edit().putString("player_fields", v?.joinToString(",")).apply()

    var selectedPids: List<Int>
        get() = sp.getString("selected_pids", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?: dev.obdscan.obd.Pids.defaultSelection
        set(v) = sp.edit().putString("selected_pids", v.joinToString(",")).apply()
}
