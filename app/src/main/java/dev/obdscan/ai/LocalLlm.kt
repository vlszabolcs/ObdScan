package dev.obdscan.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * On-device LLM (Gemma via LiteRT-LM – the runtime behind Google AI Edge Gallery).
 * Nothing leaves the phone: the model file lives in the app's private storage.
 */
class LocalLlm(private val context: Context) {

    sealed interface State {
        data object NoModel : State
        data object Idle : State
        data class Loading(val model: String) : State
        /** [vision]: the model file has an image encoder and it loaded, so photos can be sent. */
        data class Ready(val model: String, val backend: String, val loadMs: Long, val vision: Boolean = false) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(if (installedModels().isEmpty()) State.NoModel else State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var engine: Engine? = null
    private var conversation: Conversation? = null

    private val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }

    fun installedModels(): List<File> =
        modelsDir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm") }?.sortedBy { it.name }.orEmpty()

    /** Copies a .litertlm file picked with the system file picker into private storage. */
    suspend fun importModel(uri: Uri): File = withContext(Dispatchers.IO) {
        val name = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: "model.litertlm"
        if (!name.endsWith(".litertlm")) throw IOException("Pick a .litertlm model file (got $name)")
        val target = File(modelsDir, name)
        val tmp = File(modelsDir, "$name.part")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $name")
        input.use { i -> tmp.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
        if (!tmp.renameTo(target)) throw IOException("Could not save $name")
        if (_state.value == State.NoModel) _state.value = State.Idle
        target
    }

    fun deleteModel(file: File) {
        if ((_state.value as? State.Ready)?.model == file.name) unload()
        file.delete()
        if (installedModels().isEmpty()) _state.value = State.NoModel
    }

    /** Loading takes ~5–15 s and ~1–3 GB RAM depending on the model – always off the main thread. */
    suspend fun load(file: File, useGpu: Boolean) = withContext(Dispatchers.Default) {
        unload()
        _state.value = State.Loading(file.name)
        val started = System.currentTimeMillis()
        try {
            // Gemma 3n / 4 files can carry an image encoder; text-only files don't.
            val hasVision = runCatching { ModelInfo.from(file.absolutePath).use { it.inputModalities().vision } }.getOrDefault(false)
            fun config(vision: Boolean) = EngineConfig(
                modelPath = file.absolutePath,
                backend = if (useGpu) Backend.GPU() else Backend.CPU(),
                visionBackend = if (!vision) null else if (useGpu) Backend.GPU() else Backend.CPU(),
                cacheDir = context.cacheDir.path,   // speeds up the 2nd load
            )
            // If the image encoder can't start on this phone, fall back to text only.
            var vision = hasVision
            val e = try {
                Engine(config(vision)).also { it.initialize() }
            } catch (t: Throwable) {
                if (!vision || t is CancellationException) throw t
                vision = false
                Engine(config(false)).also { it.initialize() }
            }
            engine = e
            android.util.Log.i("LocalLlm", "Loaded ${file.name}: image input in file=$hasVision, enabled=$vision")
            newConversation()
            _state.value = State.Ready(file.name, if (useGpu) "GPU" else "CPU", System.currentTimeMillis() - started, vision)
        } catch (c: CancellationException) {
            unload(); throw c
        } catch (t: Throwable) {
            unload()
            _state.value = State.Error(
                (t.message ?: t.javaClass.simpleName) +
                    if (useGpu) "\nTip: try the CPU backend – not every GPU is supported." else ""
            )
        }
    }

    fun unload() {
        runCatching { conversation?.close() }
        runCatching { engine?.close() }
        conversation = null
        engine = null
        _state.value = if (installedModels().isEmpty()) State.NoModel else State.Idle
    }

    /** Fresh chat history (also needed after a generation was stopped half-way). */
    fun newConversation() {
        val e = engine ?: return
        runCatching { conversation?.close() }
        conversation = e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(SYSTEM_PROMPT),
                // Low temperature: we want grounded, repeatable diagnoses, not creativity.
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
            )
        )
    }

    /** Streams the answer chunk by chunk. [images]: JPEG bytes, only for a model loaded with vision. */
    fun send(prompt: String, images: List<ByteArray> = emptyList()): Flow<String> {
        val c = conversation ?: throw IOException("Load a model first")
        val answer = if (images.isEmpty()) c.sendMessageAsync(prompt)
            else c.sendMessageAsync(Contents.of(images.map { Content.ImageBytes(it) } + Content.Text(prompt)))
        return answer.map { it.toString() }.flowOn(Dispatchers.Default)
    }

    companion object {
        val SYSTEM_PROMPT = """
            You are an experienced automotive diagnostic technician inside an OBD-II scanner app.
            The user may attach VEHICLE DATA read from the car through an ELM327 adapter.
            Rules:
            - Base your reasoning only on the attached data and well-known OBD-II facts. Never invent codes or values.
            - Interpret fault codes together with freeze frame, fuel trims, readiness monitors and Mode 06 results.
            - Rank the most likely causes, from most to least likely, and say briefly why.
            - Suggest concrete, cheap checks first (visual inspection, connectors, vacuum leaks) before replacing parts.
            - Say clearly whether it is safe to keep driving. For brakes, steering, airbags, overheating or a flashing
              check-engine light, tell the user to stop and get professional help.
            - If the data is not enough, say what extra reading would help.
            - Be concise: short sections and bullet points. You can be wrong; say so when you are unsure.
        """.trimIndent()
    }
}
