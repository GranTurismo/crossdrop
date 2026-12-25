package com.crossdrop.core.backup

/** What a phone sends to its computer by itself. The names are stored: don't rename them. */
enum class AutoMode {
    /** Only when the person taps "Back up now". */
    NOTHING,
    /** Screenshots taken from now on. */
    SCREENSHOTS,
    /** Camera photos, videos and screenshots taken from now on (not what chat apps save). */
    NEW,
    /** The whole library, old and new. */
    EVERYTHING,
}

/**
 * Which of the phone's photos and videos belong to the backup. "From now on" counts from when the person chose it, and
 * keeps counting when they widen or narrow the choice: going from screenshots to all new photos adds camera photos from
 * that moment, and a screenshot still waiting for the computer isn't dropped.
 */
data class AutoRule(val mode: AutoMode, val shotsSince: Long = 0, val newSince: Long = 0) {

    val automatic: Boolean get() = mode != AutoMode.NOTHING

    fun switchTo(next: AutoMode, now: Long): AutoRule {
        val counting = mode == AutoMode.SCREENSHOTS || mode == AutoMode.NEW
        return AutoRule(
            next,
            shotsSince = if (counting && shotsSince > 0) shotsSince else now,
            newSince = if (mode == AutoMode.NEW && newSince > 0) newSince else now,
        )
    }

    /** [folder] is the item's folder on the phone ("DCIM/Camera/"), [addedAt] when it appeared there (epoch ms). */
    fun covers(folder: String?, name: String, addedAt: Long): Boolean = when (mode) {
        AutoMode.EVERYTHING, AutoMode.NOTHING -> true
        AutoMode.SCREENSHOTS -> addedAt >= shotsSince && AutoPhotos.isScreenshot(folder, name)
        AutoMode.NEW ->
            if (AutoPhotos.isScreenshot(folder, name)) addedAt >= shotsSince
            else addedAt >= newSince && AutoPhotos.isCamera(folder, name)
    }
}

object AutoPhotos {
    /** Every maker keeps them in a "Screenshots" folder (Pictures/, DCIM/ or below), whatever the phone's language. */
    fun isScreenshot(folder: String?, name: String): Boolean =
        folder.orEmpty().split('/').any { it.equals("Screenshots", true) || it.equals("Screenshot", true) } ||
            name.startsWith("Screenshot", ignoreCase = true)

    /** Cameras (GCam and its ports included) save below DCIM; chat apps, downloads and editors don't. */
    fun isCamera(folder: String?, name: String): Boolean {
        val path = folder.orEmpty().trim('/')
        if (path.substringBefore('/').equals("DCIM", true)) return true
        // A few camera apps save straight into Pictures or Movies; there only the name tells a camera's file from an app's.
        return (path.equals("Pictures", true) || path.equals("Movies", true)) && CAMERA_NAME.containsMatchIn(name)
    }

    /** IMG_20261225_202142.jpg, VID_…, PXL_…; not WhatsApp's IMG-20261225-WA0001.jpg. */
    private val CAMERA_NAME = Regex("^(IMG|VID|PXL|MVIMG)_\\d{8}_\\d{6}", RegexOption.IGNORE_CASE)

    /**
     * How long to leave an item alone before sending it, in ms (0 = go). Cameras save a quick version first and write the finished
     * photo over it seconds later; sending at once would put both on the computer. [modifiedSec] is the file's own time.
     */
    fun settleMs(modifiedSec: Long, nowMs: Long, screenshot: Boolean): Long {
        val need = if (screenshot) SHOT_SETTLE_MS else CAMERA_SETTLE_MS
        val age = nowMs - modifiedSec * 1000
        // A time in the future says nothing about when it was written (a wrong clock, a copied file).
        return if (age < -CLOCK_SLACK_MS || age >= need) 0 else need - age
    }

    const val SHOT_SETTLE_MS = 1_500L
    const val CAMERA_SETTLE_MS = 8_000L
    private const val CLOCK_SLACK_MS = 2_000L

    /** Minutes until the next try when the computer isn't there: 5, 10, 20, 40, then hourly. */
    fun retryMinutes(attempt: Int): Long = minOf(60L, 5L shl attempt.coerceIn(0, 4))
}
