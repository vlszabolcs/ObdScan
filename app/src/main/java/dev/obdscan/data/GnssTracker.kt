package dev.obdscan.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** A GNSS fix plus the satellite counts known at that moment. */
data class GnssFix(
    val t: Long,
    val lat: Double,
    val lon: Double,
    val altitude: Double?,
    val speed: Float?,
    val bearing: Float?,
    val accuracy: Float?,
    val satsUsed: Int?,
    val satsVisible: Int?,
)

/**
 * Phone GNSS receiver (GPS, Galileo, GLONASS, BeiDou … whatever the chip supports) via the platform
 * LocationManager, so no Google Play services are needed. Ref-counted like the live poller.
 */
class GnssTracker(private val context: Context) {

    sealed interface Status {
        data object Off : Status
        data object NoPermission : Status
        data object Disabled : Status                       // location switched off in Android settings
        data class Searching(val satsVisible: Int) : Status
        data class Fixed(val fix: GnssFix) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _fixes = MutableSharedFlow<GnssFix>(extraBufferCapacity = 64)
    val fixes: SharedFlow<GnssFix> = _fixes.asSharedFlow()

    private val lm = context.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var users = 0
    @Volatile private var satsUsed: Int? = null
    @Volatile private var satsVisible: Int? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val listener = LocationListener { loc -> onLocation(loc) }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            satsUsed = used
            satsVisible = status.satelliteCount
            val s = _status.value
            if (s is Status.Searching || s is Status.Off) _status.value = Status.Searching(status.satelliteCount)
        }
        override fun onStopped() { satsUsed = null; satsVisible = null }
    }

    /** Returns false (and reports why in [status]) if GNSS can't be used. */
    @Synchronized fun acquire(): Boolean {
        if (users > 0) { users++; return true }
        if (lm == null) { _status.value = Status.Disabled; return false }
        if (!hasPermission()) { _status.value = Status.NoPermission; return false }
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) { _status.value = Status.Disabled; return false }
        users = 1
        _status.value = Status.Searching(0)
        startUpdates()
        return true
    }

    @Synchronized fun release() {
        if (users == 0) return
        if (--users > 0) return
        lm?.removeUpdates(listener)
        lm?.unregisterGnssStatusCallback(gnssCallback)
        satsUsed = null; satsVisible = null
        _status.value = Status.Off
    }

    @SuppressLint("MissingPermission")   // checked in acquire()
    private fun startUpdates() {
        val m = lm ?: return
        m.registerGnssStatusCallback(gnssCallback, main)
        // 1 Hz, every fix (minDistance 0) – matches the OBD polling resolution well enough.
        m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
    }

    private fun onLocation(loc: Location) {
        val fix = GnssFix(
            t = System.currentTimeMillis(),      // same clock as the OBD samples (loc.time is GPS time)
            lat = loc.latitude,
            lon = loc.longitude,
            altitude = if (loc.hasAltitude()) loc.altitude else null,
            speed = if (loc.hasSpeed()) loc.speed else null,
            bearing = if (loc.hasBearing()) loc.bearing else null,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
            satsUsed = satsUsed,
            satsVisible = satsVisible,
        )
        _status.value = Status.Fixed(fix)
        _fixes.tryEmit(fix)
    }
}
