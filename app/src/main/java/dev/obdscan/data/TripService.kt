package dev.obdscan.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.obdscan.MainActivity
import dev.obdscan.ObdApp
import dev.obdscan.R
import dev.obdscan.ui.Tab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Keeps a trip recording alive with the screen off or the app in the background:
 * a foreground service (so Android doesn't kill the process or throttle GPS), plus a partial
 * wake lock (so the CPU keeps polling the adapter). The recording itself stays in [TripRecorder];
 * this service only exists while a trip is active and stops itself when it ends.
 */
class TripService : Service() {

    private val trips get() = (application as ObdApp).controller.trips
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Trip recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a trip is being recorded"
            })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            trips.stop()          // activeTripId → null, the loop below then stops the service
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            try {
                goForeground()
            } catch (e: Exception) {
                // e.g. started from the background on Android 12+: the trip still records while the app is open.
                Log.w(TAG, "Could not start foreground", e)
                stopSelf()
                return START_NOT_STICKY
            }
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ObdScan:trip")
                .apply { setReferenceCounted(false); acquire(MAX_WAKE_MS) }
            scope.launch {
                val nm = getSystemService(NotificationManager::class.java)
                while (isActive) {
                    if (trips.activeTripId.value == null && trips.stats.value == null) { stopSelf(); break }
                    nm.notify(ID, notification())
                    delay(2_000)
                }
            }
        }
        // Not sticky: if Android kills the process anyway, the recording is gone and a restart would be empty.
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val n = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(ID, n, foregroundTypes()) else startForeground(ID, n)
    }

    /**
     * Android 14 only accepts a type whose permission is granted right now, so pick them at runtime:
     * location for the GNSS track, connectedDevice for the Bluetooth adapter, specialUse as fallback
     * (demo car / replay without GPS).
     */
    private fun foregroundTypes(): Int {
        fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
        var types = 0
        if (trips.gpsActive.value && granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        if (types == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        return types
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_TAB, Tab.Dashboard.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2,
            Intent(this, TripService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val s = trips.stats.value
        val lost = (application as ObdApp).controller.reconnecting.value
        val text = if (s == null) "Saving…" else buildString {
            lost?.let { append(it).append(" · ") }
            val sec = (System.currentTimeMillis() - s.startedAt) / 1000
            append(String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60))
            append(" · ${s.readings} readings")
            if (trips.gpsActive.value) append(" · " + Units.distance(s.distanceM))
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (lost != null) "Recording trip – adapter lost" else "Recording trip")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "STOP", stop).build())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "TripService"
        private const val CHANNEL = "trip"
        private const val ID = 43
        private const val ACTION_STOP = "dev.obdscan.STOP_TRIP"
        /** Safety net: a forgotten trip can't drain the battery for more than this. */
        private const val MAX_WAKE_MS = 12 * 60 * 60 * 1000L

        /** Called when a trip starts. Never throws: without the service the trip still records in the foreground. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, TripService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Trip service not started", e)
            }
        }
    }
}
