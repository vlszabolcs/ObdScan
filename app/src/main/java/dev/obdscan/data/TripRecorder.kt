package dev.obdscan.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.obdscan.obd.LivePoller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records every poller reading – and, if allowed, the phone's GNSS position – into Room while a
 * trip is running; exports trips as CSV + GPX.
 */
class TripRecorder(
    private val dao: TripDao,
    private val poller: LivePoller,
    private val scope: CoroutineScope,
    val gnss: GnssTracker,
    private val gpsEnabled: () -> Boolean,
) {
    private val _activeTripId = MutableStateFlow<Long?>(null)
    val activeTripId: StateFlow<Long?> = _activeTripId.asStateFlow()

    private val _gpsActive = MutableStateFlow(false)
    /** True while the running trip is also logging GNSS fixes. */
    val gpsActive: StateFlow<Boolean> = _gpsActive.asStateFlow()

    /** Running totals of the active trip, for the notification and UI. */
    data class Stats(val startedAt: Long, val readings: Int = 0, val gpsPoints: Int = 0, val distanceM: Double = 0.0)

    private val _stats = MutableStateFlow<Stats?>(null)
    val stats: StateFlow<Stats?> = _stats.asStateFlow()

    private var job: Job? = null
    private val buffer = mutableListOf<TripSample>()
    private val locBuffer = mutableListOf<TripLocation>()

    /** Returns a note for the user when GPS was wanted but can't be used, else null. */
    fun start(vin: String?): String? {
        if (job != null) return null
        val withGps = gpsEnabled() && gnss.acquire()
        _gpsActive.value = withGps
        val note = when {
            !gpsEnabled() || withGps -> null
            gnss.status.value == GnssTracker.Status.NoPermission -> "Recording without GPS – location permission not granted"
            else -> "Recording without GPS – turn on Location in Android settings"
        }
        job = scope.launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            _stats.value = Stats(startedAt)
            val id = dao.insert(Trip(startedAt = startedAt, vin = vin,
                pids = poller.selected.value.joinToString(",")))
            _activeTripId.value = id
            poller.acquire()
            if (withGps) launch {
                var prev: GnssFix? = null
                gnss.fixes.collect { f ->
                    // Same accuracy filter as the final distance, so the live number matches the saved one.
                    val good = (f.accuracy ?: 0f) <= TripExport.MAX_ACCURACY_M
                    val step = prev?.takeIf { good }?.let { TripExport.haversine(it.lat, it.lon, f.lat, f.lon) } ?: 0.0
                    if (good) prev = f
                    _stats.update { it?.copy(gpsPoints = it.gpsPoints + 1, distanceM = it.distanceM + step) }
                    synchronized(locBuffer) {
                        locBuffer += TripLocation(tripId = id, t = f.t, lat = f.lat, lon = f.lon, altitude = f.altitude,
                            speed = f.speed, bearing = f.bearing, accuracy = f.accuracy,
                            satsUsed = f.satsUsed, satsVisible = f.satsVisible)
                    }
                }
            }
            var lastFlush = System.currentTimeMillis()
            poller.samples.collect { (pid, s) ->
                synchronized(buffer) { buffer += TripSample(tripId = id, t = s.t, pid = pid, value = s.v) }
                _stats.update { it?.copy(readings = it.readings + 1) }
                if (s.t - lastFlush > 2_000) { flush(); lastFlush = s.t }
            }
        }
        return note
    }

    /**
     * Trips still open at app start were cut off by the process dying (Android killed it, crash,
     * phone off). Close them at their last reading so the data that was saved stays usable.
     * Returns how many were recovered.
     */
    suspend fun recoverUnfinished(): Int = withContext(Dispatchers.IO) {
        val open = dao.unfinished().filter { it.id != _activeTripId.value }
        open.forEach { t ->
            dao.finish(t.id, dao.lastDataTime(t.id) ?: t.startedAt, TripExport.distanceMeters(dao.locations(t.id)))
        }
        open.size
    }

    fun stop() {
        val id = _activeTripId.value ?: return
        job?.cancel(); job = null
        poller.release()
        if (_gpsActive.value) gnss.release()
        _gpsActive.value = false
        scope.launch(Dispatchers.IO) {
            flush()
            dao.finish(id, System.currentTimeMillis(), TripExport.distanceMeters(dao.locations(id)))
            _activeTripId.value = null
            _stats.value = null
        }
    }

    private suspend fun flush() {
        val batch = synchronized(buffer) { buffer.toList().also { buffer.clear() } }
        if (batch.isNotEmpty()) dao.insertSamples(batch)
        val locs = synchronized(locBuffer) { locBuffer.toList().also { locBuffer.clear() } }
        if (locs.isNotEmpty()) dao.insertLocations(locs)
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteSamples(id); dao.deleteLocations(id); dao.deleteTrip(id)
    }

    /** CSV (readings + position) and, when the trip has a GNSS track, a GPX file – shared together. */
    suspend fun export(context: Context, trip: Trip): Intent = withContext(Dispatchers.IO) {
        val samples = dao.samples(trip.id)
        val locs = dao.locations(trip.id)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val base = "trip_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(trip.startedAt))}"
        val files = mutableListOf(File(dir, "$base.csv").also { f ->
            f.bufferedWriter().use { TripExport.writeCsv(it, trip, samples, locs) }
        })
        if (locs.isNotEmpty()) files += File(dir, "$base.gpx").also { f ->
            f.bufferedWriter().use { TripExport.writeGpx(it, trip, samples, locs) }
        }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uris[0])
        } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.apply {
            putExtra(Intent.EXTRA_SUBJECT, base)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
