package dev.obdscan.elm

import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

/**
 * Simulates an adapter + car from a [RawLog] recording.
 *
 * Every command is answered with what the real adapter answered to the same command. When a
 * command was recorded several times (live data), the answers are played back in recorded order
 * and wrap around at the end, so charts move the way they did in the car.
 */
class ReplayTransport(
    override val name: String,
    exchanges: List<RawLog.Exchange>,
    /** Recorded answer times are kept (capped) so timing-sensitive code sees realistic delays. */
    private val maxDelayMs: Long = 1_500,
) : ObdTransport {

    constructor(file: File) : this("Replay: ${file.nameWithoutExtension}", RawLog.parse(file))

    private val answers: Map<String, List<RawLog.Exchange>> = exchanges.groupBy { it.command }
    private val next = HashMap<String, Int>()
    private val pending = ArrayDeque<Byte>()

    val commandCount: Int get() = answers.size

    override suspend fun open() {
        if (answers.isEmpty()) throw IOException("The recording contains no adapter traffic")
        delay(100)
    }

    override suspend fun write(data: ByteArray) {
        val cmd = RawLog.normalize(String(data, Charsets.ISO_8859_1))
        if (cmd.isEmpty()) return
        val ex = lookup(cmd)
        val reply = when {
            ex != null -> ex.response.let { if (it.contains('>')) it else "$it\r\r>" }
            cmd.startsWith("AT") -> "OK\r\r>"
            else -> "NO DATA\r\r>"
        }
        delay((ex?.latencyMs ?: 20).coerceIn(5, maxDelayMs))
        synchronized(pending) { reply.toByteArray(Charsets.ISO_8859_1).forEach { pending.addLast(it) } }
    }

    /** Next recorded answer for [cmd]. Also matches with/without the CAN response-count suffix ("010C" vs "010C1"). */
    private fun lookup(cmd: String): RawLog.Exchange? {
        val key = when {
            cmd in answers -> cmd
            cmd.length == 5 && cmd.startsWith("01") && cmd.endsWith("1") && cmd.dropLast(1) in answers -> cmd.dropLast(1)
            cmd.length == 4 && cmd.startsWith("01") && "${cmd}1" in answers -> "${cmd}1"
            else -> return null
        }
        val list = answers.getValue(key)
        synchronized(next) {
            val i = next[key] ?: 0
            next[key] = (i + 1) % list.size
            return list[i]
        }
    }

    override suspend fun readAvailable(buffer: ByteArray): Int = synchronized(pending) {
        var i = 0
        while (i < buffer.size && pending.isNotEmpty()) buffer[i++] = pending.removeFirst()
        i
    }

    override fun close() {}
}
