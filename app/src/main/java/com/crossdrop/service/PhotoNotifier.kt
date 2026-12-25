package com.crossdrop.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.crossdrop.MainActivity
import com.crossdrop.R
import com.crossdrop.core.i18n.tr
import com.crossdrop.core.i18n.trPlural

/**
 * "3 new photos are on MacBook": silent, no icon in the status bar, one line that counts up until it is swiped away. It says that the
 * photos arrived, and an app whose notifications are seen is also given more time in the background than one nobody ever looks at.
 */
object PhotoNotifier {
    private const val CHANNEL = "auto_photos"
    private const val ID = 45
    private const val COUNT = "count"

    fun sent(context: Context, computer: String, files: Int) {
        if (files <= 0) return
        if (android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Photos that went to your computer"), NotificationManager.IMPORTANCE_MIN))
        val before = runCatching { nm.activeNotifications.firstOrNull { it.id == ID }?.notification?.extras?.getInt(COUNT) }.getOrNull() ?: 0
        val all = before + files
        val open = PendingIntent.getActivity(
            context, 3, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(trPlural(all, "1 new photo is on {0}", "{n} new photos are on {0}", computer))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addExtras(Bundle().apply { putInt(COUNT, all) })
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, notification) }
    }
}
