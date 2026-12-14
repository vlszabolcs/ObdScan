package dev.obdscan.ai

import dev.obdscan.data.CarProfile
import dev.obdscan.data.Trip
import dev.obdscan.data.TripExport
import dev.obdscan.data.TripLocation
import dev.obdscan.data.TripSample
import dev.obdscan.obd.Pids
import dev.obdscan.ui.components.format
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Condenses a recorded trip into a short plain-text block for the LLM: per-sensor statistics,
 * a coarse timeline and notable events. Raw rows would not fit a small on-device model's context.
 */
object TripSummary {

    private const val RPM = 0x0C
    private const val SPEED = 0x0D
    private const val COOLANT = 0x05
    private const val STFT1 = 0x06
    private const val LTFT1 = 0x07

    fun build(trip: Trip, samples: List<TripSample>, locations: List<TripLocation>, car: CarProfile? = null,
              locale: Locale = Locale.US): String = buildString {
        val start = trip.startedAt
        val end = trip.endedAt ?: (samples.lastOrNull()?.t ?: start)
        val durS = (end - start) / 1000.0
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", locale).format(Date(start))
        appendLine("RECORDED TRIP #${trip.id}: started $date, duration ${clock(durS)}, VIN ${trip.vin ?: "unknown"}")
        car?.let { appendLine("Car profile: ${it.description()}") }

        val dist = trip.distanceM ?: TripExport.distanceMeters(locations)
        if (dist != null) appendLine(String.format(Locale.US, "Distance (GPS): %.1f km", dist / 1000))
        else if (locations.isEmpty()) appendLine("No GPS track recorded.")

        val byPid = samples.groupBy { it.pid }
        if (byPid.isEmpty()) { appendLine("No sensor readings were recorded."); return@buildString }

        // Driving profile from vehicle speed + RPM.
        byPid[SPEED]?.let { sp ->
            val moving = sp.filter { it.value > 3 }
            val idleS = timeWhere(byPid[RPM]) { it > 300 } .let { running ->
                // idle = engine running while the car stands still (sample-to-sample approximation)
                timeWhere(sp) { it <= 3 }.coerceAtMost(running)
            }
            appendLine(String.format(Locale.US, "Driving: max speed %.0f km/h, average while moving %.0f km/h, standing/idling about %s",
                sp.maxOf { it.value }, if (moving.isEmpty()) 0.0 else moving.map { it.value }.average(), clock(idleS)))
        }

        appendLine("Sensors (min / average / max, ${samples.size} readings):")
        byPid.toSortedMap().forEach { (id, list) ->
            val pid = Pids.byId[id]
            val name = pid?.short ?: "PID %02X".format(id)
            val unit = pid?.unit.orEmpty()
            fun f(v: Double) = pid?.format(v) ?: String.format(Locale.US, "%.2f", v)
            appendLine("- $name: ${f(list.minOf { it.value })} / ${f(list.map { it.value }.average())} / ${f(list.maxOf { it.value })} $unit".trimEnd())
        }

        // Coarse timeline of the main values (8 equal slices).
        val key = listOf(SPEED, RPM, COOLANT, Pids.BATTERY_ID).filter { byPid[it] != null }
        if (key.isNotEmpty() && durS >= 60) {
            appendLine("Timeline (average per slice):")
            val slices = 8
            for (i in 0 until slices) {
                val a = start + (end - start) * i / slices
                val b = start + (end - start) * (i + 1) / slices
                val parts = key.mapNotNull { id ->
                    val vs = byPid[id]!!.filter { it.t in a until b }.map { it.value }
                    if (vs.isEmpty()) null else "${Pids.byId[id]?.short ?: id} ${Pids.byId[id]?.format(vs.average())}"
                }
                if (parts.isNotEmpty()) appendLine("  ${clock((a - start) / 1000.0)}–${clock((b - start) / 1000.0)}: ${parts.joinToString(", ")}")
            }
        }

        val events = events(byPid, start)
        appendLine(if (events.isEmpty()) "Notable events: none detected by the app's simple checks."
            else "Notable events:\n" + events.joinToString("\n") { "- $it" })
    }.trim()

    /** Threshold checks the app can do itself; the model interprets them. */
    fun events(byPid: Map<Int, List<TripSample>>, start: Long): List<String> {
        val out = mutableListOf<String>()
        fun at(t: Long) = clock((t - start) / 1000.0)

        byPid[COOLANT]?.let { c ->
            c.firstOrNull { it.value >= 105 }?.let { out += "Coolant reached ${it.value.toInt()} °C at ${at(it.t)} (max ${c.maxOf { s -> s.value }.toInt()} °C) – possible overheating" }
            val last = c.last().value
            if (c.size > 10 && last < 70 && (c.last().t - c.first().t) > 15 * 60_000)
                out += "Coolant still only ${last.toInt()} °C after ${clock((c.last().t - c.first().t) / 1000.0)} – thermostat may be stuck open"
        }
        byPid[RPM]?.firstOrNull { it.value >= 5000 }?.let { out += "Engine above 5000 rpm at ${at(it.t)}" }
        byPid[Pids.BATTERY_ID]?.let { b ->
            val running = b.filter { it.value > 13.0 }
            if (running.isEmpty() && b.size > 5) out += "12 V never above 13.0 V – alternator may not be charging (or engine was off)"
            b.firstOrNull { it.value > 15.0 }?.let { out += "12 V reached ${"%.1f".format(Locale.US, it.value)} V at ${at(it.t)} – overcharging" }
            b.minByOrNull { it.value }?.takeIf { it.value < 11.8 }?.let { out += "12 V dropped to ${"%.1f".format(Locale.US, it.value)} V at ${at(it.t)}" }
        }
        // Total fuel trim (short + long) outside ±15 % on average means a lean or rich mixture.
        val st = byPid[STFT1]; val lt = byPid[LTFT1]
        if (st != null && lt != null) {
            val total = st.map { it.value }.average() + lt.map { it.value }.average()
            if (abs(total) > 15) out += String.format(Locale.US, "Bank 1 total fuel trim averages %+.0f %% – running %s",
                total, if (total > 0) "lean (ECU adding fuel)" else "rich (ECU removing fuel)")
        } else if (lt != null) {
            val avg = lt.map { it.value }.average()
            if (abs(avg) > 10) out += String.format(Locale.US, "Long-term fuel trim B1 averages %+.0f %%", avg)
        }
        return out
    }

    /** Seconds the value satisfied [cond], counting each sample until the next one (gaps over 30 s ignored). */
    private fun timeWhere(list: List<TripSample>?, cond: (Double) -> Boolean): Double {
        if (list == null || list.size < 2) return 0.0
        return list.zipWithNext().sumOf { (a, b) ->
            val dt = (b.t - a.t) / 1000.0
            if (cond(a.value) && dt <= 30) dt else 0.0
        }
    }

    fun clock(s: Double): String {
        val t = s.toLong().coerceAtLeast(0)
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
    }
}
