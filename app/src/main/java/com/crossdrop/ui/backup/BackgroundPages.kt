package com.crossdrop.ui.backup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** The system pages where a person lets CrossDrop work while it is closed. Null = this phone doesn't have the page, or doesn't let apps open it. */
internal object BackgroundPages {
    /** "App launch" on Honor (`com.hihonor`) and Huawei. */
    fun appLaunch(context: Context): Intent? = listOf("com.hihonor.systemmanager", "com.huawei.systemmanager").firstNotNullOfOrNull { pkg ->
        Intent().setComponent(ComponentName(pkg, "$pkg.startupmgr.ui.StartupNormalAppListActivity")).takeIf { openable(context, it) }
    }

    /** CrossDrop's own battery page (Pixel and others; not in the SDK, but any app may open it). */
    fun appBattery(context: Context): Intent? =
        Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", app(context)).takeIf { openable(context, it) }

    /** The list of all apps with their battery optimization. */
    fun batteryList(context: Context): Intent? = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).takeIf { openable(context, it) }

    fun appInfo(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app(context))

    /** Opens the first page that works. */
    fun open(context: Context, pages: List<Intent>): Boolean =
        pages.any { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }

    private fun app(context: Context) = Uri.fromParts("package", context.packageName, null)

    private fun openable(context: Context, page: Intent): Boolean =
        context.packageManager.resolveActivity(page, 0)?.activityInfo?.let { it.exported && it.permission == null } == true
}
