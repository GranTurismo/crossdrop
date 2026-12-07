package com.crossdrop.service

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/**
 * Keeps the phone from dozing off while something is being moved: without this the processor may sleep as soon as the
 * screen goes dark, foreground service or not, and the transfer crawls from one wake-up to the next.
 *
 * [hold] is called on every progress report and costs nothing in between. The processor lock also runs out by itself
 * ([TIMEOUT_MS]), so a transfer that hangs can't drain the battery. Main thread only.
 */
internal class KeepAwake(context: Context) {
    private val cpu: PowerManager.WakeLock? =
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "crossdrop:transfer")
            ?.apply { setReferenceCounted(false) }

    /**
     * Up to Android 13 this stops the Wi-Fi radio's power saving, screen on or off. From Android 14 the system turns it into the
     * *low latency* lock, which needs the screen on and, says its documentation, may lower the throughput: not taken there.
     */
    @Suppress("DEPRECATION")
    private val wifi: WifiManager.WifiLock? =
        if (Build.VERSION.SDK_INT >= 34) null
        else (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "crossdrop:transfer")
            ?.apply { setReferenceCounted(false) }

    private var heldSince = 0L

    fun hold() {
        val now = SystemClock.elapsedRealtime()
        if (heldSince > 0 && now - heldSince < REFRESH_MS) return
        heldSince = now
        runCatching {
            cpu?.acquire(TIMEOUT_MS)                    // again = the timeout starts over
            wifi?.takeIf { !it.isHeld }?.acquire()
        }.onFailure { Log.w("KeepAwake", "couldn't keep the phone awake", it) }
    }

    fun release() {
        if (heldSince == 0L) return
        heldSince = 0
        runCatching { cpu?.takeIf { it.isHeld }?.release() }
        runCatching { wifi?.takeIf { it.isHeld }?.release() }
    }

    companion object {
        private const val REFRESH_MS = 60_000L
        private const val TIMEOUT_MS = 10 * 60_000L

        /** No news from a transfer for this long: let the phone sleep. Longer than the 10 minutes a lost send keeps retrying. */
        const val QUIET_MS = 11 * 60_000L

        /** The same for a browser download ("Send to anyone"), where nobody says goodbye. */
        const val SHARE_QUIET_MS = 60_000L
    }
}
