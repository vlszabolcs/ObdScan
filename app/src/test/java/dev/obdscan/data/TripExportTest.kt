package dev.obdscan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory

class TripExportTest {
    private val t0 = 1_765_000_000_000L
    private val trip = Trip(id = 1, startedAt = t0, endedAt = t0 + 10_000, vin = "DEMOVIN0000000001", pids = "12")
    private val samples = listOf(
        TripSample(tripId = 1, t = t0 + 500, pid = 0x0C, value = 1500.0),
        TripSample(tripId = 1, t = t0 + 1_500, pid = 0x0D, value = 50.0),
        TripSample(tripId = 1, t = t0 + 9_000, pid = 0x0C, value = 2500.0),
        TripSample(tripId = 1, t = t0 + 9_500, pid = 0x100, value = 12.6),
    )
    private val locs = listOf(
        TripLocation(tripId = 1, t = t0 + 1_000, lat = 47.4979, lon = 19.0402, altitude = 120.0, speed = 13.9f, accuracy = 4f, satsUsed = 9, satsVisible = 14),
        TripLocation(tripId = 1, t = t0 + 2_000, lat = 47.4988, lon = 19.0402, accuracy = 5f),
        TripLocation(tripId = 1, t = t0 + 3_000, lat = 48.0, lon = 19.0, accuracy = 80f),     // bad fix: no distance
    )

    @Test fun haversine_one_hundredth_degree_latitude() {
        assertEquals(1111.95, TripExport.haversine(47.0, 19.0, 47.01, 19.0), 0.5)
    }

    @Test fun distance_skips_inaccurate_fixes() {
        assertEquals(100.1, TripExport.distanceMeters(locs)!!, 0.5)       // 0.0009° lat
        assertNull(TripExport.distanceMeters(locs.take(1)))
    }

    @Test fun csv_attaches_recent_fix_only() {
        val lines = StringWriter().also { TripExport.writeCsv(it, trip, samples, locs) }.toString().trim().lines()
        assertEquals("timestamp,elapsed_s,pid,name,value,unit,lat,lon,alt_m,gps_speed_kmh", lines[0])
        assertTrue(lines[1], lines[1].endsWith(",,,,"))                                 // before first fix
        assertTrue(lines[2], lines[2].endsWith(",47.4979000,19.0402000,120.0,50.0"))    // 13.9 m/s ≈ 50 km/h
        assertTrue(lines[3], lines[3].endsWith(",,,,"))                                 // last fix is 6 s old
        assertTrue(lines[1], lines[1].contains(",0x0C,"))
    }

    @Test fun csv_battery_row_has_plain_atrv() {
        val last = StringWriter().also { TripExport.writeCsv(it, trip, samples, locs) }.toString().trim().lines().last()
        assertTrue(last, last.contains(",ATRV,"))
    }

    @Test fun gpx_is_valid_xml_with_obd_extensions() {
        val gpx = StringWriter().also { TripExport.writeGpx(it, trip, samples, locs) }.toString()
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(gpx.byteInputStream())
        val pts = doc.getElementsByTagNameNS("http://www.topografix.com/GPX/1/1", "trkpt")
        assertEquals(3, pts.length)
        assertEquals("47.4979000", pts.item(0).attributes.getNamedItem("lat").nodeValue)
        assertTrue(gpx.contains("<obd:RPM unit=\"rpm\">1500.000</obd:RPM>"))
        assertTrue(gpx.contains("<sat>9</sat>"))
    }
}
