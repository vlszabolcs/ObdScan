package dev.obdscan.elm

import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Simulated ELM327 on an ISO 15765-4 CAN car. Lets you develop on the emulator / sofa.
 * Answers in the same format as a real adapter with ATE0 ATS0 ATH0 (no echo, no spaces, no headers).
 */
class DemoTransport : ObdTransport {
    override val name = "Demo car (simulated)"

    private val pending = ArrayDeque<Byte>()
    private val start = System.currentTimeMillis()
    private var dtcsCleared = false

    private fun t() = (System.currentTimeMillis() - start) / 1000.0

    /** Raw data bytes per Mode 01 PID (the inverse of the formulas in Pids.kt). */
    private val pidData: Map<Int, () -> IntArray> = mapOf(
        0x04 to { intArrayOf(clamp(60 + 50 * sin(t() / 3))) },
        0x05 to { intArrayOf(clamp(40 + min(90.0, 20 + t() * 1.5))) },          // warms up to 90 °C
        0x06 to { intArrayOf(clamp(128 + 6 * sin(t() * 2))) },
        0x07 to { intArrayOf(131) },
        0x0B to { intArrayOf(clamp(45 + 40 * sin(t() / 3))) },
        0x0C to { word(rpm() * 4) },
        0x0D to { intArrayOf(clamp(max(0.0, 60 + 45 * sin(t() / 10)))) },
        0x0E to { intArrayOf(clamp(140 + 12 * sin(t() / 2))) },
        0x0F to { intArrayOf(65) },
        0x10 to { word(rpm() * 0.6) },
        0x11 to { intArrayOf(clamp(40 + 35 * sin(t() / 3))) },
        0x14 to { intArrayOf(clamp(90 + 80 * sin(t() * 3)), 0xFF) },
        0x15 to { intArrayOf(140, 0xFF) },
        0x1F to { word(t()) },
        0x21 to { word(12.0) },
        0x2F to { intArrayOf(170) },
        0x33 to { intArrayOf(101) },
        0x42 to { word(13800 + 150 * sin(t())) },
        0x46 to { intArrayOf(48) },
        0x2E to { intArrayOf(clamp(51 + 20 * sin(t() / 5))) },
        0x30 to { intArrayOf(3) },
        0x31 to { word(412.0) },
        0x32 to { signedWord(-800 + 100 * sin(t() / 7)) },                    // −200 Pa ×4
        0x34 to { word(lambdaUpstream() * 32768) + word((128 + 0.05 * sin(t() * 3)) * 256) },
        0x3C to { word((min(650.0, 200 + t() * 8) + 40) * 10) },             // cat heats up
        0x3E to { word((min(520.0, 150 + t() * 6) + 40) * 10) },
        0x43 to { word((35 + 25 * sin(t() / 3)) * 255 / 100) },
        0x44 to { word(32768.0) },                                           // λ 1.00
        0x45 to { intArrayOf(clamp(25 + 35 * sin(t() / 3))) },
        0x47 to { intArrayOf(clamp(50 + 35 * sin(t() / 3))) },
        0x49 to { intArrayOf(clamp(40 + 40 * sin(t() / 3))) },
        0x4A to { intArrayOf(clamp(20 + 20 * sin(t() / 3))) },
        0x4C to { intArrayOf(clamp(38 + 35 * sin(t() / 3))) },
        0x4D to { word(34.0) },
        0x4E to { word(1260.0) },
        0x5C to { intArrayOf(clamp(40 + min(95.0, 15 + t()))) },
        0x5E to { word((1.2 + 4 * max(0.0, sin(t() / 3) + 0.3)) * 20) },
        0x61 to { intArrayOf(clamp(155 + 25 * sin(t() / 3))) },
        0x62 to { intArrayOf(clamp(153 + 25 * sin(t() / 3))) },
        0x63 to { word(250.0) },
        0x8E to { intArrayOf(133) },
        0xA6 to { dword(1_234_567 + t() * 0.2) },                            // 123 456.7 km
    )

    private fun rpm() = 1800 + 1300 * sin(t() / 3) + 100 * sin(t() * 1.7)
    private fun lambdaUpstream() = 1 + 0.03 * sin(t() * 3)
    private fun signedWord(v: Double): IntArray { val x = v.roundToInt() and 0xFFFF; return intArrayOf(x shr 8, x and 0xFF) }
    private fun dword(v: Double): IntArray { val x = v.toLong(); return IntArray(4) { ((x shr (24 - 8 * it)) and 0xFF).toInt() } }
    private fun clamp(v: Double) = v.roundToInt().coerceIn(0, 255)
    private fun word(v: Double): IntArray { val x = v.roundToInt().coerceIn(0, 65535); return intArrayOf(x shr 8, x and 0xFF) }

    override suspend fun open() { delay(400) }

    override suspend fun write(data: ByteArray) {
        val cmd = String(data, Charsets.US_ASCII).trim().uppercase().replace(" ", "")
        delay(25) // typical CAN round trip
        val reply = respond(cmd)
        synchronized(pending) { "$reply\r\r>".toByteArray(Charsets.US_ASCII).forEach { pending.addLast(it) } }
    }

    override suspend fun readAvailable(buffer: ByteArray): Int = synchronized(pending) {
        var i = 0
        while (i < buffer.size && pending.isNotEmpty()) buffer[i++] = pending.removeFirst()
        i
    }

    override fun close() {}

    private fun hex(vararg b: Int) = b.joinToString("") { "%02X".format(it and 0xFF) }

    private fun bitmask(base: Int, ids: Collection<Int>, hasNext: Boolean): String {
        var mask = 0L
        for (id in ids) if (id in base + 1..base + 32) mask = mask or (1L shl (32 - (id - base)))
        if (hasNext) mask = mask or 1L
        return "%08X".format(mask)
    }

    private fun respond(cmd: String): String {
        if (cmd.startsWith("AT")) return when {
            cmd == "ATZ" -> "ELM327 v1.5"
            cmd == "ATI" -> "ELM327 v1.5"
            cmd == "ATDPN" -> "A6"
            cmd == "ATRV" -> String.format(java.util.Locale.US, "%.1fV", 13.8 + 0.1 * sin(t()))
            else -> "OK"
        }
        // CAN "response count" suffix, e.g. 010C1
        val c = if (cmd.length == 5 && cmd.startsWith("01")) cmd.substring(0, 4) else cmd
        val pids = pidData.keys + 0x01                                        // 01 = readiness, answered below
        return when {
            // "Supported PIDs" requests 0100, 0120, … 01E0: the bitmask is derived from pidData.
            c.startsWith("01") && c.length == 4 && c.substring(2).toIntOrNull(16)?.rem(0x20) == 0 -> {
                val base = c.substring(2).toInt(16)
                if (pids.none { it > base }) "NO DATA"
                else "41" + hex(base) + bitmask(base, pids, hasNext = pids.any { it > base + 0x20 })
            }
            c == "0101" -> if (dtcsCleared) "41010007E5FF" else "41018207E504" // MIL on, 2 DTCs, EVAP incomplete
            c.startsWith("01") && c.length == 4 -> {
                val pid = c.substring(2).toInt(16)
                pidData[pid]?.let { "41" + hex(pid) + hex(*it()) } ?: "NO DATA"
            }
            c == "03" -> if (dtcsCleared) "4300" else "430201330420"            // P0133, P0420
            c == "07" -> if (dtcsCleared) "4700" else "47010171"                // pending P0171
            c == "0A" -> "4A010133"                                              // permanent P0133
            c == "04" -> { dtcsCleared = true; "44" }
            c == "0202" -> if (dtcsCleared) "4202000000" else "4202000133"     // freeze frame caused by P0133
            c.startsWith("02") && c.length == 6 -> {
                val pid = c.substring(2, 4).toInt(16)
                if (dtcsCleared) "NO DATA" else pidData[pid]?.let { "42" + hex(pid) + "00" + hex(*it()) } ?: "NO DATA"
            }
            c == "0600" -> "4600" + bitmask(0x00, listOf(0x01), hasNext = true)
            c == "0620" -> "4620" + bitmask(0x20, listOf(0x21), hasNext = false)
            // O2 sensor B1S1: two tests, UASID 0x0A (0.122 mV)
            c == "0601" -> "46" + hex(0x01, 0x01, 0x0A, 0x1B, 0x58, 0x16, 0x00, 0x20, 0x00) +
                                    hex(0x01, 0x05, 0x10, 0x00, 0x48, 0x00, 0x00, 0x00, 0x96)
            // Catalyst B1: failing on purpose (value > max) to match P0420
            c == "0621" -> "46" + hex(0x21, 0x80, 0x01, 0x00, 0x9C, 0x00, 0x00, 0x00, 0x80)
            c == "0902" -> vinFrames("DEMOVIN0000000001")
            else -> "NO DATA"
        }
    }

    /** ISO-TP multi-frame output exactly like an ELM327 prints it with headers off. */
    private fun vinFrames(vin: String): String {
        val bytes = listOf(0x49, 0x02, 0x01) + vin.map { it.code }
        val sb = StringBuilder("%03X".format(bytes.size))
        var idx = 0
        bytes.chunked(6).firstOrNull()?.let { sb.append("\r0:").append(hex(*it.toIntArray())); idx = 6 }
        var frame = 1
        while (idx < bytes.size) {
            val chunk = bytes.subList(idx, min(idx + 7, bytes.size))
            sb.append("\r").append((frame % 16).toString(16).uppercase()).append(":").append(hex(*chunk.toIntArray()))
            idx += 7; frame++
        }
        return sb.toString()
    }

}
