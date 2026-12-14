package dev.obdscan.elm

import dev.obdscan.obd.ObdSession
import dev.obdscan.obd.Pids
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RawLogTest {

    @Test fun escape_roundtrip() {
        val bytes = byteArrayOf(0x41, 0x0D, 0x0A, 0x5C, 0x00, 0xFF.toByte(), 0x3E)
        assertEquals("A\\r\\n\\\\\\x00\\xFF>", RawLog.escape(bytes))
        assertArrayEquals(bytes, RawLog.unescape(RawLog.escape(bytes)))
    }

    @Test fun parse_joins_rx_chunks_and_skips_comments() {
        val log = """
            # OBD Scan raw log v1
            0.000 OPEN
            0.100 TX 010C1\r
            0.130 RX 410C
            0.150 RX 1AF8\r\r>
            0.200 TX ATRV\r
            0.260 RX 12.6V\r\r>
            0.300 CLOSE
        """.trimIndent()
        val ex = RawLog.parse(log.lineSequence())
        assertEquals(listOf("010C1", "ATRV"), ex.map { it.command })
        assertEquals("410C1AF8\r\r>", ex[0].response)
        assertEquals(50, ex[0].latencyMs)
    }

    /** Record the demo car, then replay the recording: the replayed car must look the same. */
    @Test fun record_then_replay_demo_car() = runBlocking {
        val file = File.createTempFile("obd", ".obdlog").apply { deleteOnExit() }
        var closedFile: File? = null

        val live = ObdSession()
        live.connect(RecordingTransport(DemoTransport(), file) { closedFile = it })
        assertTrue(live.isConnected)
        val dtcs = live.readDtcs()
        val rpms = List(3) { live.readPid(Pids.byId.getValue(0x0C)) }
        val volts = live.readPid(Pids.battery)
        val supported = live.supportedPids
        live.disconnect()
        assertEquals(file, closedFile)
        assertTrue(file.readText().startsWith(RawLog.HEADER))

        val replay = ObdSession()
        replay.connect(ReplayTransport(file))
        assertTrue(replay.state.value.toString(), replay.isConnected)
        assertEquals("DEMOVIN0000000001", replay.vin)
        assertEquals(supported, replay.supportedPids)
        assertEquals(dtcs, replay.readDtcs())
        assertEquals(rpms, List(3) { replay.readPid(Pids.byId.getValue(0x0C)) })   // same values, same order
        assertEquals(rpms[0], replay.readPid(Pids.byId.getValue(0x0C)))             // then wraps around
        assertEquals(volts, replay.readPid(Pids.battery))
        assertNull(replay.readPid(Pids.byId.getValue(0x05)))                        // never recorded → NO DATA
        replay.disconnect()
    }
}
