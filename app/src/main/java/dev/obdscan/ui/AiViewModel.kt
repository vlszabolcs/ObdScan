package dev.obdscan.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.obdscan.ObdApp
import dev.obdscan.ai.ChatImages
import dev.obdscan.ai.ChatStore
import dev.obdscan.ai.CloudLlm
import dev.obdscan.ai.TripSummary
import kotlinx.coroutines.flow.first
import dev.obdscan.ai.CloudModel
import dev.obdscan.data.SecretStore
import dev.obdscan.ai.ChatSummary
import dev.obdscan.ai.DiagnosticReport
import dev.obdscan.ai.StoredChat
import dev.obdscan.ai.LocalLlm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class ChatMsg(
    val fromUser: Boolean,
    val text: String,
    val attachedData: Boolean = false,
    val streaming: Boolean = false,
    /** Chip above the bubble, e.g. "Trip data"; null = "Car data". */
    val dataLabel: String? = null,
    /** Data block sent with this message (kept so the cloud model still has it for follow-up questions). */
    val context: String? = null,
    /** Attached photos: file names in the chat image store ([dev.obdscan.ai.ChatImages]). */
    val images: List<String> = emptyList(),
)

class AiViewModel(app: Application) : AndroidViewModel(app) {

    private val obd = app as ObdApp
    private val c = obd.controller
    val llm = obd.llm
    val mcp = obd.mcp

    // ---------------- MCP server ----------------

    val mcpStatus = mcp.status
    val mcpLog = mcp.log
    val token = MutableStateFlow(mcp.token)

    fun setServer(on: Boolean) = if (on) mcp.start() else mcp.stop()
    fun regenerateToken() { token.value = mcp.newToken() }

    // ---------------- On-device model (Edge Gallery style) ----------------

    val llmState = llm.state
    val models = MutableStateFlow(llm.installedModels())
    /** Remembered across app restarts, like the loaded model (see [ObdApp.loadModel]). */
    val useGpu = MutableStateFlow(c.prefs.llmGpu)
    fun setUseGpu(on: Boolean) { useGpu.value = on; c.prefs.llmGpu = on }
    val busy = MutableStateFlow<String?>(null)
    val messages = MutableStateFlow<List<ChatMsg>>(emptyList())
    val generating = MutableStateFlow(false)

    private var job: Job? = null
    private var dataSentInThisChat = false

    // ---------------- Cloud (OpenRouter) ----------------

    private val secrets = SecretStore(app)
    private val cloud = CloudLlm()
    val backend = MutableStateFlow(c.prefs.aiBackend)
    val cloudModel = MutableStateFlow(c.prefs.cloudModel)
    val hasCloudKey = MutableStateFlow(secrets.get(SecretStore.OPENROUTER_KEY) != null)
    /** Result of the last key check / model-list load, for the settings page. */
    val cloudStatus = MutableStateFlow<String?>(null)
    val cloudModels = MutableStateFlow<List<CloudModel>>(emptyList())

    fun setBackend(b: String) {
        if (b == backend.value) return
        stopQuietly()
        backend.value = b; c.prefs.aiBackend = b
        // The other model doesn't know this chat yet: it gets a recap (local) / the full history (cloud).
        needsRecap = messages.value.isNotEmpty()
        dataSentInThisChat = false
    }

    fun setCloudModel(id: String) { cloudModel.value = id.trim(); c.prefs.cloudModel = id.trim() }

    fun saveCloudKey(key: String) {
        val k = key.trim()
        secrets.put(SecretStore.OPENROUTER_KEY, k.ifEmpty { null })
        hasCloudKey.value = k.isNotEmpty()
        cloudStatus.value = null
        if (k.isNotEmpty()) testCloudKey()
    }

    fun testCloudKey() {
        val key = secrets.get(SecretStore.OPENROUTER_KEY) ?: return
        viewModelScope.launch {
            cloudStatus.value = "Checking key…"
            cloudStatus.value = try { cloud.checkKey(key) } catch (e: Exception) { e.message ?: "Key check failed" }
        }
    }

    fun loadCloudModels() {
        if (cloudModels.value.isNotEmpty()) return
        viewModelScope.launch {
            try { cloudModels.value = cloud.models().sortedBy { it.name.lowercase() } }
            catch (e: Exception) { cloudStatus.value = e.message ?: "Couldn't load the model list" }
        }
    }

    /** Ready to chat with the selected backend. */
    fun canChat(): Boolean = if (backend.value == "cloud") hasCloudKey.value else llm.state.value is LocalLlm.State.Ready

    // ---------------- Chat history ----------------

    // ---------------- Photos ----------------

    val images = ChatImages(File(app.filesDir, "chat_images"))
    /** Photos picked for the next message, shown above the composer until it is sent. */
    val pendingImages = MutableStateFlow<List<String>>(emptyList())

    /** [temp]: the camera's full-size shot, deleted once the shrunk copy is saved. */
    fun addImage(uri: Uri, temp: File? = null) {
        if (pendingImages.value.size >= ChatImages.MAX_PER_MESSAGE) {
            temp?.delete()
            c.messages.value = "Up to ${ChatImages.MAX_PER_MESSAGE} photos per message"; return
        }
        if (backend.value == "cloud") loadCloudModels()      // to know whether the model can see photos
        viewModelScope.launch {
            try {
                val name = withContext(Dispatchers.IO) { images.import(getApplication<Application>().contentResolver, uri) }
                pendingImages.value = pendingImages.value + name
            } catch (e: Exception) {
                c.messages.value = e.message ?: "Couldn't add the photo"
            } finally {
                temp?.delete()
            }
        }
    }

    fun removePendingImage(name: String) {
        pendingImages.value = pendingImages.value - name
        images.delete(listOf(name))
    }

    /** Why the selected model can't take photos, or null if it can (or it can't be told before trying). */
    fun photoBlocker(): String? = if (backend.value == "cloud") {
        cloudModels.value.firstOrNull { it.id == cloudModel.value }?.takeIf { !it.vision }
            ?.let { "${it.name} can't see photos – pick a model marked 📷 in AI settings → Cloud" }
    } else when (val st = llm.state.value) {
        is LocalLlm.State.Ready -> if (st.vision) null
            else "This on-phone model can't see photos – switch to Cloud in the model selector, or load a Gemma model with vision"
        else -> null
    }

    private val store = ChatStore(File(app.filesDir, "chats"), images)
    val chats = MutableStateFlow(store.list())
    /** The chat on screen; null until its first message is sent. */
    val currentChatId = MutableStateFlow<String?>(null)
    private var createdAt = 0L
    /** The model doesn't remember the messages on screen (reopened chat, Stop, model reload). */
    private var needsRecap = false

    private fun saveCurrent() {
        val msgs = messages.value.filter { !it.streaming || it.text.isNotEmpty() }.map { it.copy(streaming = false) }
        if (msgs.none { it.fromUser }) return
        val id = currentChatId.value ?: ChatStore.newId().also { currentChatId.value = it; createdAt = System.currentTimeMillis() }
        val title = store.load(id)?.title ?: ChatStore.titleFrom(msgs.first { it.fromUser }.text)
        store.save(StoredChat(id, title, createdAt, System.currentTimeMillis(), msgs))
        chats.value = store.list()
    }

    fun openChat(id: String) {
        if (id == currentChatId.value) return
        stopQuietly()
        val chat = store.load(id) ?: return
        messages.value = chat.messages
        currentChatId.value = chat.id
        createdAt = chat.createdAt
        llm.newConversation()
        dataSentInThisChat = false
        needsRecap = chat.messages.isNotEmpty()
    }

    fun deleteChat(id: String) {
        store.delete(id)
        if (id == currentChatId.value) newChat()
        chats.value = store.list()
    }

    fun renameChat(id: String, title: String) {
        store.rename(id, title)
        chats.value = store.list()
    }

    private fun stopQuietly() {
        if (job?.isActive == true) { saveCurrent(); job?.cancel(); generating.value = false }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            busy.value = "Copying model into the app… (large files take a minute)"
            try {
                llm.importModel(uri)
                models.value = llm.installedModels()
            } catch (e: Exception) {
                c.messages.value = e.message ?: "Import failed"
            } finally {
                busy.value = null
            }
        }
    }

    fun deleteModel(f: File) {
        if (f.name == c.prefs.llmModel) c.prefs.llmModel = null
        llm.deleteModel(f)
        models.value = llm.installedModels()
    }

    /** App scope: loading continues even if you switch tabs. */
    fun load(f: File) {
        c.scope.launch {
            obd.loadModel(f, useGpu.value)
            // Keep the chat on screen; the freshly loaded model gets a recap of it with the next question.
            dataSentInThisChat = false
            needsRecap = messages.value.isNotEmpty()
        }
    }

    fun unload() { stop(); llm.unload(); c.prefs.llmModel = null }   // unloaded on purpose: don't reload at next start

    /**
     * The car data is attached to the first message of each chat (small models have a small
     * context window, so we don't repeat it) or whenever [withFreshData] is true.
     */
    /** Returns false when nothing was sent (not ready, busy, or the model can't take the attached photos). */
    fun send(typed: String, withFreshData: Boolean = false, extraContext: String? = null, dataLabel: String? = null,
             photos: List<String> = emptyList()): Boolean {
        if (!canChat() || generating.value || (typed.isBlank() && photos.isEmpty())) return false
        if (photos.isNotEmpty()) photoBlocker()?.let { c.messages.value = it; return false }
        val text = typed.ifBlank { "What can you see in this photo? Is it a problem for my car?" }
        val useCloud = backend.value == "cloud"
        val attach = extraContext != null || withFreshData || !dataSentInThisChat
        val context = when {
            extraContext != null -> extraContext
            attach -> "VEHICLE DATA (from the OBD-II scanner):\n" +
                DiagnosticReport.build(c.session, c.diag.value, c.poller.series.value, c.dictionary, c.currentCar())
            else -> null
        }
        val prompt = if (context == null) text else "$context\n\nQUESTION: $text"
        if (attach) dataSentInThisChat = true
        // Cloud gets the whole chat every time; the local model only a recap when it lost its memory.
        val history = if (needsRecap && !useCloud) ChatStore.recap(messages.value) else ""
        if (!useCloud) needsRecap = false
        val earlierMsgs = messages.value
        val fullPrompt = if (history.isEmpty()) prompt else
            "EARLIER IN THIS CHAT (for context):\n$history\n\n$prompt"

        messages.value = messages.value + ChatMsg(true, text, attachedData = attach, dataLabel = dataLabel, context = context, images = photos) +
            ChatMsg(false, "", streaming = true)
        if (photos.isNotEmpty()) pendingImages.value = pendingImages.value - photos.toSet()
        generating.value = true
        saveCurrent()
        job = viewModelScope.launch {
            try {
                val answer = if (useCloud) {
                    val turns = withContext(Dispatchers.IO) {
                        cloudTurns(earlierMsgs) + CloudLlm.Turn(true, prompt, photos.map(images::dataUrl))
                    }
                    cloud.stream(
                        apiKey = secrets.get(SecretStore.OPENROUTER_KEY) ?: throw IllegalStateException("Add an OpenRouter API key in AI settings"),
                        model = cloudModel.value, system = LocalLlm.SYSTEM_PROMPT, turns = turns,
                    )
                } else llm.send(fullPrompt, withContext(Dispatchers.IO) { photos.map(images::bytes) })
                answer.collect { chunk -> updateLast { it.copy(text = it.text + chunk) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateLast { it.copy(text = it.text + "\n[Error: ${e.message}]") }
            } finally {
                updateLast { it.copy(streaming = false) }
                generating.value = false
                saveCurrent()
            }
        }
        return true
    }

    /**
     * Earlier messages for the cloud model. Photos are re-sent only for the latest earlier message
     * that had any (each photo costs input tokens on every turn); older ones become a short note.
     */
    private fun cloudTurns(msgs: List<ChatMsg>): List<CloudLlm.Turn> {
        val canSee = photoBlocker() == null
        val keep = if (canSee) msgs.indexOfLast { it.images.isNotEmpty() } else -1
        return msgs.mapIndexed { i, m ->
            val text = if (m.context != null) "${m.context}\n\nQUESTION: ${m.text}" else m.text
            when {
                m.images.isEmpty() -> CloudLlm.Turn(m.fromUser, text)
                i == keep -> CloudLlm.Turn(m.fromUser, text, m.images.mapNotNull { runCatching { images.dataUrl(it) }.getOrNull() })
                else -> CloudLlm.Turn(m.fromUser, "[The user sent a photo here]\n$text")
            }
        }
    }

    fun stop() {
        if (job?.isActive != true) return
        job?.cancel()
        if (backend.value == "cloud") { c.messages.value = "Stopped"; return }   // stateless: nothing to reset
        // A half-finished answer leaves the model's internal history inconsistent – start fresh.
        llm.newConversation()
        dataSentInThisChat = false
        needsRecap = messages.value.isNotEmpty()      // earlier turns are passed back with the next question
        c.messages.value = "Stopped"
    }

    /**
     * Opens a new chat and asks the selected model to analyse a recorded trip. Only a compact
     * summary (statistics, timeline, threshold events) is sent, not the raw readings.
     */
    fun analyseTrip(tripId: Long) {
        if (!canChat()) {
            c.messages.value = if (backend.value == "cloud") "Add an OpenRouter API key first (model selector → Cloud)"
                else "Load a model first (model selector → Local model)"
            return
        }
        if (generating.value) { c.messages.value = "Wait for the current answer to finish"; return }
        viewModelScope.launch {
            val trip = c.db.trips().all().first().firstOrNull { it.id == tripId } ?: return@launch
            val summary = TripSummary.build(trip, c.db.trips().samples(tripId), c.db.trips().locations(tripId),
                car = if (trip.vin != null) c.profileFor(trip.vin) else c.car.value)
            newChat()
            val day = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(trip.startedAt))
            send("Analyse my trip from $day. How did the engine and car behave? Point out anything unusual or worth " +
                "checking, and say how serious it is. Use plain words.",
                extraContext = summary, dataLabel = "Trip data")
        }
    }

    fun newChat() {
        stopQuietly()
        saveCurrent()
        llm.newConversation()
        messages.value = emptyList()
        currentChatId.value = null
        dataSentInThisChat = false
        needsRecap = false
    }

    private fun updateLast(f: (ChatMsg) -> ChatMsg) {
        val list = messages.value
        if (list.isNotEmpty()) messages.value = list.dropLast(1) + f(list.last())
    }
}
