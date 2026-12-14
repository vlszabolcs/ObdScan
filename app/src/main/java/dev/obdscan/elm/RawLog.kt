package dev.obdscan.elm

import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug recording of the raw adapter traffic, so a real car can be replayed later on the sofa
 * (or in a unit test) with [ReplayTransport].
 *
 * The log is plain text, one event per line, so it is easy to read, diff and hand-edit:
 * ```
 * # OBD Scan raw log v1
 * 0.000 OPEN
 * 0.231 TX ATZ\r
 * 1.104 RX \r\rELM327 v1.5\r\r>
 * 1.420 TX 010C1\r
 * 1.468 RX 410C1AF8\r\r>
 * ```
 * Time is seconds since the recording started. TX/RX payloads are the exact bytes, escaped:
 * `\r`, `\n`, `\\` and `\xHH` for anything that isn't printable ASCII. RX lines keep the chunk
 * boundaries exactly as Bluetooth delivered them.
 */
object RawLog {
    const val HEADER = "# OBD Scan raw log v1"
    const val EXTENSION = "obdlog"

    fun escape(bytes: ByteArray, len: Int = bytes.size): String = buildString {
        for (i in 0 until len) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b == '\r'.code -> append("\\r")
                b == '\n'.code -> append("\\n")
                b == '\\'.code -> append("\\\\")
                b in 0x20..0x7E -> append(b.toChar())
                else -> append("\\x%02X".format(b))
            }
        }
    }

    fun unescape(s: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'r' -> { out.write('\r'.code); i += 2 }
                    'n' -> { out.write('\n'.code); i += 2 }
                    '\\' -> { out.write('\\'.code); i += 2 }
                    'x' -> {
                        val v = s.substring(i + 2, minOf(i + 4, s.length)).toIntOrNull(16)
                        if (v != null) { out.write(v); i += 4 } else { out.write(c.code); i++ }
                    }
                    else -> { out.write(c.code); i++ }
                }
            } else {
                out.write(c.code); i++
            }
        }
        return out.toByteArray()
    }

    /** One command and everything the adapter answered until the next command. */
    data class Exchange(val command: String, val response: String, val latencyMs: Long)

    /** Same normalisation for recorded and replayed commands: no CR, no spaces, upper case. */
    fun normalize(cmd: String) = cmd.replace("\r", "").replace("\n", "").replace(" ", "").trim().uppercase()

    fun parse(lines: Sequence<String>): List<Exchange> {
        val out = mutableListOf<Exchange>()
        var cmd: String? = null
        var txAt = 0.0
        var lastRxAt = 0.0
        val rx = StringBuilder()
        fun flush() {
            val c = cmd ?: return
            if (c.isNotEmpty()) out += Exchange(c, rx.toString(), Math.round((lastRxAt - txAt) * 1000).coerceAtLeast(0))
            cmd = null; rx.clear()
        }
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split(' ', limit = 3)
            val t = parts[0].toDoubleOrNull() ?: continue
            val payload = parts.getOrElse(2) { "" }
            when (parts.getOrNull(1)) {
                "TX" -> {
                    flush()
                    cmd = normalize(String(unescape(payload), Charsets.ISO_8859_1))
                    txAt = t; lastRxAt = t
                }
                "RX" -> if (cmd != null) {
                    rx.append(String(unescape(payload), Charsets.ISO_8859_1))
                    lastRxAt = t
                }
            }
        }
        flush()
        return out
    }

    fun parse(file: File): List<Exchange> = file.useLines { parse(it) }

    /** Writes the log. Thread-safe; every line is flushed so a crash keeps everything up to it. */
    class Writer(val file: File, transportName: String) {
        private val start = System.nanoTime()
        private val w: BufferedWriter = file.bufferedWriter()

        init {
            w.write("$HEADER\n")
            w.write("# started ${SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())}\n")
            w.write("# transport $transportName\n")
            w.flush()
        }

        @Synchronized fun event(kind: String, payload: String = "") {
            val t = (System.nanoTime() - start) / 1e9
            runCatching {
                w.write(String.format(Locale.US, "%.3f %s%s\n", t, kind, if (payload.isEmpty()) "" else " $payload"))
                w.flush()
            }
        }

        @Synchronized fun close() { runCatching { w.close() } }
    }
}

/** Passes everything through to [inner] and writes every byte to a [RawLog] file. */
class RecordingTransport(
    private val inner: ObdTransport,
    val file: File,
    private val onClosed: (File) -> Unit = {},
) : ObdTransport {
    override val name: String get() = inner.name
    private val log = RawLog.Writer(file, inner.name)
    private var closed = false

    override suspend fun open() {
        log.event("OPEN")
        try { inner.open() } catch (e: Exception) { log.event("ERR", "open: ${e.message}"); throw e }
    }

    override suspend fun write(data: ByteArray) {
        log.event("TX", RawLog.escape(data))
        try { inner.write(data) } catch (e: Exception) { log.event("ERR", "write: ${e.message}"); throw e }
    }

    override suspend fun readAvailable(buffer: ByteArray): Int {
        val n = try { inner.readAvailable(buffer) } catch (e: Exception) { log.event("ERR", "read: ${e.message}"); throw e }
        if (n > 0) log.event("RX", RawLog.escape(buffer, n))
        return n
    }

    override fun close() {
        inner.close()
        synchronized(this) {
            if (closed) return
            closed = true
        }
        log.event("CLOSE")
        log.close()
        onClosed(file)
    }
}
