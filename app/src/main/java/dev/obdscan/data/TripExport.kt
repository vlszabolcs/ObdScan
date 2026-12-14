package dev.obdscan.data

import dev.obdscan.obd.Pids
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Trip file formats. Pure Kotlin (no Android), unit-tested. */
object TripExport {

    /** A fix older than this is not attached to an OBD reading / an OBD reading not to a fix. */
    const val MATCH_WINDOW_MS = 5_000L
    /** Fixes less accurate than this are left out of the distance (parking garages, tunnels). */
    const val MAX_ACCURACY_M = 30f

    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Distance along the track in metres, or null if there is no usable track. */
    fun distanceMeters(locs: List<TripLocation>): Double? {
        val good = locs.filter { (it.accuracy ?: 0f) <= MAX_ACCURACY_M }
        if (good.size < 2) return null
        return good.zipWithNext { a, b -> haversine(a.lat, a.lon, b.lat, b.lon) }.sum()
    }

    /**
     * Long format, one OBD reading per row, with the GNSS position at that moment
     * (latest fix not older than [MATCH_WINDOW_MS]; empty when there is none).
     */
    fun writeCsv(w: Writer, trip: Trip, samples: List<TripSample>, locs: List<TripLocation>) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)
        w.write("timestamp,elapsed_s,pid,name,value,unit,lat,lon,alt_m,gps_speed_kmh\n")
        var li = -1
        for (s in samples) {
            while (li + 1 < locs.size && locs[li + 1].t <= s.t) li++
            val loc = locs.getOrNull(li)?.takeIf { s.t - it.t <= MATCH_WINDOW_MS }
            val p = Pids.byId[s.pid]
            w.write(String.format(Locale.US, "%s,%.3f,%s,\"%s\",%.3f,%s,%s,%s,%s,%s\n",
                iso.format(Date(s.t)), (s.t - trip.startedAt) / 1000.0,
                if (p?.viaAdapter == true) p.hex else "0x" + (p?.hex ?: "%02X".format(s.pid)),
                p?.name.orEmpty(), s.value, p?.unit.orEmpty(),
                loc?.let { "%.7f".format(Locale.US, it.lat) }.orEmpty(),
                loc?.let { "%.7f".format(Locale.US, it.lon) }.orEmpty(),
                loc?.altitude?.let { "%.1f".format(Locale.US, it) }.orEmpty(),
                loc?.speed?.let { "%.1f".format(Locale.US, it * 3.6) }.orEmpty()))
        }
    }

    /**
     * GPX 1.1 track. Opens in Google Earth, OsmAnd, gpx.studio, Strava … Each point also carries
     * the latest OBD value of every recorded PID in an `obd:` extension, so tools that read
     * extensions can colour the route by RPM, coolant temperature etc.
     */
    fun writeGpx(w: Writer, trip: Trip, samples: List<TripSample>, locs: List<TripLocation>) {
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun f(v: Double, digits: Int) = "%.${digits}f".format(Locale.US, v)
        w.write("""<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="OBD Scan" xmlns="http://www.topografix.com/GPX/1/1"
     xmlns:obd="urn:obdscan:gpx:1">
  <metadata><name>Trip ${utc.format(Date(trip.startedAt))}</name><time>${utc.format(Date(trip.startedAt))}</time></metadata>
  <trk>
    <name>Trip ${utc.format(Date(trip.startedAt))}</name>
    ${trip.vin?.let { "<desc>VIN $it</desc>" } ?: ""}
    <trkseg>
""")
        val latest = HashMap<Int, TripSample>()
        var si = 0
        for (l in locs) {
            while (si < samples.size && samples[si].t <= l.t) { latest[samples[si].pid] = samples[si]; si++ }
            w.write("      <trkpt lat=\"${f(l.lat, 7)}\" lon=\"${f(l.lon, 7)}\">")
            l.altitude?.let { w.write("<ele>${f(it, 1)}</ele>") }
            w.write("<time>${utc.format(Date(l.t))}</time>")
            l.satsUsed?.let { w.write("<sat>$it</sat>") }
            val obd = latest.values.filter { l.t - it.t <= MATCH_WINDOW_MS }.sortedBy { it.pid }
            if (l.speed != null || l.accuracy != null || obd.isNotEmpty()) {
                w.write("<extensions>")
                l.speed?.let { w.write("<obd:gps_speed_kmh>${f(it * 3.6, 1)}</obd:gps_speed_kmh>") }
                l.bearing?.let { w.write("<obd:course>${f(it.toDouble(), 1)}</obd:course>") }
                l.accuracy?.let { w.write("<obd:accuracy_m>${f(it.toDouble(), 1)}</obd:accuracy_m>") }
                for (s in obd) {
                    val p = Pids.byId[s.pid]
                    val tag = (p?.short ?: "pid_%02X".format(s.pid)).replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
                    w.write("<obd:$tag unit=\"${p?.unit.orEmpty()}\">${f(s.value, 3)}</obd:$tag>")
                }
                w.write("</extensions>")
            }
            w.write("</trkpt>\n")
        }
        w.write("    </trkseg>\n  </trk>\n</gpx>\n")
    }
}
