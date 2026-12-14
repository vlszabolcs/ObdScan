package dev.obdscan.ai

import dev.obdscan.ui.ChatMsg
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class StoredChat(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<ChatMsg>,
)

data class ChatSummary(val id: String, val title: String, val updatedAt: Long, val count: Int, val preview: String)

/**
 * Local AI chat history: one small JSON file per chat in app-private storage. Only what the
 * person typed and the model answered is stored, plus the data block sent with a message (so a cloud model keeps it in follow-ups).
 */
class ChatStore(private val dir: File, private val images: ChatImages? = null) {

    init { dir.mkdirs() }

    private fun file(id: String) = File(dir, "$id.json")

    fun list(): List<ChatSummary> = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { decode(f.readText()) }.getOrNull() }
        .map { c ->
            ChatSummary(c.id, c.title, c.updatedAt, c.messages.size,
                c.messages.lastOrNull { !it.fromUser }?.text?.let(::oneLine)?.take(90).orEmpty())
        }
        .sortedByDescending { it.updatedAt }

    fun load(id: String): StoredChat? = file(id).takeIf { it.exists() }?.let { runCatching { decode(it.readText()) }.getOrNull() }

    fun save(chat: StoredChat) {
        // Write-then-rename so a crash mid-write never leaves a broken file.
        val tmp = File(dir, "${chat.id}.tmp")
        tmp.writeText(encode(chat))
        tmp.renameTo(file(chat.id))
    }

    /** Deletes the chat and the photos attached to it. */
    fun delete(id: String) {
        load(id)?.let { c -> images?.delete(c.messages.flatMap { it.images }) }
        file(id).delete()
    }

    fun rename(id: String, title: String) {
        load(id)?.let { save(it.copy(title = title.trim().ifEmpty { it.title })) }
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        /** Chat title from the first question: one line, at most 48 characters. */
        fun titleFrom(text: String): String {
            val t = oneLine(text)
            return when {
                t.isEmpty() -> "New chat"
                t.length <= 48 -> t
                else -> t.take(47).substringBeforeLast(' ').ifEmpty { t.take(47) } + "…"
            }
        }

        /**
         * The model's own memory is gone when an old chat is reopened (or after Stop). Its last
         * turns are sent along with the next question instead – newest first kept, to fit the
         * small context window of on-device models.
         */
        fun recap(messages: List<ChatMsg>, maxChars: Int = 2_500): String {
            val lines = ArrayList<String>()
            var used = 0
            for (m in messages.asReversed()) {
                if (m.text.isBlank()) continue
                val photo = if (m.images.isNotEmpty()) "[sent a photo] " else ""
                val line = (if (m.fromUser) "User: " else "Assistant: ") + photo + oneLine(m.text).take(600)
                if (used + line.length > maxChars) break
                lines += line; used += line.length + 1
            }
            return lines.asReversed().joinToString("\n")
        }

        private fun oneLine(s: String) = s.replace("**", "").replace(Regex("\\s+"), " ").trim()

        fun encode(c: StoredChat): String = JSONObject()
            .put("v", 1).put("id", c.id).put("title", c.title)
            .put("created", c.createdAt).put("updated", c.updatedAt)
            .put("messages", JSONArray().apply {
                c.messages.forEach { m ->
                    put(JSONObject().put("user", m.fromUser).put("text", m.text).put("data", m.attachedData)
                        .apply {
                            m.dataLabel?.let { put("label", it) }; m.context?.let { put("ctx", it) }
                            if (m.images.isNotEmpty()) put("img", JSONArray(m.images))
                        })
                }
            }).toString()

        fun decode(json: String): StoredChat {
            val o = JSONObject(json)
            val arr = o.getJSONArray("messages")
            val msgs = (0 until arr.length()).map { i ->
                val m = arr.getJSONObject(i)
                ChatMsg(m.getBoolean("user"), m.getString("text"), attachedData = m.optBoolean("data"),
                    dataLabel = m.optString("label").ifEmpty { null }, context = m.optString("ctx").ifEmpty { null },
                    images = m.optJSONArray("img")?.let { a -> (0 until a.length()).map(a::getString).filter(ChatImages::isValidName) }.orEmpty())
            }
            return StoredChat(o.getString("id"), o.optString("title", "Chat"), o.getLong("created"), o.getLong("updated"), msgs)
        }
    }
}
