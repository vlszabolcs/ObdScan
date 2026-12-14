package dev.obdscan.obd

import dev.obdscan.elm.DemoTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PidsTest {

    @Test fun ids_and_short_names_are_unique() {
        // The MCP tools look PIDs up by short name, and the UI keys lists by id.
        assertEquals(Pids.all.size, Pids.all.map { it.id }.toSet().size)
        assertEquals(Pids.all.size, Pids.all.map { it.short.lowercase() }.toSet().size)
    }

    @Test fun no_supported_range_markers_in_table() {
        assertTrue(Pids.all.filterNot { it.viaAdapter }.none { it.id in 0x00..0xFF && it.id % 0x20 == 0 })
    }

    private fun decode(id: Int, vararg bytes: Int) = Pids.byId.getValue(id).decode(bytes)

    @Test fun formulas() {
        assertEquals(1.0, decode(0x34, 0x80, 0x00, 0x80, 0x00), 1e-9)          // λ 1.00
        assertEquals(-200.0, decode(0x32, 0xFC, 0xE0), 1e-9)                   // signed /4
        assertEquals(615.0, decode(0x3C, 0x19, 0x96), 1e-9)                    // 6550/10 − 40
        assertEquals(123456.7, decode(0xA6, 0x00, 0x12, 0xD6, 0x87), 1e-6)
        assertEquals(25.0, decode(0x62, 150), 1e-9)
        assertEquals(50.0, decode(0x67, 0x01, 90), 1e-9)
    }

    @Test fun demo_car_reports_and_decodes_new_pids() = runBlocking {
        val session = ObdSession()
        session.connect(DemoTransport())
        assertTrue(session.state.value.toString(), session.isConnected)
        for (id in listOf(0x34, 0x3C, 0x4C, 0x62, 0xA6)) assertTrue("0x%02X".format(id), id in session.supportedPids)
        for (id in session.supportedPids) {
            val pid = Pids.byId[id] ?: continue
            val v = session.readPid(pid)
            assertNotNull(pid.name, v)
            assertTrue("${pid.name} = $v", v!! in pid.min - 1..pid.max + 1)
        }
        val battery = session.readPid(Pids.battery)
        assertTrue("battery = $battery", battery != null && battery in 13.0..14.5)
        session.disconnect()
    }
}
