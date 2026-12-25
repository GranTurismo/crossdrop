package com.crossdrop.backup

import com.crossdrop.core.backup.AutoPhotos
import com.crossdrop.core.i18n.tr
import com.crossdrop.core.i18n.trPlural
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * "New screenshot from Pixel": said at once for the first photo, then at most every [gapMs] with everything that came meanwhile, so
 * thirty photos in a row are two messages, not thirty. A backup in several batches is one message, at its end. (Swift twin: `PhotoNotices`.)
 */
class ArrivalNotices(private val scope: CoroutineScope, private val gapMs: Long = 30_000, private val show: (Notice) -> Unit) {

    data class Notice(val phone: String, val files: Int, val newest: File, val screenshot: Boolean) {
        val title: String get() =
            if (screenshot) tr("New screenshot from {0}", phone)
            else trPlural(files, "New photo from {0}", "{n} new photos and videos from {0}", phone)
    }

    private class Phone { val files = ArrayList<File>(); var quiet = false }
    private val phones = HashMap<String, Phone>()

    /** [files] were just filed. [more]: the same backup goes on with another batch. */
    fun arrived(pairId: String, phone: String, files: List<File>, more: Boolean) {
        synchronized(phones) {
            val p = phones.getOrPut(pairId) { Phone() }
            p.files += files
            if (more || p.quiet || p.files.isEmpty()) return
            p.quiet = true
        }
        say(pairId, phone)
        scope.launch {
            while (true) {
                delay(gapMs)
                synchronized(phones) {
                    val p = phones.getValue(pairId)
                    if (p.files.isEmpty()) { p.quiet = false; return@launch }
                }
                say(pairId, phone)
            }
        }
    }

    private fun say(pairId: String, phone: String) {
        val files = synchronized(phones) { phones.getValue(pairId).files.let { f -> f.toList().also { f.clear() } } }
        val newest = files.maxByOrNull { it.lastModified() } ?: return
        show(Notice(phone, files.size, newest, screenshot = files.size == 1 && AutoPhotos.isScreenshot(null, newest.name)))
    }
}
