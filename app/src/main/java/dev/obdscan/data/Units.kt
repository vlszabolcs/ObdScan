package dev.obdscan.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Display units. Everything is recorded, stored, exported and sent to AI clients in SI/metric;
 * only what the person reads on screen is converted. [imperial] is Compose snapshot state, so
 * every screen that shows a value recomposes when it changes.
 */
object Units {
    var imperial by mutableStateOf(false)

    /** Metric unit → imperial unit and conversion. Units not listed (%, V, rpm, g/s, λ …) stay as they are. */
    private val table: Map<String, Pair<String, (Double) -> Double>> = mapOf(
        "km/h" to ("mph" to { v: Double -> v * 0.621371 }),
        "km" to ("mi" to { v: Double -> v * 0.621371 }),
        "m" to ("ft" to { v: Double -> v * 3.28084 }),
        "°C" to ("°F" to { v: Double -> v * 9 / 5 + 32 }),
        "kPa" to ("psi" to { v: Double -> v * 0.145038 }),
        "L/h" to ("gal/h" to { v: Double -> v * 0.264172 }),
        "Nm" to ("lb·ft" to { v: Double -> v * 0.737562 }),
    )

    /** Value and unit label to show for a metric [value] in [unit]. */
    fun convert(value: Double, unit: String, imperial: Boolean = this.imperial): Pair<Double, String> {
        if (!imperial) return value to unit
        val (u, f) = table[unit] ?: return value to unit
        return f(value) to u
    }

    fun unit(unit: String, imperial: Boolean = this.imperial): String =
        if (imperial) table[unit]?.first ?: unit else unit

    /** e.g. "12.3 km" / "7.6 mi" */
    fun distance(meters: Double, decimals: Int = 1): String {
        val (v, u) = convert(meters / 1000, "km")
        return "%.${decimals}f %s".format(java.util.Locale.US, v, u)
    }

    /** e.g. "52 km/h" / "32 mph" from m/s */
    fun speed(metersPerSecond: Double): String {
        val (v, u) = convert(metersPerSecond * 3.6, "km/h")
        return "%.0f %s".format(java.util.Locale.US, v, u)
    }
}
