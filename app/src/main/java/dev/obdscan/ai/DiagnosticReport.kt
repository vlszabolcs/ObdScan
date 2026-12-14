package dev.obdscan.ai

import dev.obdscan.obd.DtcDictionary
import dev.obdscan.obd.ObdSession
import dev.obdscan.obd.Pids
import dev.obdscan.obd.Sample
import dev.obdscan.DiagState
import dev.obdscan.data.CarProfile
import dev.obdscan.ui.components.format

/**
 * Turns everything the scanner knows into a compact plain-text block for the LLM.
 * Kept short on purpose: small on-device models have a limited context window.
 */
object DiagnosticReport {

    fun build(
        session: ObdSession,
        diag: DiagState,
        live: Map<Int, List<Sample>>,
        dictionary: DtcDictionary,
        car: CarProfile? = null,
    ): String = buildString {
        appendLine("Vehicle: VIN ${session.vin ?: car?.vin ?: "unknown"}, connected: ${session.isConnected}")
        car?.let { appendLine("Car profile: ${it.description()}") }

        val r = diag.readiness
        if (r != null) {
            appendLine("Check-engine light (MIL): ${if (r.milOn) "ON" else "OFF"}, ECU reports ${r.dtcCount} confirmed DTC(s), " +
                if (r.compressionIgnition) "diesel engine" else "petrol engine")
        }

        val d = diag.dtcs
        if (d == null) {
            appendLine("Fault codes: not scanned yet.")
        } else {
            fun codes(list: List<String>) =
                if (list.isEmpty()) "none" else list.joinToString("; ") { "$it (${dictionary.describe(it)})" }
            appendLine("Stored DTCs: ${codes(d.stored)}")
            appendLine("Pending DTCs: ${codes(d.pending)}")
            appendLine("Permanent DTCs: ${codes(d.permanent)}")
        }

        diag.freezeFrame?.let { ff ->
            appendLine("Freeze frame (when ${ff.dtc} was set): " +
                ff.values.joinToString(", ") { (pid, v) -> "${pid.short} ${pid.format(v)} ${pid.unit}" })
        }

        r?.let {
            val incomplete = it.monitors.filter { m -> !m.complete }.map { m -> m.name }
            appendLine("Readiness monitors not complete: ${if (incomplete.isEmpty()) "none" else incomplete.joinToString(", ")}")
        }

        diag.mode06?.let { tests ->
            val failed = tests.filter { !it.passed }
            appendLine("Mode 06 on-board tests: ${tests.size} run, ${failed.size} failed" +
                if (failed.isEmpty()) "" else ": " + failed.joinToString("; ") {
                    "OBDMID %02X TID %02X value %.3f %s (limits %.3f–%.3f)".format(it.mid, it.tid, it.value, it.unit, it.min, it.max)
                })
        }

        val snapshot = live.mapNotNull { (id, samples) ->
            val pid = Pids.byId[id] ?: return@mapNotNull null
            if (samples.isEmpty()) return@mapNotNull null
            val last = samples.last().v
            val lo = samples.minOf { it.v }
            val hi = samples.maxOf { it.v }
            "${pid.short} ${pid.format(last)} ${pid.unit} (last minute ${pid.format(lo)}–${pid.format(hi)})"
        }
        appendLine("Live data: ${if (snapshot.isEmpty()) "none recorded" else snapshot.joinToString(", ")}")
    }.trim()
}
