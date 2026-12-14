package dev.obdscan

import dev.obdscan.elm.DemoTransport
import dev.obdscan.elm.ObdTransport
import dev.obdscan.obd.ConnState
import dev.obdscan.obd.ObdSession
import dev.obdscan.obd.Pids
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AutoReconnectTest {

    /** Demo car whose link can be cut, and which refuses to open while "out of range". */
    private class Flaky(var reachable: Boolean = true) : ObdTransport by DemoTransport() {
        val inner = DemoTransport()
        var dead = false
        var opens = 0
        override val name = "flaky"
        override suspend fun open() { opens++; if (!reachable) throw IOException("unreachable"); dead = false; inner.open() }
        override suspend fun write(data: ByteArray) { if (dead) throw IOException("socket closed"); inner.write(data) }
        override suspend fun readAvailable(buffer: ByteArray) = if (dead) throw IOException("socket closed") else inner.readAvailable(buffer)
        override fun close() = inner.close()
    }

    @Test fun reconnects_after_a_drop_while_a_trip_runs() = runBlocking {
        val t = Flaky()
        val s = ObdSession()
        s.connect(t)
        assertTrue(s.isConnected)
        val active = MutableStateFlow(true)
        val statuses = mutableListOf<String?>()
        val job = launch {
            dev.obdscan.autoReconnect(active, s.state, { statuses += it }, delays = longArrayOf(50, 100)) { s.connect(t) }
        }
        // Drop the link; adapter is out of reach for the first retry.
        t.dead = true; t.reachable = false
        runCatching { s.readPid(Pids.byId.getValue(0x0C)) }
        assertTrue(s.state.value is ConnState.Failed)
        kotlinx.coroutines.delay(120)
        t.reachable = true
        withTimeout(5_000) { s.state.first { it is ConnState.Connected } }
        assertTrue(t.opens >= 3)                      // initial + failed retry + successful retry
        assertTrue(statuses.any { it?.startsWith("Adapter lost") == true })
        kotlinx.coroutines.delay(50)
        assertEquals(null, statuses.last())
        job.cancel(); s.disconnect()
    }

    @Test fun no_reconnect_without_a_trip_or_after_user_disconnect() = runBlocking {
        val t = Flaky()
        val s = ObdSession()
        s.connect(t)
        val active = MutableStateFlow(false)
        val job = launch { dev.obdscan.autoReconnect(active, s.state, {}, delays = longArrayOf(20)) { s.connect(t) } }
        t.dead = true
        runCatching { s.readPid(Pids.byId.getValue(0x0C)) }
        kotlinx.coroutines.delay(150)
        assertEquals(1, t.opens)                     // no trip → stays failed
        active.value = true; s.disconnect()          // user disconnect is Disconnected, not Failed
        kotlinx.coroutines.delay(150)
        assertEquals(1, t.opens)
        job.cancel()
    }
}
