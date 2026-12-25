package com.crossdrop.backup

import com.crossdrop.core.backup.BackupIndex
import com.crossdrop.core.delta.DeltaReceiver
import com.crossdrop.core.delta.FileDeltaStore
import com.crossdrop.core.i18n.tr
import com.crossdrop.core.pairing.PairingStore
import com.crossdrop.core.protocol.DeclineReason
import com.crossdrop.core.protocol.FileMeta
import com.crossdrop.core.protocol.Offer
import com.crossdrop.core.protocol.VerifyItem
import com.crossdrop.core.protocol.decode
import com.crossdrop.core.protocol.encode
import com.crossdrop.net.BackupReceiver
import com.crossdrop.net.SessionStatus
import com.crossdrop.storage.HistoryStore
import com.crossdrop.storage.InboxStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * This computer as the backup of a paired phone: batches arrive without a prompt, are staged per batch,
 * then filed as `<root>/<phone>/<year>/<month>/<name>` with their original dates. An index per pairing
 * (key → path, size, BLAKE3 root) skips what is already here, even under another name, and answers the
 * phone's "do you still hold these?" by re-reading the files before it frees up space.
 *
 * The phone counts a batch as safe the moment it has arrived, before it is filed here, so an arrived photo is never
 * dropped: its staging folder is only removed once every file is in the backup folder. A batch that couldn't be filed
 * (drive unplugged, disk full, a crash) waits and is filed with the next batch or at the next launch ([recover]).
 */
class DesktopBackupReceiver(
    private val pairings: PairingStore,
    private val history: HistoryStore,
    /** Where backups go; each phone gets its own folder inside. */
    private val root: () -> File,
    /** Staging and indexes: app state, never inside the backup folder. */
    private val stateDir: File,
    private val folderNames: FolderNames,
    /** New files were just filed for a phone; `more` when the same backup goes on with another batch. */
    private val onArrived: (pairId: String, phone: String, files: List<File>, more: Boolean) -> Unit = { _, _, _, _ -> },
) : BackupReceiver {

    /** Remembers which folder each pairing's backup lives in, so renaming the phone doesn't start a new one. */
    interface FolderNames {
        fun get(pairId: String): String?
        fun put(pairId: String, name: String)
    }

    data class Summary(val pairId: String, val deviceName: String, val folder: File, val items: Int, val lastAt: Long, val lastAdded: Int)

    private val _last = MutableStateFlow<Map<String, Summary>>(emptyMap())
    /** The latest batch filed per pairing, for Settings ("last backup 2 min ago, 12 new"). */
    val last: StateFlow<Map<String, Summary>> = _last

    private val _cannotSave = MutableStateFlow(false)
    /** The backup folder can't be written right now (its drive is gone or full); Settings says so. */
    val cannotSave: StateFlow<Boolean> = _cannotSave

    private val lock = Mutex()
    private val indexes = HashMap<String, BackupIndex>()
    /** Staging folders handed to a transfer since launch: [recover] must leave them alone. */
    private val receiving = HashSet<String>()

    private fun pairDir(pairId: String) = File(stateDir, "backup-in/$pairId")

    /**
     * Where a batch is put together. Named after its content, so the same batch sent again continues where it stopped and
     * a different one never shares a folder with a batch that is still being filed.
     */
    private fun staging(pairId: String, offer: Offer): File {
        val sha = MessageDigest.getInstance("SHA-256")
        for (f in offer.files) sha.update("${f.key ?: f.name}\n${f.size}\n".toByteArray())
        return File(pairDir(pairId), RECEIVING + sha.digest().take(16).joinToString("") { "%02x".format(Locale.ROOT, it) })
    }

    private fun stagedName(offer: Offer, meta: FileMeta): String {
        val i = offer.files.indexOfFirst { it === meta }.takeIf { it >= 0 } ?: offer.files.indexOf(meta)
        return "%05d_%s".format(Locale.ROOT, maxOf(i, 0), InboxStore.sanitizeName(meta.name))
    }

    /** The folder of [pairId]'s backup, fixed the first time it is used. */
    fun folderFor(pairId: String): File {
        val name = folderNames.get(pairId) ?: run {
            val base = InboxStore.sanitizeName(pairings.get(pairId)?.name ?: "Phone")
            var n = base
            var i = 2
            while (File(root(), n).exists()) n = "$base ($i)".also { i++ }
            folderNames.put(pairId, n)
            n
        }
        return File(root(), name)
    }

    fun index(pairId: String): BackupIndex = synchronized(indexes) {
        // The person may have picked another backup folder since: new photos go there from now on.
        val folder = folderFor(pairId)
        indexes[pairId]?.takeIf { it.root == folder }
            ?: BackupIndex(File(stateDir, "backup-$pairId.json"), folder).also { indexes[pairId] = it }
    }

    override fun refusal(pairId: String, offer: Offer): String? {
        val folder = folderFor(pairId)
        stateDir.mkdirs()
        val need = offer.files.sumOf { it.size } + SPARE_BYTES
        // 0 = the system can't tell (some network drives): let it try.
        val room = canWrite(folder) && listOf(folder, stateDir).all { d -> d.usableSpace.let { it == 0L || it >= need } }
        _cannotSave.value = !room
        return if (room) null else DeclineReason.STORAGE
    }

    private fun canWrite(folder: File): Boolean = runCatching {
        folder.mkdirs()
        File.createTempFile(".crossdrop", ".tmp", folder).delete()
    }.getOrDefault(false)

    override fun storeFor(pairId: String, offer: Offer): DeltaReceiver {
        val dir = staging(pairId, offer)
        synchronized(receiving) { receiving += dir.path }
        dir.mkdirs()
        // Enough to file the batch later without the phone, should we be stopped right after the last byte.
        File(dir, OFFER).writeBytes(offer.encode())
        // Received chunks are kept per phone: a batch that comes back with one photo more still reuses them.
        return FileDeltaStore(dir, pairDir(pairId)) { stagedName(offer, it) }
    }

    override fun batchFile(pairId: String, offer: Offer, meta: FileMeta): File =
        File(staging(pairId, offer).apply { mkdirs() }, stagedName(offer, meta))

    override suspend fun importBatch(pairId: String, peerName: String, offer: Offer, files: List<File>, roots: List<String>?) {
        val dir = withContext(Dispatchers.IO) { arrived(pairId, staging(pairId, offer), roots) }
        lock.withLock {
            withContext(Dispatchers.IO) {
                val new = (file(pairId, dir) ?: Filed()) + fileWaiting(pairId)
                noteRun(pairId, peerName, new)
                val more = offer.batch?.let { it.index < it.count - 1 } == true
                runCatching { onArrived(pairId, pairings.get(pairId)?.name ?: peerName, new.files, more) }
            }
        }
    }

    /** Mark a batch as complete and take it out of the way of the next one. Returns where it is now. */
    private fun arrived(pairId: String, dir: File, roots: List<String>?): File {
        File(dir, ROOTS).writeText(roots?.joinToString("\n").orEmpty())
        val done = File(pairDir(pairId), ARRIVED + dir.name.removePrefix(RECEIVING) + "-" + System.nanoTime().toString(36))
        return synchronized(receiving) {
            if (dir.renameTo(done)) { receiving -= dir.path; done } else dir
        }
    }

    /**
     * Move a complete batch into the backup folder. Its staging folder goes away only when everything in it is filed.
     * Returns the new files that made, or null when some of it still waits.
     */
    private fun file(pairId: String, dir: File): Filed? {
        val offer = runCatching { File(dir, OFFER).readBytes().decode<Offer>() }.getOrNull() ?: return null
        val roots = runCatching { File(dir, ROOTS).readLines() }.getOrNull()?.takeIf { it.size == offer.files.size }
        val index = index(pairId)
        val folder = index.root
        val bookkeeping = FileDeltaStore(dir, pairDir(pairId))
        val added = HashMap<String, BackupIndex.Item>()
        var made = Filed()
        var waiting = false
        offer.files.forEachIndexed { i, meta ->
            val f = File(dir, stagedName(offer, meta)).takeIf { it.isFile } ?: return@forEachIndexed
            val key = meta.key ?: return@forEachIndexed
            val root = roots?.get(i) ?: runCatching { BackupIndex.blake3Hex(f) }.getOrNull()
            if (root == null) { waiting = true; return@forEachIndexed }
            val now = System.currentTimeMillis()
            // Already here under this key, or the same bytes under another (a reinstall, a renamed file): keep one copy.
            val known = index.get(key)?.takeIf { it.root == root && index.resolve(it.path)?.isFile == true }
                ?: index.findContent(root, meta.size)?.takeIf { index.resolve(it.path)?.isFile == true }
                ?: added.values.firstOrNull { it.root == root && it.size == meta.size }   // earlier in this batch
            bookkeeping.forget(f)
            if (known != null) {
                added[key] = known.copy(at = now)
                f.delete()
                return@forEachIndexed
            }
            val target = place(f, File(folder, monthFolder(meta.mtime)), InboxStore.sanitizeName(meta.name))
            if (target == null) { waiting = true; return@forEachIndexed }
            meta.mtime?.takeIf { it > 0 }?.let { runCatching { target.setLastModified(it) } }
            added[key] = BackupIndex.Item(target.relativeTo(folder).invariantSeparatorsPath, meta.size, root, now)
            made += Filed(listOf(target), meta.size)
        }
        index.put(added)
        _cannotSave.value = waiting
        if (waiting) return null
        dir.deleteRecursively()
        return made
    }

    /** [f] as a new file in [dir], or null with [f] untouched. A half-made copy never carries a photo's name. */
    private fun place(f: File, dir: File, name: String): File? = runCatching {
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val target = uniqueFile(dir, name)
        if (f.renameTo(target)) return target
        // Another drive: copy beside the target, then swap in.
        val part = File.createTempFile(".crossdrop", ".part", dir)
        try {
            f.copyTo(part, overwrite = true)
            if (part.length() != f.length() || !part.renameTo(target)) return null
        } finally { part.delete() }
        f.delete()
        target
    }.getOrNull()

    /** File what earlier batches left waiting (the drive is back, there is room again). */
    private fun fileWaiting(pairId: String): Filed =
        pairDir(pairId).listFiles { d -> d.isDirectory && d.name.startsWith(ARRIVED) }.orEmpty()
            .sortedBy { it.lastModified() }.fold(Filed()) { sum, d -> sum + (runCatching { file(pairId, d) }.getOrNull() ?: Filed()) }

    /**
     * At launch: file batches that had fully arrived when CrossDrop stopped or couldn't save, and drop unfinished ones the
     * phone hasn't come back to for [KEEP_DAYS] days.
     */
    suspend fun recover() = lock.withLock {
        withContext(Dispatchers.IO) {
            val old = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
            for (pairId in pairings.devices.value.map { it.id }) runCatching {
                for (dir in pairDir(pairId).listFiles { d -> d.isDirectory && d.name.startsWith(RECEIVING) }.orEmpty()) {
                    val offer = runCatching { File(dir, OFFER).readBytes().decode<Offer>() }.getOrNull()
                    val complete = offer != null && offer.files.all { File(dir, stagedName(offer, it)).length() == it.size }
                    synchronized(receiving) {
                        if (dir.path in receiving) return@synchronized
                        if (complete) dir.renameTo(File(dir.parentFile, ARRIVED + dir.name.removePrefix(RECEIVING)))
                        else if (dir.lastModified() < old) dir.deleteRecursively()
                    }
                }
                File(pairDir(pairId), ".staging").listFiles().orEmpty().filter { it.lastModified() < old }.forEach { it.delete() }
                fileWaiting(pairId)
            }
        }
    }

    /** New files added to the backup folder. */
    private data class Filed(val files: List<File> = emptyList(), val bytes: Long = 0) {
        operator fun plus(o: Filed) = Filed(files + o.files, bytes + o.bytes)
    }

    private fun noteRun(pairId: String, peerName: String, new: Filed) {
        val name = pairings.get(pairId)?.name ?: peerName
        val now = System.currentTimeMillis()
        _last.update { all ->
            // Batches of one run arrive minutes apart at most: count the run's new files together.
            val sameRun = all[pairId]?.takeIf { now - it.lastAt < RUN_GAP_MS }
            val index = index(pairId)
            all + (pairId to Summary(pairId, name, index.root, index.size(), now, (sameRun?.lastAdded ?: 0) + new.files.size))
        }
        if (new.files.isNotEmpty()) runCatching {
            history.addBackup(HistoryStore.Entry(
                ts = now, direction = "RECEIVING", peerName = name, summary = tr("Phone backup"),
                files = new.files.size, bytes = new.bytes, status = "COMPLETED",
            ))
        }
    }

    override fun verify(pairId: String, items: List<VerifyItem>): List<String> = index(pairId).verify(items)

    override fun batchEnded(pairId: String, status: SessionStatus, error: String?) = Unit

    /** Forget a pairing's index and staging (the files stay where they are). */
    fun forget(pairId: String) {
        synchronized(indexes) { indexes.remove(pairId) }
        File(stateDir, "backup-$pairId.json").delete()
        File(stateDir, "backup-in/$pairId").deleteRecursively()
    }

    private fun monthFolder(mtime: Long?): String {
        // Not translated, and always 0-9: a folder name must not change with the app's or the system's language.
        if (mtime == null || mtime <= 0) return "Undated"
        val d = Instant.ofEpochMilli(mtime).atZone(ZoneId.systemDefault())
        return "%04d/%02d".format(Locale.ROOT, d.year, d.monthValue)
    }

    private companion object {
        const val RUN_GAP_MS = 10 * 60_000L
        /** Staging folders: a batch still arriving, and one that arrived and waits to be filed. */
        const val RECEIVING = "in-"
        const val ARRIVED = "done-"
        const val OFFER = "offer.json"
        const val ROOTS = "roots.txt"
        const val KEEP_DAYS = 14
        const val SPARE_BYTES = 100L * 1024 * 1024
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        var i = 1
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        while (f.exists()) { f = File(dir, "$stem ($i)$ext"); i++ }
        return f
    }
}
