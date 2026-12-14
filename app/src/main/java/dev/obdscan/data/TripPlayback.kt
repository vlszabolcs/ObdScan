package dev.obdscan.data

import dev.obdscan.obd.Sample
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A recorded trip prepared for playback: fast "value at time t" lookups for every PID and an
 * interpolated position along the GNSS track. Pure Kotlin, unit-tested. Times are epoch ms.
 */
class TripPlayback(val trip: Trip, samples: List<TripSample>, val locations: List<TripLocation>) {

    data class Position(
        val lat: Double,
        val lon: Double,
        /** Direction of travel in degrees (0 = north), null when standing still / unknown. */
        val bearing: Float?,
        val speedKmh: Double?,
        val altitude: Double?,
        val accuracy: Float?,
        val satsUsed: Int?,
    )

    private class Series(val t: LongArray, val v: DoubleArray)

    private val series: Map<Int, Series> = samples.groupBy { it.pid }.mapValues { (_, list) ->
        val sorted = list.sortedBy { it.t }
        Series(LongArray(sorted.size) { sorted[it].t }, DoubleArray(sorted.size) { sorted[it].value })
    }
    private val locT = LongArray(locations.size) { locations[it].t }

    val start: Long = trip.startedAt
    val end: Long = trip.endedAt
        ?: maxOf(samples.maxOfOrNull { it.t } ?: start, locations.maxOfOrNull { it.t } ?: start)
    val durationMs: Long get() = (end - start).coerceAtLeast(1)

    /** PIDs that have readings, in the order the trip recorded them. */
    val pids: List<Int> = trip.pids.split(",").mapNotNull { it.toIntOrNull() }.filter { it in series }
        .ifEmpty { series.keys.sorted() }

    val hasTrack: Boolean get() = locations.size >= 2

    /** Last reading of [pid] at or before [t], or null if there is none yet. */
    fun valueAt(pid: Int, t: Long): Double? {
        val s = series[pid] ?: return null
        val i = lastAtOrBefore(s.t, t)
        return if (i < 0) null else s.v[i]
    }

    /** Readings of [pid] in [from, to], for the mini chart. */
    fun samplesBetween(pid: Int, from: Long, to: Long): List<Sample> {
        val s = series[pid] ?: return emptyList()
        val a = lastAtOrBefore(s.t, from - 1) + 1
        val b = lastAtOrBefore(s.t, to)
        return (a..b).map { Sample(s.t[it], s.v[it]) }
    }

    fun range(pid: Int): ClosedFloatingPointRange<Double>? =
        series[pid]?.v?.takeIf { it.isNotEmpty() }?.let { it.min()..it.max() }

    /** Position at [t], linearly interpolated between the two surrounding fixes. */
    fun positionAt(t: Long): Position? {
        if (locations.isEmpty()) return null
        val i = lastAtOrBefore(locT, t)
        if (i < 0) return locations.first().toPosition(null)
        val a = locations[i]
        val b = locations.getOrNull(i + 1) ?: return a.toPosition(a.bearing)
        val f = ((t - a.t).toDouble() / (b.t - a.t).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val moved = TripExport.haversine(a.lat, a.lon, b.lat, b.lon) > 1.0
        return Position(
            lat = a.lat + (b.lat - a.lat) * f,
            lon = a.lon + (b.lon - a.lon) * f,
            bearing = if (moved) bearing(a.lat, a.lon, b.lat, b.lon) else a.bearing,
            speedKmh = lerp(a.speed?.toDouble(), b.speed?.toDouble(), f)?.times(3.6),
            altitude = lerp(a.altitude, b.altitude, f),
            accuracy = a.accuracy,
            satsUsed = a.satsUsed,
        )
    }

    /** Index of the fix in effect at [t] (-1 before the first one), e.g. to split the route into driven / ahead. */
    fun locationIndexAt(t: Long): Int = lastAtOrBefore(locT, t)

    /**
     * Value used to colour the route at each fix: GPS speed for [GPS_SPEED], otherwise the PID's
     * value at that moment. Null where unknown.
     */
    fun colorValues(source: Int): List<Double?> = locations.map { l ->
        when (source) {
            GPS_SPEED -> l.speed?.toDouble()?.times(3.6)
            GPS_ALTITUDE -> l.altitude
            GPS_ACCURACY -> l.accuracy?.toDouble()
            GPS_SATS -> l.satsUsed?.toDouble()
            else -> valueAt(source, l.t)
        }
    }

    /** Value of any field (PID or GPS pseudo field) at [t]. */
    fun fieldAt(field: Int, t: Long): Double? = when (field) {
        GPS_SPEED -> positionAt(t)?.speedKmh
        GPS_ALTITUDE -> positionAt(t)?.altitude
        GPS_ACCURACY -> positionAt(t)?.accuracy?.toDouble()
        GPS_SATS -> positionAt(t)?.satsUsed?.toDouble()
        else -> valueAt(field, t)
    }

    private fun TripLocation.toPosition(b: Float?) = Position(lat, lon, b, speed?.toDouble()?.times(3.6), altitude, accuracy, satsUsed)

    companion object {
        /** Pseudo field ids for GNSS values (PIDs are >= 0). */
        const val GPS_SPEED = -1
        const val GPS_ALTITUDE = -2
        const val GPS_ACCURACY = -3
        const val GPS_SATS = -4
        val GPS_FIELDS = listOf(GPS_SPEED, GPS_ALTITUDE, GPS_ACCURACY, GPS_SATS)

        /** Index of the last element <= [t], or -1. */
        fun lastAtOrBefore(arr: LongArray, t: Long): Int {
            var lo = 0
            var hi = arr.size - 1
            var ans = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (arr[mid] <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1
            }
            return ans
        }

        private fun lerp(a: Double?, b: Double?, f: Double): Double? = when {
            a == null -> b
            b == null -> a
            else -> a + (b - a) * f
        }

        fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dl = Math.toRadians(lon2 - lon1)
            val y = sin(dl) * cos(p2)
            val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
            return ((Math.toDegrees(atan2(y, x)) + 360) % 360).toFloat()
        }
    }
}
