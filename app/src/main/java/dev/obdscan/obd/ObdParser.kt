package dev.obdscan.obd

/**
 * Pure parsing helpers (no Android dependencies, unit-tested in src/test).
 * Input is ELM327 output with headers OFF; spaces may be on or off.
 */
object ObdParser {

    private val framePrefix = Regex("^[0-9A-F]:")

    private fun isHex(s: String) = s.all { it in '0'..'9' || it in 'A'..'F' }

    /**
     * Splits a response into OBD messages, each starting with the response SID (e.g. 0x41).
     * - one line per ECU / per non-CAN frame -> one message each
     * - ISO-TP multi-frame ("014", "0:...", "1:...") -> joined into one message
     */
    fun messages(raw: String): List<IntArray> {
        val out = mutableListOf<MutableList<Int>>()
        var current: MutableList<Int>? = null
        for (l in raw.uppercase().lines()) {
            var line = l.replace(" ", "").trim()
            if (line.isEmpty()) continue
            val isFrame = framePrefix.containsMatchIn(line)
            val frameIndex = if (isFrame) line[0].digitToInt(16) else -1
            if (isFrame) line = line.substring(2)
            if (!isHex(line) || line.length % 2 == 1) continue   // text, errors, ISO-TP length line
            val bytes = line.chunked(2).map { it.toInt(16) }
            if (isFrame && frameIndex != 0 && current != null) {
                current.addAll(bytes)
            } else {
                current = bytes.toMutableList()
                out += current
            }
        }
        return out.map { it.toIntArray() }
    }

    /** Data bytes after [sid] + [pid] from the first ECU that answered, or null. */
    fun dataFor(raw: String, sid: Int, pid: Int): IntArray? =
        messages(raw).firstOrNull { it.size >= 2 && it[0] == sid && it[1] == pid }
            ?.let { it.copyOfRange(2, it.size) }

    /** "Supported PIDs" bitmask (4 bytes) -> set of ids, OR-ed across all responding ECUs. */
    fun supportedIds(raw: String, sid: Int, base: Int): Set<Int> {
        val result = mutableSetOf<Int>()
        messages(raw).filter { it.size >= 6 && it[0] == sid && it[1] == base }.forEach { m ->
            for (i in 0 until 32) {
                val byte = m[2 + i / 8]
                if ((byte shr (7 - i % 8)) and 1 == 1) result += base + i + 1
            }
        }
        return result
    }

    fun decodeDtc(a: Int, b: Int): String {
        val type = "PCBU"[(a shr 6) and 0x3]
        return "%c%d%X%02X".format(type, (a shr 4) and 0x3, a and 0xF, b)
    }

    /**
     * Mode 03 / 07 / 0A. On CAN the byte after the SID is the DTC count;
     * on older protocols every line is SID + 3 code pairs (padded with 0000).
     */
    fun parseDtcs(raw: String, sid: Int, isCan: Boolean): List<String> {
        val codes = LinkedHashSet<String>()
        for (m in messages(raw)) {
            if (m.isEmpty() || m[0] != sid) continue
            var i = if (isCan) 2 else 1
            while (i + 1 < m.size) {
                if (m[i] != 0 || m[i + 1] != 0) codes += decodeDtc(m[i], m[i + 1])
                i += 2
            }
        }
        return codes.toList()
    }

    // ---------- Readiness (Mode 01 PID 01) ----------

    data class Monitor(val name: String, val complete: Boolean)
    data class Readiness(
        val milOn: Boolean,
        val dtcCount: Int,
        val compressionIgnition: Boolean,
        val monitors: List<Monitor>,
    )

    private infix fun Int.bit(i: Int) = (this shr i) and 1 == 1

    fun parseReadiness(d: IntArray): Readiness {
        val (a, b, c, dd) = listOf(d[0], d[1], d[2], d[3])
        val diesel = b bit 3
        val monitors = mutableListOf<Monitor>()
        listOf("Misfire", "Fuel system", "Comprehensive components").forEachIndexed { i, n ->
            if (b bit i) monitors += Monitor(n, !(b bit (i + 4)))
        }
        val names: Array<String?> = if (!diesel)
            arrayOf("Catalyst", "Heated catalyst", "Evaporative system", "Secondary air",
                "A/C refrigerant", "Oxygen sensor", "Oxygen sensor heater", "EGR / VVT")
        else
            arrayOf("NMHC catalyst", "NOx / SCR", null, "Boost pressure",
                null, "Exhaust gas sensor", "PM filter", "EGR / VVT")
        for (i in 0..7) {
            val n = names[i] ?: continue
            if (c bit i) monitors += Monitor(n, !(dd bit i))
        }
        return Readiness(milOn = a bit 7, dtcCount = a and 0x7F, compressionIgnition = diesel, monitors = monitors)
    }

    // ---------- Mode 06 (CAN only: standardised OBDMID / TID / UASID records) ----------

    data class TestResult(
        val mid: Int, val tid: Int, val uasid: Int,
        val value: Double, val min: Double, val max: Double, val unit: String,
    ) {
        val passed: Boolean get() = value in min..max
    }

    /** Subset of the SAE J1979 Unit-and-Scaling table (0x80+ = signed variant). Unknown -> raw. */
    private val scaling: Map<Int, Pair<Double, String>> = mapOf(
        0x01 to (1.0 to ""), 0x02 to (0.1 to ""), 0x03 to (0.01 to ""), 0x04 to (0.001 to ""),
        0x05 to (0.0000305 to ""), 0x06 to (0.000305 to ""), 0x07 to (0.25 to "rpm"),
        0x08 to (0.01 to "km/h"), 0x09 to (1.0 to "km/h"), 0x0A to (0.122 to "mV"),
        0x0B to (0.001 to "V"), 0x0C to (0.01 to "V"), 0x0D to (0.00390625 to "mA"),
        0x0E to (0.001 to "A"), 0x0F to (0.01 to "A"), 0x10 to (1.0 to "ms"),
        0x11 to (100.0 to "ms"), 0x12 to (1.0 to "s"), 0x13 to (1.0 to "mΩ"),
        0x14 to (1.0 to "Ω"), 0x15 to (1.0 to "kΩ"), 0x16 to (0.1 to "°C"),
        0x17 to (0.01 to "kPa"), 0x24 to (1.0 to "counts"),
    )

    fun scale(uasid: Int, raw: Int): Pair<Double, String> {
        val signed = uasid >= 0x80
        val base = uasid and 0x7F
        val v = if (signed && raw >= 0x8000) raw - 0x10000 else raw
        val (factor, unit) = scaling[base] ?: (1.0 to "raw")
        val offset = if (!signed && base == 0x16) -40.0 else 0.0
        return (v * factor + offset) to unit
    }

    fun parseMode06(raw: String): List<TestResult> {
        val out = mutableListOf<TestResult>()
        for (m in messages(raw)) {
            if (m.isEmpty() || m[0] != 0x46) continue
            var i = 1
            while (i + 9 <= m.size) {
                val mid = m[i]; val tid = m[i + 1]; val u = m[i + 2]
                val (v, unit) = scale(u, m[i + 3] * 256 + m[i + 4])
                val (lo, _) = scale(u, m[i + 5] * 256 + m[i + 6])
                val (hi, _) = scale(u, m[i + 7] * 256 + m[i + 8])
                out += TestResult(mid, tid, u, v, lo, hi, unit)
                i += 9
            }
        }
        return out
    }

    // ---------- Mode 09 VIN ----------

    fun parseVin(raw: String): String? {
        val bytes = messages(raw)
            .filter { it.size > 3 && it[0] == 0x49 && it[1] == 0x02 }
            .flatMap { it.drop(3) }               // skip SID, PID, item count / sequence byte
            .filter { it in 0x20..0x7E }
        val vin = bytes.map { it.toChar() }.joinToString("").trim().takeLast(17)
        return vin.takeIf { it.length == 17 }
    }
}
