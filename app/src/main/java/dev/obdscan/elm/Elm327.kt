package dev.obdscan.elm

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

class ElmTimeoutException(cmd: String) : IOException("Adapter did not answer '$cmd'")

/**
 * ELM327 command layer: one command at a time, reads until the '>' prompt.
 * Configured for headers off + spaces off, so responses look like "410C1AF8".
 */
/** User-selectable adapter behaviour (Settings → Advanced). */
data class ElmOptions(
    /** ATSP value: 0 = automatic search, 1..C = force one protocol (see [Elm327.PROTOCOLS]). */
    val protocol: Int = 0,
    /** Longer ECU timeout (ATST FF ≈ 1 s) and doubled app-side timeouts, for slow / old ECUs. */
    val slowEcu: Boolean = false,
)

class Elm327(private val transport: ObdTransport, private val options: ElmOptions = ElmOptions()) {
    private val timeoutFactor = if (options.slowEcu) 2 else 1

    private val mutex = Mutex()

    var version: String = ""; private set
    /** ELM protocol number from ATDPN (1..C). 6–9 = ISO 15765-4 CAN. */
    var protocolNumber: Int = 0; private set
    val isCan: Boolean get() = protocolNumber in 6..12
    val protocolName: String get() = PROTOCOLS[protocolNumber] ?: "Unknown"

    suspend fun initialize() {
        transport.open()
        delay(200)
        drain()
        send("ATZ", timeoutMs = 4000)      // full reset (also prints the banner)
        delay(300)
        drain()
        send("ATE0")                        // echo off
        send("ATL0")                        // linefeeds off
        send("ATS0")                        // spaces off -> faster
        send("ATH0")                        // headers off
        send("ATAT1")                       // adaptive timing
        if (options.slowEcu) send("ATSTFF") // max ECU response timeout (255 × 4 ms)
        send("ATSP" + options.protocol.coerceIn(0, 12).toString(16).uppercase())   // 0 = automatic search
        version = send("ATI").lineSequence().firstOrNull { it.contains("ELM", true) } ?: "ELM327"

        // The first real request triggers the protocol search, which can take several seconds.
        val probe = send("0100", timeoutMs = 15_000)
        if (probe.contains("UNABLE TO CONNECT") || probe.contains("NO DATA") && !probe.contains("41")) {
            throw IOException("Adapter OK, but the car did not answer. Is the ignition on?" +
                if (options.protocol != 0) " (Protocol is forced to ${protocolLabel(options.protocol)} – try Automatic.)" else "")
        }
        protocolNumber = send("ATDPN").trim().removePrefix("A").take(1).toIntOrNull(16) ?: 0
    }

    /** Sends [cmd] and returns the cleaned response (echo, prompt, SEARCHING... removed). */
    suspend fun send(cmd: String, timeoutMs: Long = 2_500): String = mutex.withLock {
        val timeoutMs = timeoutMs * timeoutFactor
        // Throw away a late answer left over from a cancelled request, otherwise every
        // following reply would be shifted by one (live data would show nothing).
        drain()
        transport.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder()
        val buf = ByteArray(512)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val n = transport.readAvailable(buf)
            if (n > 0) {
                sb.append(String(buf, 0, n, Charsets.US_ASCII))
                if (sb.indexOf(">") >= 0) break
            } else {
                if (System.currentTimeMillis() > deadline) throw ElmTimeoutException(cmd)
                delay(4)
            }
        }
        clean(sb.toString(), cmd)
    }

    fun close() = transport.close()

    private suspend fun drain() {
        val buf = ByteArray(512)
        while (transport.readAvailable(buf) > 0) delay(10)
    }

    private fun clean(raw: String, cmd: String): String =
        raw.replace(">", "")
            .split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.equals(cmd, ignoreCase = true) }                 // echo (before ATE0)
            .filterNot { it.startsWith("SEARCHING", true) || it.startsWith("BUS INIT", true) }
            .joinToString("\n")

    companion object {
        val PROTOCOLS = mapOf(
            1 to "SAE J1850 PWM",
            2 to "SAE J1850 VPW",
            3 to "ISO 9141-2",
            4 to "ISO 14230-4 KWP (5 baud init)",
            5 to "ISO 14230-4 KWP (fast init)",
            6 to "ISO 15765-4 CAN (11 bit, 500 kbaud)",
            7 to "ISO 15765-4 CAN (29 bit, 500 kbaud)",
            8 to "ISO 15765-4 CAN (11 bit, 250 kbaud)",
            9 to "ISO 15765-4 CAN (29 bit, 250 kbaud)",
            10 to "SAE J1939 CAN",
            11 to "User1 CAN",
            12 to "User2 CAN",
        )

        fun protocolLabel(n: Int) = if (n == 0) "Automatic" else PROTOCOLS[n] ?: "Protocol $n"

        /** Errors the ELM prints instead of data. */
        val ERRORS = listOf("UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUS BUSY", "DATA ERROR",
            "FB ERROR", "LV RESET", "STOPPED", "BUFFER FULL", "ERR")
    }
}
