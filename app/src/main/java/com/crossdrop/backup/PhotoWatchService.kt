package com.crossdrop.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import com.crossdrop.CrossDropApp
import com.crossdrop.MainActivity
import com.crossdrop.R
import com.crossdrop.core.backup.AutoMode
import com.crossdrop.core.backup.AutoPhotos
import com.crossdrop.core.i18n.tr
import com.crossdrop.ui.backup.BackgroundPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Watches for new photos on phones that don't start our [PhotoJobs]: a small permanent notification keeps CrossDrop awake instead.
 *
 * Honor (600 Pro, Android 17) holds the job back (pending reason "app") the moment a photo makes it ready: 2.5 minutes with the app only
 * minimised, until it is opened once it was swiped away. With this service a photo went in 8 s, swiped away too, as long as "App launch"
 * is set by hand (`BackgroundStep` in the photo screen). Elsewhere the jobs do the work and this never runs.
 */
class PhotoWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Something may have to go. One waiting signal is enough: a run looks at everything. */
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val photos = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) { wake.trySend(Unit) }
    }
    private val wifi = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { wake.trySend(Unit) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        show()
        running = true
        for (library in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            runCatching { contentResolver.registerContentObserver(library, true, photos) }.onFailure { Log.w(PhotoJobs.TAG, "couldn't watch", it) }
        }
        runCatching {
            getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), wifi,
            )
        }
        wake.trySend(Unit)                                           // what came while nobody watched
        scope.launch { work() }
        Log.w(PhotoJobs.TAG, "watching")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        show()
        if (!(application as CrossDropApp).container.backup.watching) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    private suspend fun work() {
        val backup = (application as CrossDropApp).container.backup
        var attempt = 0
        var left = BackupManager.Left.NOTHING
        while (true) {
            // A photo, Wi-Fi or, while something waits for the computer, the next look for it.
            if (left == BackupManager.Left.NOTHING) wake.receive()
            else if (withTimeoutOrNull(AutoPhotos.retryMinutes(attempt) * 60_000) { wake.receive() } == null) attempt++ else attempt = 0
            delay(SETTLE_MS)                                         // a burst of photos is one run
            wake.tryReceive()
            left = awake {
                try {
                    backup.runInBackground()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(PhotoJobs.TAG, "run failed", e)
                    BackupManager.Left.NEW
                }
            }
            Log.w(PhotoJobs.TAG, "looked, left: $left")
        }
    }

    private suspend fun <T> awake(block: suspend () -> T): T {
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "crossdrop:photos")
        lock.acquire(RUN_LIMIT_MS)
        try { return block() } finally { runCatching { if (lock.isHeld) lock.release() } }
    }

    private fun show() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        runCatching { if (type != 0) startForeground(ID, notification(), type) else startForeground(ID, notification()) }
            .onFailure { Log.w(PhotoJobs.TAG, "not allowed to stay", it); stopSelf() }
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Watching for new photos"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val container = (application as CrossDropApp).container
        val computer = container.pairings.devices.value.firstOrNull { it.backup }?.name
        val open = PendingIntent.getActivity(
            this, 4, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                when {
                    computer == null -> "CrossDrop"
                    container.backup.state.value.mode == AutoMode.SCREENSHOTS -> tr("New screenshots go to {0}", computer)
                    else -> tr("New photos go to {0}", computer)
                },
            )
            .setOngoing(true).setSilent(true).setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        running = false
        runCatching { contentResolver.unregisterContentObserver(photos) }
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifi) }
        scope.cancel()
        Log.w(PhotoJobs.TAG, "stopped watching")
        super.onDestroy()
    }

    companion object {
        private const val ID = 46
        private const val CHANNEL = "photo_watch"
        private const val SETTLE_MS = 1_500L
        private const val RUN_LIMIT_MS = 10 * 60_000L

        @Volatile private var running = false

        /** Only where the system won't start the jobs. */
        fun needed(context: Context): Boolean = BackgroundPages.appLaunch(context) != null

        /** Safe to call often. Android allows the start while CrossDrop is on screen, after a restart of the phone and after an update. */
        fun sync(context: Context, on: Boolean) {
            val i = Intent(context, PhotoWatchService::class.java)
            if (!on || !needed(context)) {
                // One that is still starting must reach startForeground first, or Android ends the app: it looks at the setting itself.
                if (running) runCatching { context.stopService(i) }
            } else if (!running) {
                runCatching { context.startForegroundService(i) }.onFailure { Log.w(PhotoJobs.TAG, "couldn't start watching: ${it.javaClass.simpleName}") }
            }
        }
    }
}
