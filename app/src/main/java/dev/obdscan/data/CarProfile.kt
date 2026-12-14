package dev.obdscan.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One car, keyed by VIN. Filled from the VIN, optionally from an online lookup, and by the user. */
data class CarProfile(
    val vin: String,
    val name: String = "",
    val make: String = "",
    val model: String = "",
    val year: Int? = null,
    val engine: String = "",
    /** petrol, diesel, hybrid, electric, LPG… free text */
    val fuel: String = "",
    val body: String = "",
    val country: String = "",
    val notes: String = "",
    val onlineLookupAt: Long? = null,
    /** Odometer reading in km, as the owner last entered it. */
    val odometerKm: Int? = null,
    /** manual, automatic, DSG/dual-clutch, CVT… free text */
    val transmission: String = "",
    /** When [odometerKm] was entered: trips after this add their distance to the estimate. */
    val odometerAt: Long? = null,
    val maintenance: List<MaintenanceItem> = Maintenance.defaults(),
) {
    /** "2016 Škoda Octavia · 1.6 TDI · diesel" – what the screens and the AI see. */
    fun title(): String = name.ifBlank { listOfNotNull(year?.toString(), make.ifBlank { null }, model.ifBlank { null }).joinToString(" ").ifBlank { "My car" } }

    fun description(): String = buildList {
        add(listOfNotNull(year?.toString(), make.ifBlank { null }, model.ifBlank { null }).joinToString(" ").ifBlank { "unknown model" })
        if (engine.isNotBlank()) add(engine)
        if (fuel.isNotBlank()) add(fuel)
        if (transmission.isNotBlank()) add("$transmission gearbox")
        if (body.isNotBlank()) add(body)
        odometerKm?.let { add("odometer about $it km") }
    }.joinToString(", ") + (if (name.isNotBlank()) " (\"$name\")" else "") +
        (if (notes.isNotBlank()) ". Owner notes: $notes" else "") +
        (if (maintenance.any { it.lastDate != null || it.lastKm != null })
            ". Maintenance: " + Maintenance.summary(maintenance.filter { it.lastDate != null || it.lastKm != null }, odometerKm) else "")

    companion object {
        fun fromVin(info: VinInfo) = CarProfile(
            vin = info.vin,
            make = info.manufacturer.orEmpty(),
            model = info.platform.orEmpty(),
            year = info.modelYear,
            country = info.country.orEmpty(),
        )

        fun encode(p: CarProfile): String = JSONObject()
            .put("vin", p.vin).put("name", p.name).put("make", p.make).put("model", p.model)
            .put("year", p.year ?: JSONObject.NULL).put("engine", p.engine).put("fuel", p.fuel).put("body", p.body)
            .put("country", p.country).put("notes", p.notes).put("lookup", p.onlineLookupAt ?: JSONObject.NULL)
            .put("odo", p.odometerKm ?: JSONObject.NULL).put("gearbox", p.transmission)
            .put("odoAt", p.odometerAt ?: JSONObject.NULL).put("maint", Maintenance.encode(p.maintenance)).toString()

        fun decode(s: String): CarProfile {
            val o = JSONObject(s)
            return CarProfile(o.getString("vin"), o.optString("name"), o.optString("make"), o.optString("model"),
                if (o.isNull("year")) null else o.optInt("year"), o.optString("engine"), o.optString("fuel"),
                o.optString("body"), o.optString("country"), o.optString("notes"),
                if (o.isNull("lookup")) null else o.optLong("lookup"),
                if (!o.has("odo") || o.isNull("odo")) null else o.optInt("odo"), o.optString("gearbox"),
                if (!o.has("odoAt") || o.isNull("odoAt")) null else o.optLong("odoAt"),
                o.optJSONArray("maint")?.let(Maintenance::decode) ?: Maintenance.defaults())
        }
    }
}

/** Car profiles as small JSON files, one per VIN. */
class CarStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(vin: String) = File(dir, VinDecoder.clean(vin) + ".json")

    fun list(): List<CarProfile> = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { CarProfile.decode(it.readText()) }.getOrNull() }.sortedBy { it.title() }

    fun get(vin: String): CarProfile? = file(vin).takeIf { it.exists() }?.let { runCatching { CarProfile.decode(it.readText()) }.getOrNull() }

    fun save(p: CarProfile) {
        val tmp = File(dir, p.vin + ".tmp")
        tmp.writeText(CarProfile.encode(p))
        if (!tmp.renameTo(file(p.vin))) { file(p.vin).writeText(tmp.readText()); tmp.delete() }
    }

    fun delete(vin: String) { file(vin).delete() }
}

/**
 * Free VIN lookup from the US NHTSA vPIC database (no key). Strong for cars sold in North America;
 * for European models it often knows only the make and year. Sends the VIN to vpic.nhtsa.dot.gov.
 */
object VinLookup {
    suspend fun lookup(vin: String): Map<String, String> = withContext(Dispatchers.IO) {
        val conn = URL("https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValues/${VinDecoder.clean(vin)}?format=json")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        try {
            if (conn.responseCode !in 200..299) throw IOException("VIN lookup: HTTP ${conn.responseCode}")
            parse(conn.inputStream.bufferedReader().readText())
        } finally { conn.disconnect() }
    }

    /** Non-empty fields of the first result. */
    fun parse(json: String): Map<String, String> {
        val r = JSONObject(json).getJSONArray("Results").getJSONObject(0)
        return r.keys().asSequence().associateWith { r.optString(it).trim() }
            .filterValues { it.isNotEmpty() && it != "null" && it != "Not Applicable" }
    }

    /** Fills empty profile fields from the lookup; never overwrites what the user typed. */
    fun merge(p: CarProfile, r: Map<String, String>, now: Long = System.currentTimeMillis()): CarProfile {
        val engine = listOfNotNull(
            r["DisplacementL"]?.toDoubleOrNull()?.let { String.format(java.util.Locale.US, "%.1f L", it) },
            r["EngineCylinders"]?.let { "$it cyl" },
            r["EngineHP"]?.toDoubleOrNull()?.let { "${it.toInt()} hp" },
            r["EngineModel"],
        ).joinToString(" ")
        return p.copy(
            make = p.make.ifBlank { r["Make"].orEmpty().lowercase().replaceFirstChar { it.uppercase() } },
            model = p.model.ifBlank { r["Model"].orEmpty() },
            year = p.year ?: r["ModelYear"]?.toIntOrNull(),
            engine = p.engine.ifBlank { engine },
            fuel = p.fuel.ifBlank { r["FuelTypePrimary"].orEmpty().lowercase() },
            transmission = p.transmission.ifBlank { r["TransmissionStyle"].orEmpty().lowercase() },
            body = p.body.ifBlank { r["BodyClass"].orEmpty() },
            country = p.country.ifBlank { r["PlantCountry"].orEmpty() },
            onlineLookupAt = now,
        )
    }
}
