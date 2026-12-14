package dev.obdscan.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A model offered by OpenRouter; prices are US dollars per million tokens. */
data class CloudModel(val id: String, val name: String, val contextLength: Int, val inPerM: Double, val outPerM: Double,
                      /** Accepts photos (OpenRouter lists "image" among its input modalities). */
                      val vision: Boolean = false)

/** One parsed line of the OpenRouter (OpenAI-style) server-sent event stream. */
sealed interface SseEvent {
    data class Text(val text: String) : SseEvent
    data class Finish(val reason: String) : SseEvent
    data class Failure(val message: String) : SseEvent
    data object Done : SseEvent
}

/**
 * Cloud chat through OpenRouter (https://openrouter.ai): one API key, many providers' models.
 * Plain HTTPS + server-sent events, no extra library.
 */
class CloudLlm(private val baseUrl: String = "https://openrouter.ai/api/v1") {

    /** [images]: photos as data URLs ("data:image/jpeg;base64,…"), only for user turns. */
    data class Turn(val fromUser: Boolean, val text: String, val images: List<String> = emptyList())

    /**
     * Streams the answer. The whole conversation is sent every time (the API is stateless), so the
     * cloud model sees the full chat history. Cancelling the flow closes the connection, which
     * stops generation and billing at providers that support it.
     */
    fun stream(apiKey: String, model: String, system: String, turns: List<Turn>): Flow<String> = callbackFlow {
        val conn = (URL("$baseUrl/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("X-Title", "OBD Scan")          // app name on the OpenRouter activity page
        }
        val reader = launch(Dispatchers.IO) {
            try {
                conn.outputStream.use { it.write(requestBody(model, system, turns).toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val body = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    throw IOException(errorMessage(code, body))
                }
                conn.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        when (val e = parseSse(line)) {
                            null -> Unit
                            is SseEvent.Text -> send(e.text)
                            is SseEvent.Failure -> throw IOException(e.message)
                            is SseEvent.Finish -> if (e.reason == "length") send("\n\n[Answer cut off: length limit reached]")
                            SseEvent.Done -> break
                        }
                    }
                }
                close()
            } catch (t: Throwable) {
                close(t)
            }
        }
        awaitClose { reader.cancel(); conn.disconnect() }
    }.flowOn(Dispatchers.IO)

    /** All models OpenRouter offers (public list, no key needed). */
    suspend fun models(): List<CloudModel> = withContext(Dispatchers.IO) {
        val conn = URL("$baseUrl/models").openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            if (conn.responseCode !in 200..299) throw IOException("Model list: HTTP ${conn.responseCode}")
            parseModels(conn.inputStream.bufferedReader().readText())
        } finally { conn.disconnect() }
    }

    /** Checks the key; returns a short description (label, credit used/limit). */
    suspend fun checkKey(apiKey: String): String = withContext(Dispatchers.IO) {
        val conn = URL("$baseUrl/key").openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException(errorMessage(code, conn.errorStream?.bufferedReader()?.readText().orEmpty()))
            val d = JSONObject(conn.inputStream.bufferedReader().readText()).optJSONObject("data") ?: JSONObject()
            buildString {
                append("Key OK")
                d.optString("label").takeIf { it.isNotBlank() && it != "null" }?.let { append(" · $it") }
                if (d.has("usage")) append(String.format(java.util.Locale.US, " · used $%.2f", d.optDouble("usage")))
                if (d.has("limit") && !d.isNull("limit")) append(String.format(java.util.Locale.US, " of $%.2f", d.optDouble("limit")))
            }
        } finally { conn.disconnect() }
    }

    companion object {
        /** Quick picks shown first; any other OpenRouter model can be chosen from the full list. */
        val SUGGESTED = listOf(
            "anthropic/claude-sonnet-5.5" to "Claude Sonnet 5.5 · balanced  📷",
            "anthropic/claude-haiku-5.5" to "Claude Haiku 5.5 · fastest, cheapest  📷",
            "anthropic/claude-opus-5.5" to "Claude Opus 5.5 · most thorough  📷",
        )
        const val DEFAULT_MODEL = "anthropic/claude-sonnet-5.5"

        fun requestBody(model: String, system: String, turns: List<Turn>): String = JSONObject()
            .put("model", model)
            .put("stream", true)
            .put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                turns.filter { it.text.isNotBlank() || it.images.isNotEmpty() }.forEach {
                    val content: Any = if (it.images.isEmpty()) it.text else JSONArray().apply {
                        // OpenAI-style multi-part content: text first, then each photo.
                        if (it.text.isNotBlank()) put(JSONObject().put("type", "text").put("text", it.text))
                        it.images.forEach { url ->
                            put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
                        }
                    }
                    put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", content))
                }
            }).toString()

        /** Comment lines (": OPENROUTER PROCESSING") and blank lines give null. */
        fun parseSse(line: String): SseEvent? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") return SseEvent.Done
            val o = runCatching { JSONObject(data) }.getOrNull() ?: return null
            o.optJSONObject("error")?.let { return SseEvent.Failure(it.optString("message", "Stream error")) }
            val choice = o.optJSONArray("choices")?.optJSONObject(0) ?: return null
            val text = choice.optJSONObject("delta")?.optString("content", "").orEmpty()
            if (text.isNotEmpty() && text != "null") return SseEvent.Text(text)
            val reason = choice.optString("finish_reason", "")
            return if (reason.isNotEmpty() && reason != "null") SseEvent.Finish(reason) else null
        }

        fun errorMessage(code: Int, body: String): String {
            val msg = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrNull()
            if (msg != null && Regex("image|vision|modalit", RegexOption.IGNORE_CASE).containsMatchIn(msg) && code in 400..404)
                return "This model can't see photos – pick one marked 📷 in AI settings → Cloud ($msg)"
            val hint = when (code) {
                401 -> "API key not accepted – check it in AI settings → Cloud"
                402 -> "Out of OpenRouter credit"
                404 -> "Model not found – pick another in AI settings → Cloud"
                408, 502, 503 -> "The model's provider is busy – try again or pick another model"
                429 -> "Rate limited – wait a moment and try again"
                else -> "OpenRouter error $code"
            }
            return if (msg != null) "$hint ($msg)" else hint
        }

        fun parseModels(json: String): List<CloudModel> {
            val arr = JSONObject(json).getJSONArray("data")
            return (0 until arr.length()).map { i ->
                val m = arr.getJSONObject(i)
                val p = m.optJSONObject("pricing")
                CloudModel(m.getString("id"), m.optString("name", m.getString("id")), m.optInt("context_length"),
                    (p?.optString("prompt")?.toDoubleOrNull() ?: 0.0) * 1e6,
                    (p?.optString("completion")?.toDoubleOrNull() ?: 0.0) * 1e6,
                    vision = m.optJSONObject("architecture")?.optJSONArray("input_modalities")
                        ?.let { a -> (0 until a.length()).any { a.optString(it) == "image" } } ?: false)
            }.filter { !it.id.endsWith(":batch") }      // batch variants don't stream
        }
    }
}
