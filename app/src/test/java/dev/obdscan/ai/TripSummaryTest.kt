package dev.obdscan.ai

import dev.obdscan.data.Trip
import dev.obdscan.data.TripSample
import dev.obdscan.obd.Pids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSummaryTest {
    private val t0 = 1_700_000_000_000L

    /** One sample per second for [secs] seconds. */
    private fun series(pid: Int, secs: Int, v: (Int) -> Double) = (0 until secs).map { TripSample(tripId = 1, t = t0 + it * 1000L, pid = pid, value = v(it)) }

    @Test fun summary_has_stats_timeline_and_events() {
        val secs = 1200
        val samples = series(0x0D, secs) { if (it < 300) 0.0 else 60.0 } +
            series(0x0C, secs) { if (it < 300) 800.0 else 2200.0 } +
            series(0x05, secs) { (40 + it / 10).coerceAtMost(108).toDouble() } +
            series(Pids.BATTERY_ID, secs) { 14.1 }
        val text = TripSummary.build(Trip(id = 1, startedAt = t0, endedAt = t0 + secs * 1000L, vin = "VIN1", pids = "", sampleCount = samples.size),
            samples, emptyList())
        assertTrue(text, text.contains("duration 20:00"))
        assertTrue(text, text.contains("max speed 60 km/h"))
        assertTrue(text, text.contains("standing/idling about 5:00"))
        assertTrue(text, text.contains("Timeline"))
        assertTrue(text, text.contains("Coolant reached 105 °C"))
        assertFalse(text, text.contains("alternator"))
        assertTrue(text.length < 2500)   // fits the small on-device model comfortably
    }

    @Test fun lean_trim_and_no_charging_detected() {
        val by = mapOf(
            0x06 to series(0x06, 60) { 9.0 }, 0x07 to series(0x07, 60) { 10.0 },
            Pids.BATTERY_ID to series(Pids.BATTERY_ID, 60) { 12.3 })
        val ev = TripSummary.events(by, t0)
        assertTrue(ev.toString(), ev.any { it.contains("lean") })
        assertTrue(ev.toString(), ev.any { it.contains("alternator") })
    }

    @Test fun clock_format() {
        assertEquals("0:05", TripSummary.clock(5.0))
        assertEquals("1:02:03", TripSummary.clock(3723.0))
    }
}
