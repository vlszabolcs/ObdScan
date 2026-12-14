package dev.obdscan.obd

import android.content.Context

/** Looks up DTC descriptions from assets/dtc_generic.csv. */
class DtcDictionary(private val context: Context) {

    private val map: Map<String, String> by lazy {
        context.assets.open("dtc_generic.csv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }
                .mapNotNull { line ->
                    val i = line.indexOf(',')
                    if (i < 0) null else line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim()
                }
                .toMap()
        }
    }

    fun describe(code: String): String = map[code] ?: fallback(code)

    private fun fallback(code: String): String {
        val system = when (code.firstOrNull()) {
            'P' -> "Powertrain"; 'C' -> "Chassis"; 'B' -> "Body"; else -> "Network"
        }
        val generic = code.getOrNull(1) == '0' || (code.startsWith("P2")) || code.startsWith("U3")
        return if (generic) "$system code (generic, not in the built-in list)"
        else "$system code – manufacturer specific, look it up for your make"
    }
}
