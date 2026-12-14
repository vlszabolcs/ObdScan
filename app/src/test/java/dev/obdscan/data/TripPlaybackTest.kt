package dev.obdscan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripPlaybackTest {
    private val t0 = 1_765_000_000_000L
    private val trip = Trip(id = 1, startedAt = t0, endedAt = t0 + 10_000, vin = null, pids = "13,12")
    private val p = TripPlayback(
        trip,
        samples = listOf(
            TripSample(tripId = 1, t = t0 + 1_000, pid = 0x0C, value = 800.0),
            TripSample(tripId = 1, t = t0 + 3_000, pid = 0x0C, value = 2000.0),
            TripSample(tripId = 1, t = t0 + 2_000, pid = 0x0D, value = 30.0),
        ),
        locations = listOf(
            TripLocation(tripId = 1, t = t0 + 2_000, lat = 47.0, lon = 19.0, speed = 10f),
            TripLocation(tripId = 1, t = t0 + 4_000, lat = 47.001, lon = 19.0, speed = 20f),
        ),
    )

    @Test fun last_at_or_before() {
        val a = longArrayOf(10, 20, 30)
        assertEquals(-1, TripPlayback.lastAtOrBefore(a, 5))
        assertEquals(0, TripPlayback.lastAtOrBefore(a, 10))
        assertEquals(1, TripPlayback.lastAtOrBefore(a, 29))
        assertEquals(2, TripPlayback.lastAtOrBefore(a, 99))
    }

    @Test fun value_holds_last_reading() {
        assertNull(p.valueAt(0x0C, t0 + 500))
        assertEquals(800.0, p.valueAt(0x0C, t0 + 2_999)!!, 0.0)
        assertEquals(2000.0, p.valueAt(0x0C, t0 + 9_000)!!, 0.0)
        assertEquals(listOf(0x0D, 0x0C), p.pids)                       // recorded order
        assertEquals(1, p.samplesBetween(0x0C, t0 + 2_000, t0 + 5_000).size)
    }

    @Test fun position_interpolates_and_heads_north() {
        val mid = p.positionAt(t0 + 3_000)!!
        assertEquals(47.0005, mid.lat, 1e-9)
        assertEquals(54.0, mid.speedKmh!!, 1e-6)                       // 15 m/s
        assertEquals(0f, mid.bearing!!, 0.01f)
        assertEquals(47.0, p.positionAt(t0)!!.lat, 0.0)                // before first fix: start point
        assertEquals(47.001, p.positionAt(t0 + 9_000)!!.lat, 0.0)      // after last fix: end point
    }

    @Test fun color_values() {
        assertEquals(listOf(36.0, 72.0), p.colorValues(TripPlayback.GPS_SPEED).map { Math.round(it!!).toDouble() })
        assertEquals(listOf(800.0, 2000.0), p.colorValues(0x0C))
    }
}
