package dev.obdscan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class MaintenanceTest {
    private fun date(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }.timeInMillis

    @Test fun due_by_km_or_time_whichever_first() {
        val oil = MaintenanceItem(name = "Oil", everyKm = 15_000, everyMonths = 12, lastKm = 100_000, lastDate = date(2026, 3, 10))
        val now = date(2026, 12, 14)
        assertEquals(MaintenanceDue.Level.Ok, Maintenance.due(oil, 105_000, now).level)
        assertEquals(10_000, Maintenance.due(oil, 105_000, now).kmLeft)
        assertEquals(MaintenanceDue.Level.Soon, Maintenance.due(oil, 114_500, now).level)
        assertEquals(MaintenanceDue.Level.Overdue, Maintenance.due(oil, 116_000, now).level)
        // Time runs out first: done 2025-11-01, a year passed.
        val old = oil.copy(lastDate = date(2025, 11, 1))
        assertEquals(MaintenanceDue.Level.Overdue, Maintenance.due(old, 101_000, now).level)
        assertEquals(MaintenanceDue.Level.Unknown, Maintenance.due(oil.copy(lastKm = null, lastDate = null), 101_000, now).level)
    }

    @Test fun odometer_estimate_adds_later_trips() {
        val car = CarProfile("1HGCM82633A004352", odometerKm = 150_000, odometerAt = 1_000L)
        assertEquals(150_058, Maintenance.estimateOdometer(car, listOf(500L to 99_000.0, 2_000L to 58_400.0, 3_000L to null)))
        assertEquals(null, Maintenance.estimateOdometer(car.copy(odometerKm = null), emptyList()))
    }

    @Test fun stored_and_described() {
        val now = date(2026, 12, 14)
        val p = CarProfile("1HGCM82633A004352", make = "Honda", odometerKm = 150_000, odometerAt = 5L,
            maintenance = Maintenance.defaults().mapIndexed { i, m -> if (i == 0) m.copy(lastKm = 140_000, lastDate = now) else m })
        val back = CarProfile.decode(CarProfile.encode(p))
        assertEquals(p, back)
        assertTrue(back.description().contains("Maintenance: Engine oil and filter (every 15000 km / 12 months): due in 5000 km"))
        // Old profiles without maintenance get the default list.
        assertEquals(Maintenance.defaults().map { it.name },
            CarProfile.decode("""{"vin":"X","name":"","make":"","model":"","year":null}""").maintenance.map { it.name })
    }
}
