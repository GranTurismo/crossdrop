package com.crossdrop.review

import android.app.Activity
import android.content.Context

/**
 * The FOSS build (F-Droid and the APK on GitHub releases) has no store to rate in: it never asks. Same public
 * API as the Play build's `src/play/java/com/crossdrop/review/ReviewPrompter.kt`, so the app code is shared.
 */
@Suppress("UNUSED_PARAMETER")
class ReviewPrompter(context: Context) {
    /** A transfer ended well ([success]) or badly; nothing is counted here. */
    fun onTransfer(success: Boolean) = Unit

    /** Nothing to ask for: there is no store sheet in this build. */
    fun maybeAsk(activity: Activity) = Unit
}
