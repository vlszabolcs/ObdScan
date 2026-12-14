package dev.obdscan.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** One service job with its interval: whichever comes first, [everyKm] or [everyMonths]. */
data class MaintenanceItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val everyKm: Int? = null,
    val everyMonths: Int? = null,
    /** Odometer (km) and date when it was last done; null = not recorded yet. */
    val lastKm: Int? = null,
    val lastDate: Long? = null,
)

/** How an item stands today. Negative "left" values mean overdue by that much. */
data class MaintenanceDue(
    val level: Level,
    val kmLeft: Int?,
    val daysLeft: Int?,
) {
    enum class Level { Overdue, Soon, Ok, Unknown }
}

object Maintenance {
    /** Typical intervals for a petrol/diesel car – a starting point; the owner adjusts them to the service book. */
    fun defaults(): List<MaintenanceItem> = listOf(
        MaintenanceItem(name = "Engine oil and filter", everyKm = 15_000, everyMonths = 12),
        MaintenanceItem(name = "Air filter", everyKm = 30_000, everyMonths = 24),
        MaintenanceItem(name = "Cabin (pollen) filter", everyKm = 15_000, everyMonths = 12),
        MaintenanceItem(name = "Brake fluid", everyMonths = 24),
        MaintenanceItem(name = "Brake pads and discs check", everyKm = 20_000, everyMonths = 12),
        MaintenanceItem(name = "Spark plugs", everyKm = 60_000, everyMonths = 48),
        MaintenanceItem(name = "Coolant", everyMonths = 60),
        MaintenanceItem(name = "Timing belt", everyKm = 90_000, everyMonths = 72),
        MaintenanceItem(name = "Roadworthiness test", everyMonths = 24),
    )

    const val SOON_KM = 1_000
    const val SOON_DAYS = 30

    fun due(item: MaintenanceItem, odometerKm: Int?, now: Long = System.currentTimeMillis()): MaintenanceDue {
        val kmLeft = if (item.everyKm != null && item.lastKm != null && odometerKm != null)
            item.lastKm + item.everyKm - odometerKm else null
        val daysLeft = if (item.everyMonths != null && item.lastDate != null) {
            val dueAt = Calendar.getInstance().apply { timeInMillis = item.lastDate; add(Calendar.MONTH, item.everyMonths) }.timeInMillis
            Math.floorDiv(dueAt - now, 86_400_000L).toInt()
        } else null
        val level = when {
            kmLeft == null && daysLeft == null -> MaintenanceDue.Level.Unknown
            (kmLeft ?: 1) < 0 || (daysLeft ?: 1) < 0 -> MaintenanceDue.Level.Overdue
            (kmLeft ?: Int.MAX_VALUE) <= SOON_KM || (daysLeft ?: Int.MAX_VALUE) <= SOON_DAYS -> MaintenanceDue.Level.Soon
            else -> MaintenanceDue.Level.Ok
        }
        return MaintenanceDue(level, kmLeft, daysLeft)
    }

    /**
     * Today's odometer: the reading the owner entered plus the GPS distance of this car's trips
     * recorded after that. [trips] = (start time, metres).
     */
    fun estimateOdometer(car: CarProfile, trips: List<Pair<Long, Double?>>): Int? {
        val base = car.odometerKm ?: return null
        val since = car.odometerAt ?: return base
        return base + (trips.filter { it.first >= since }.sumOf { it.second ?: 0.0 } / 1000).toInt()
    }

    /** "Engine oil and filter: due in 2300 km or 4 months" – one line per item, for the AI. */
    fun summary(items: List<MaintenanceItem>, odometerKm: Int?, now: Long = System.currentTimeMillis()): String =
        items.joinToString("; ") { item ->
            val d = due(item, odometerKm, now)
            val parts = listOfNotNull(
                d.kmLeft?.let { if (it < 0) "overdue by ${-it} km" else "due in $it km" },
                d.daysLeft?.let { if (it < 0) "overdue by ${-it} days" else "due in $it days" },
            )
            val interval = listOfNotNull(item.everyKm?.let { "$it km" }, item.everyMonths?.let { "$it months" }).joinToString(" / ")
            "${item.name} (every $interval): " + if (parts.isEmpty()) "last service not recorded" else parts.joinToString(", ")
        }

    fun encode(items: List<MaintenanceItem>): JSONArray = JSONArray().apply {
        items.forEach { m ->
            put(JSONObject().put("id", m.id).put("name", m.name)
                .put("km", m.everyKm ?: JSONObject.NULL).put("months", m.everyMonths ?: JSONObject.NULL)
                .put("lastKm", m.lastKm ?: JSONObject.NULL).put("lastDate", m.lastDate ?: JSONObject.NULL))
        }
    }

    fun decode(a: JSONArray): List<MaintenanceItem> = (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        fun int(k: String) = if (o.isNull(k)) null else o.optInt(k)
        MaintenanceItem(o.optString("id").ifBlank { UUID.randomUUID().toString() }, o.getString("name"),
            int("km"), int("months"), int("lastKm"), if (o.isNull("lastDate")) null else o.optLong("lastDate"))
    }
}
