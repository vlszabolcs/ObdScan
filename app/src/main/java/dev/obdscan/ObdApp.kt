package dev.obdscan

import android.app.Application
import dev.obdscan.ai.LocalLlm
import dev.obdscan.data.AppDb
import dev.obdscan.data.GnssTracker
import dev.obdscan.data.TripService
import dev.obdscan.data.Prefs
import dev.obdscan.data.TripRecorder
import dev.obdscan.mcp.McpHost
import dev.obdscan.obd.DtcDictionary
import dev.obdscan.obd.LivePoller
import dev.obdscan.obd.ObdSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Manual dependency container – small enough that Hilt isn't worth it yet. */
class ObdApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var controller: AppController; private set
    lateinit var mcp: McpHost; private set
    lateinit var llm: LocalLlm; private set

    override fun onCreate() {
        super.onCreate()
        // OSM tile servers require an identifying User-Agent; keep tiles in app-private storage.
        org.osmdroid.config.Configuration.getInstance().apply {
            userAgentValue = "$packageName/${packageManager.getPackageInfo(packageName, 0).versionName}"
            osmdroidBasePath = java.io.File(filesDir, "osmdroid")
            osmdroidTileCache = java.io.File(cacheDir, "osmdroid/tiles")
        }
        val prefs = Prefs(this)
        dev.obdscan.data.Units.imperial = prefs.imperialUnits
        val db = AppDb.create(this)
        val session = ObdSession()
        val poller = LivePoller(session, appScope).also { it.selected.value = prefs.selectedPids }
        val trips = TripRecorder(db.trips(), poller, appScope, GnssTracker(this)) { prefs.gpsInTrips }
        controller = AppController(this, prefs, db, session, poller, trips, DtcDictionary(this), appScope)
        mcp = McpHost(this, controller)
        llm = LocalLlm(this)
        restoreModel(prefs)
        appScope.launch { poller.selected.drop(1).collect { prefs.selectedPids = it } }
        // A running trip gets a foreground service, whoever started it (UI or MCP).
        appScope.launch { trips.activeTripId.collect { if (it != null) TripService.start(this@ObdApp) } }
        controller.startAutoReconnect()
        controller.startCarProfiles()
        appScope.launch {
            val n = trips.recoverUnfinished()
            if (n > 0) controller.messages.value =
                "Recovered $n trip${if (n > 1) "s" else ""} that stopped when Android closed the app – " +
                    "allow background use in Settings → Background recording"
        }
    }

    /**
     * Loads a local model and remembers it (and CPU/GPU) for the next app start. Runs in the app
     * scope, so loading carries on when the AI screen is left.
     */
    fun loadModel(file: java.io.File, gpu: Boolean) {
        val prefs = controller.prefs
        prefs.llmModel = file.name
        prefs.llmGpu = gpu
        appScope.launch {
            prefs.llmLoading = true
            llm.load(file, gpu)
            prefs.llmLoading = false
            // A model that fails to load is not retried at every start.
            if (llm.state.value is LocalLlm.State.Error) prefs.llmModel = null
        }
    }

    private fun restoreModel(prefs: Prefs) {
        val name = prefs.llmModel ?: return
        if (prefs.llmLoading) {
            // The last load crashed the app: forget it, and suggest the safer backend.
            prefs.llmLoading = false
            prefs.llmModel = null
            controller.messages.value = "Loading $name crashed the app last time" +
                (if (prefs.llmGpu) " – try the CPU backend in AI settings" else "") + "."
            return
        }
        val file = llm.installedModels().firstOrNull { it.name == name } ?: run { prefs.llmModel = null; return }
        loadModel(file, prefs.llmGpu)
    }

}
