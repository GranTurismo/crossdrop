package com.crossdrop.backup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PersistableBundle
import android.provider.MediaStore
import android.util.Log
import com.crossdrop.CrossDropApp
import com.crossdrop.core.backup.AutoPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Photos go to the computer by themselves, with CrossDrop closed. Two system jobs, and nothing running in between:
 *
 * - **watch**: Android starts it when the photo library changes (a content trigger). It sends what is new, then sets itself up again.
 * - **catch up**: only while something waits for the computer (away from home, computer off). It needs Wi-Fi, so coming home starts it,
 *   and it tries again less and less often ([AutoPhotos.retryMinutes]).
 *
 * Neither survives a restart of the phone (a content trigger can't be persisted): [PhotoJobsReceiver] sets them up again.
 */
object PhotoJobs {
    private const val WATCH = 4101
    private const val CATCH_UP = 4102
    private const val ATTEMPT = "attempt"
    private const val WITHOUT_WIFI_MS = 30 * 60_000L

    private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)
    private fun job(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, PhotoJobService::class.java))

    /** Bring the jobs in line with the setting. Safe to call often: a job that is already set up (or running) stays as it is. */
    fun sync(context: Context, on: Boolean) {
        runCatching {
            val s = scheduler(context)
            if (!on) { s.cancel(WATCH); s.cancel(CATCH_UP) } else if (s.getPendingJob(WATCH) == null) watch(context)
        }.onFailure { Log.w(TAG, "couldn't set up", it) }
    }

    /** (Again) wait for the next photo. Changes since the last trigger are not lost: the system hands them to the new job. */
    fun watch(context: Context) {
        val flags = JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
        runCatching {
            scheduler(context).schedule(
                job(context, WATCH)
                    .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, flags))
                    .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, flags))
                    .setTriggerContentUpdateDelay(1_000)     // a burst of photos is one run
                    .setTriggerContentMaxDelay(10_000)
                    .build(),
            )
        }.onFailure { Log.w(TAG, "couldn't watch", it) }
    }

    /**
     * Try again later: when there is Wi-Fi, and (for a big old library, [charging]) on the charger.
     *
     * A phone that shares its own hotspot is never "on Wi-Fi" for the system, though the computer may be right there on the hotspot. So
     * with a hotspot on the job doesn't ask for Wi-Fi, and else it runs once in a while without it (a look at the network, no more).
     */
    fun catchUp(context: Context, attempt: Int, charging: Boolean = false, now: Boolean = false) {
        val hosting = com.crossdrop.net.HostedLinks(context).find().isNotEmpty()
        val wait = if (now) 0 else AutoPhotos.retryMinutes(attempt) * 60_000
        val wifi = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)      // a VPN on top doesn't hide the Wi-Fi
            .build()
        runCatching {
            scheduler(context).schedule(
                job(context, CATCH_UP)
                    .apply {
                        if (!hosting) setRequiredNetwork(wifi)
                        // The deadline overrules every condition, the charger too: only where Wi-Fi is the one thing to wait for.
                        if (!hosting && !charging) setOverrideDeadline(wait + WITHOUT_WIFI_MS)
                    }
                    .setRequiresCharging(charging)
                    .setMinimumLatency(wait)
                    .setExtras(PersistableBundle().apply { putInt(ATTEMPT, attempt) })
                    .build(),
            )
        }.onFailure { Log.w(TAG, "couldn't plan a retry", it) }
    }

    internal fun isWatch(p: JobParameters) = p.jobId == WATCH
    internal fun attempt(p: JobParameters) = p.extras.getInt(ATTEMPT, 0)
    internal const val TAG = "PhotoJobs"
}

class PhotoJobService : JobService() {
    private val running = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as CrossDropApp).container
        val job = container.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val left = try {
                container.backup.runInBackground()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(PhotoJobs.TAG, "run failed", e)
                BackupManager.Left.NEW
            }
            if (running.remove(params.jobId) == null) return@launch       // stopped meanwhile: onStopJob has planned what's next
            val watching = container.backup.watching
            val attempt = if (PhotoJobs.isWatch(params)) 0 else PhotoJobs.attempt(params) + 1
            // Watching goes on before this job ends, so a photo taken in between isn't missed.
            if (watching && PhotoJobs.isWatch(params)) PhotoJobs.watch(applicationContext)
            jobFinished(params, false)
            if (!watching) return@launch
            // No Wi-Fi: the job itself waits for it, so coming home is enough. (Only once without a pause, should the two disagree on "Wi-Fi".)
            if (left != BackupManager.Left.NOTHING) PhotoJobs.catchUp(
                applicationContext, attempt,
                charging = left == BackupManager.Left.OLD, now = left == BackupManager.Left.NO_WIFI && attempt == 0,
            )
        }
        running[params.jobId] = job
        job.start()
        return true
    }

    /** Android wants the time back (about ten minutes are allowed). What was sent is recorded; the rest goes next time. */
    override fun onStopJob(params: JobParameters): Boolean {
        val job = running.remove(params.jobId) ?: return false
        job.cancel()
        if ((application as CrossDropApp).container.backup.watching) {
            if (PhotoJobs.isWatch(params)) PhotoJobs.watch(applicationContext)
            PhotoJobs.catchUp(applicationContext, attempt = 0)
        }
        return false
    }
}

/** The phone restarted or CrossDrop was updated: both clear the jobs. Creating the app has set them up again; this is what creates it. */
class PhotoJobsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val backup = (context.applicationContext as? CrossDropApp)?.container?.backup ?: return
        backup.watchAgain()
        // What was waiting for the computer before the restart still is.
        if (backup.watching) PhotoJobs.catchUp(context, attempt = 0, now = true)
    }
}
