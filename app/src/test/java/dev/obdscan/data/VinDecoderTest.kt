package dev.obdscan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class VinDecoderTest {
    @Test fun north_american_vin_with_check_digit() {
        // Standard textbook example VIN (valid check digit 'X').
        val i = VinDecoder.decode("1M8GDM9AXKP042788", currentYear = 2026)
        assertTrue(i.valid)
        assertTrue(i.checkDigitOk)
        assertEquals("North America", i.region)
        assertEquals("United States", i.country)
        assertEquals(2019, i.modelYear)          // K = 1989 or 2019 → latest not in the future
    }

    @Test fun european_vw_group() {
        val i = VinDecoder.decode("tmb jj7ne 5g0 123456".replace(" ", ""), currentYear = 2026)
        assertTrue(i.valid)
        assertEquals("Škoda", i.manufacturer)
        assertEquals("Czechia", i.country)
        assertEquals("Škoda Octavia III (5E)", i.platform)
        assertEquals(2016, i.modelYear)          // G
        val suzuki = VinDecoder.decode("TSMJYA22S00123456", currentYear = 2026)
        assertEquals("Suzuki", suzuki.manufacturer); assertEquals("Hungary", suzuki.country)
    }

    @Test fun invalid_vins() {
        assertFalse(VinDecoder.decode("WVWZZZ1KZ").valid)
        val o = VinDecoder.decode("WVWZZZ1KZOW123456")
        assertFalse(o.valid); assertTrue(o.problem!!.contains("I, O or Q"))
        assertNull(VinDecoder.modelYear('U', 2026))
        assertEquals(2026, VinDecoder.modelYear('T', 2026))
        assertEquals(2027, VinDecoder.modelYear('V', 2026))   // next year's models are already sold
    }

    @Test fun profile_store_and_lookup_merge() {
        val dir = Files.createTempDirectory("cars").toFile()
        val store = CarStore(dir)
        val p = CarProfile.fromVin(VinDecoder.decode("TMBJJ7NE5G0123456", 2026)).copy(engine = "1.6 TDI", notes = "new timing belt", odometerKm = 182000, transmission = "DSG")
        store.save(p)
        assertEquals(p, store.get("tmbjj7ne5g0123456"))
        assertEquals(1, store.list().size)
        assertTrue(p.description().contains("2016 Škoda Škoda Octavia III (5E), 1.6 TDI") || p.description().contains("1.6 TDI"))
        assertTrue(p.description().contains("Owner notes: new timing belt")); assertTrue(p.description().contains("DSG gearbox, odometer about 182000 km"))

        val r = VinLookup.parse("""{"Results":[{"Make":"SKODA","Model":"Octavia","ModelYear":"2016","DisplacementL":"1.6",
            "FuelTypePrimary":"Diesel","BodyClass":"Wagon","EngineHP":"","ErrorCode":"0"}]}""")
        assertFalse(r.containsKey("EngineHP"))
        val m = VinLookup.merge(p, r, now = 5)
        assertEquals("1.6 TDI", m.engine)        // user's text kept
        assertEquals("diesel", m.fuel)
        assertEquals("Wagon", m.body)
        assertEquals(5L, m.onlineLookupAt)
        store.delete(p.vin); assertTrue(store.list().isEmpty())
        dir.deleteRecursively()
    }
}
