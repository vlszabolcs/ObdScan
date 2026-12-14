package dev.obdscan.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdParserTest {

    @Test fun rpm_single_ecu() {
        val d = ObdParser.dataFor("410C1AF8", 0x41, 0x0C)!!
        assertEquals(1726.0, Pids.byId[0x0C]!!.decode(d), 0.01)
    }

    @Test fun spaces_and_two_ecus() {
        val d = ObdParser.dataFor("41 05 7B\n41 05 7C", 0x41, 0x05)!!
        assertEquals(83.0, Pids.byId[0x05]!!.decode(d), 0.01)
    }

    @Test fun supported_pids_bitmask() {
        val ids = ObdParser.supportedIds("4100BE1FA813", 0x41, 0x00)
        assertTrue(0x01 in ids && 0x0C in ids && 0x0D in ids && 0x20 in ids)
        assertFalse(0x02 in ids)
    }

    @Test fun dtc_can() {
        assertEquals(listOf("P0133", "P0420"), ObdParser.parseDtcs("430201330420", 0x43, isCan = true))
    }

    @Test fun dtc_iso9141_padded_lines() {
        val raw = "43 01 33 04 20 00 00\n43 C1 00 00 00 00 00"
        assertEquals(listOf("P0133", "P0420", "U0100"), ObdParser.parseDtcs(raw, 0x43, isCan = false))
    }

    @Test fun vin_can_multiframe() {
        val raw = "014\n0:49020144454D\n1:4F56494E303030\n2:30303030303031"
        assertEquals("DEMOVIN0000000001", ObdParser.parseVin(raw))
    }

    @Test fun readiness_petrol() {
        val r = ObdParser.parseReadiness(intArrayOf(0x82, 0x07, 0xE5, 0x04))
        assertTrue(r.milOn); assertEquals(2, r.dtcCount)
        assertFalse(r.monitors.first { it.name == "Evaporative system" }.complete)
        assertTrue(r.monitors.first { it.name == "Catalyst" }.complete)
    }

    @Test fun mode06_record() {
        val t = ObdParser.parseMode06("46218001009C00000080").single()
        assertEquals(0x21, t.mid); assertEquals(156.0, t.value, 0.0); assertFalse(t.passed)
    }
}
