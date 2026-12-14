package dev.obdscan.data

import dev.obdscan.elm.DemoTransport
import dev.obdscan.elm.ElmOptions
import dev.obdscan.elm.ObdTransport
import dev.obdscan.obd.ObdSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitsTest {
    @Test fun metric_is_untouched() {
        assertEquals(100.0 to "km/h", Units.convert(100.0, "km/h", imperial = false))
    }

    @Test fun imperial_conversions() {
        assertEquals(62.1, Units.convert(100.0, "km/h", true).first, 0.1)
        assertEquals("mph", Units.convert(100.0, "km/h", true).second)
        assertEquals(212.0, Units.convert(100.0, "°C", true).first, 1e-9)
        assertEquals(-40.0, Units.convert(-40.0, "°C", true).first, 1e-9)
        assertEquals(14.5, Units.convert(100.0, "kPa", true).first, 0.01)
        assertEquals(328.1, Units.convert(100.0, "m", true).first, 0.1)
        assertEquals(1500.0 to "rpm", Units.convert(1500.0, "rpm", true))    // not a convertible unit
    }

    /** Records every command the app sends, to check the Settings → Advanced options reach the adapter. */
    private class Spy(val inner: ObdTransport) : ObdTransport by inner {
        val sent = mutableListOf<String>()
        override suspend fun write(data: ByteArray) { sent += String(data).trim(); inner.write(data) }
    }

    @Test fun advanced_options_reach_the_adapter() = runBlocking {
        val spy = Spy(DemoTransport())
        val s = ObdSession()
        s.connect(spy, ElmOptions(protocol = 6, slowEcu = true), readVin = false)
        assertTrue(s.isConnected)
        assertTrue(spy.sent.toString(), "ATSP6" in spy.sent && "ATSTFF" in spy.sent && "ATSP0" !in spy.sent)
        assertTrue("0902" !in spy.sent)
        assertNull(s.vin)
        s.disconnect()

        val spy2 = Spy(DemoTransport())
        s.connect(spy2)
        assertTrue("ATSP0" in spy2.sent && "ATSTFF" !in spy2.sent && "0902" in spy2.sent)
        s.disconnect()
    }
}
