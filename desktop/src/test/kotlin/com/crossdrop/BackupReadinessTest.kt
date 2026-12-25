package com.crossdrop

import com.crossdrop.backup.DesktopBackupReceiver
import com.crossdrop.core.Peer
import com.crossdrop.core.backup.BackupLedger
import com.crossdrop.core.delta.ChunkEntry
import com.crossdrop.core.delta.DeltaReceiver
import com.crossdrop.core.pairing.PairingStore
import com.crossdrop.core.protocol.FileMeta
import com.crossdrop.core.protocol.ItemCategory
import com.crossdrop.core.protocol.Offer
import com.crossdrop.core.protocol.OfferKind
import com.crossdrop.core.transfer.PairSecret
import com.crossdrop.core.transfer.SendOptions
import com.crossdrop.net.BackupItem
import com.crossdrop.net.BackupReceiver
import com.crossdrop.net.BackupRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/** What a phone that sends every new photo by itself asks of the computer: many tiny backups, day after day, none lost. */
class BackupReadinessTest {

    companion object {
        private val home: File = Files.createTempDirectory("crossdrop-ready").toFile()
        @JvmStatic @BeforeClass fun setup() { System.setProperty("crossdrop.home", File(home, "support").path) }
        @JvmStatic @AfterClass fun teardown() { home.deleteRecursively() }
    }

    /** A paired phone and computer; [backups] is the folder the computer files into. */
    private class Pair(home: File, tag: String) {
        val phone = LinkAndBackupTest.Node("Pixel", File(home, "$tag-phone"))
        val mac = LinkAndBackupTest.Node("MacBook", File(home, "$tag-mac"))
        @Volatile var backups = File(mac.root, "Backups")
        val macPairs = PairingStore(File(mac.root, "pairings.json")).also { mac.coordinator.hub.pairings = it }
        val phonePairs = PairingStore(File(phone.root, "pairings.json")).also { phone.coordinator.hub.pairings = it }
        val runner = BackupRunner(phone.coordinator.hub, phone.engine)
        val ledger = BackupLedger(File(phone.root, "ledger.log"))
        private val folders = java.util.concurrent.ConcurrentHashMap<String, String>()
        val rx = receiver().also { mac.coordinator.hub.backupReceiver = it }

        /** The computer's side as the app builds it at launch (a second one = CrossDrop restarted). */
        fun receiver() = DesktopBackupReceiver(
            macPairs, mac.history, root = { backups }, stateDir = File(mac.root, "state"),
            folderNames = object : DesktopBackupReceiver.FolderNames {
                override fun get(pairId: String) = folders[pairId]
                override fun put(pairId: String, name: String) { folders[pairId] = name }
            },
            onArrived = { _, phone, files, more -> told += Told(phone, files.map { it.name }, more) },
        )
        class Told(val phone: String, val files: List<String>, val more: Boolean)
        val told = java.util.concurrent.CopyOnWriteArrayList<Told>()
        lateinit var secret: PairSecret
        val peer get() = Peer(mac.instanceId, "MacBook", mac.endpoint)
        val folder get() = rx.folderFor(secret.id)

        suspend fun connect() = kotlinx.coroutines.coroutineScope {
            await("listener") { if (mac.server.port != 0) Unit else null }
            val agree = launch(Dispatchers.Default) {
                mac.coordinator.hub.respondToPair(await("prompt") { mac.coordinator.hub.pairPrompt.value }, true)
            }
            secret = runner.pair(peer, phonePairs) { }!!
            agree.join()
        }

        fun close() { phone.close(); mac.close() }
    }

    private fun photo(n: Int, bytes: ByteArray, taken: String = "2026-12-24T10:15:00") = BackupItem(
        "p:$n:100",
        FileMeta("PXL_%04d.jpg".format(Locale.ROOT, n), bytes.size.toLong(), "image/jpeg", cat = ItemCategory.PHOTO,
            mtime = java.time.LocalDateTime.parse(taken).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()),
    ) { bytes.inputStream() }

    private fun bytes(n: Int, size: Int = 600_000) = ByteArray(size).also { java.util.Random(n.toLong()).nextBytes(it) }

    @Test fun photosTakenOneAfterAnotherAllArrive() = runBlocking {
        val p = Pair(home, "burst")
        try {
            p.connect()
            // Each new photo is its own little backup, sent the moment the one before is done.
            val shots = (1..40).map { photo(it, bytes(it)) }
            for ((i, _) in shots.withIndex()) {
                val outcome = p.runner.run(p.peer, p.secret, shots.take(i + 1), p.ledger)
                assertTrue("photo ${i + 1}: $outcome", outcome is BackupRunner.Outcome.Done)
            }
            settle(p, 40)
            val missing = (1..40).filter { n ->
                val f = File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, n))
                !f.isFile || !f.readBytes().contentEquals(bytes(n))
            }
            assertEquals("photos the phone counts as safe but the computer doesn't have", emptyList<Int>(), missing)
        } finally { p.close() }
    }

    /** A photo deleted (or damaged) between being listed and being sent must not hold back the others, now or ever. */
    @Test fun onePhotoThatCantBeReadDoesNotBlockTheOthers() = runBlocking {
        val p = Pair(home, "unreadable")
        try {
            p.connect()
            val gone = photo(5, bytes(5)).let { BackupItem(it.key, it.meta) { throw java.io.FileNotFoundException("deleted") } }
            val short = photo(9, bytes(9)).let { BackupItem(it.key, it.meta) { bytes(9).copyOf(1_000).inputStream() } }
            val all = (1..12).map { when (it) { 5 -> gone; 9 -> short; else -> photo(it, bytes(it)) } }
            val r = p.runner.run(p.peer, p.secret, all, p.ledger)
            assertEquals(BackupRunner.Outcome.Done(10, 10 * 600_000L, skipped = 2), r)
            settle(p, 10)
            assertEquals((1..12) - setOf(5, 9), (1..12).filter { n ->
                File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, n)).let { it.isFile && it.readBytes().contentEquals(bytes(n)) } })
            assertEquals(null, p.ledger.get("p:5:100"))
            // It is readable again (or was only half written): the next run takes it.
            assertEquals(BackupRunner.Outcome.Done(2, 2 * 600_000L), p.runner.run(p.peer, p.secret, (1..12).map { photo(it, bytes(it)) }, p.ledger))
        } finally { p.close() }
    }

    /**
     * After a photo that can't be read, the phone sends a smaller batch at once, while the computer may still be putting the
     * last one together. Both use the same received pieces: the old batch tidying up must not take them from the new one.
     */
    @Test fun aBatchThatFollowsAFailedOneAtOnceIsNotDisturbedByIt() = runBlocking {
        val p = Pair(home, "overlap")
        try {
            p.connect()
            p.mac.coordinator.hub.backupReceiver = object : BackupReceiver by p.rx {
                override fun storeFor(pairId: String, offer: Offer): DeltaReceiver {
                    val store = p.rx.storeFor(pairId, offer)
                    return object : DeltaReceiver by store {
                        // The failed batch of two is slow to finish photo 3, and the photo sent again is slower still.
                        override fun publishIndex(file: File, chunks: List<ChunkEntry>, root: String) {
                            store.publishIndex(file, chunks, root)
                            if (offer.files.size == 2) Thread.sleep(500)
                        }
                        override fun targetFor(meta: FileMeta): File {
                            if (offer.files.size == 1) Thread.sleep(1_000)
                            return store.targetFor(meta)
                        }
                    }
                }
            }
            val short = photo(4, bytes(4)).let { BackupItem(it.key, it.meta) { bytes(4).copyOf(1_000).inputStream() } }
            val r = p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2)), photo(3, bytes(3)), short), p.ledger)
            assertEquals(BackupRunner.Outcome.Done(3, 3 * 600_000L, skipped = 1), r)
            settle(p, 3)
            for (n in 1..3) assertArrayEquals(bytes(n), File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, n)).readBytes())
        } finally { p.close() }
    }

    /** The phone walked out of the Wi-Fi mid-batch and came back: the old connection never says goodbye. */
    @Test fun aConnectionThatDiedSilentlyDoesNotHoldUpTheNextBackup() = runBlocking {
        val p = Pair(home, "silent")
        val hang = java.util.concurrent.CountDownLatch(1)
        try {
            p.connect()
            val stuck = photo(1, bytes(1)).let { item ->
                com.crossdrop.core.transfer.OutgoingFile(item.meta.copy(key = item.key)) {
                    object : java.io.InputStream() {
                        override fun read(): Int { hang.await(); return -1 }
                        override fun read(b: ByteArray, off: Int, len: Int): Int { hang.await(); return -1 }
                    }
                }
            }
            val old = launch(Dispatchers.IO) {
                p.phone.coordinator.hub.sendNow(p.peer, listOf(stuck), SendOptions(kind = OfferKind.BACKUP, pairKey = p.secret.key))
            }
            await("the first batch is on its way") { p.mac.coordinator.hub.sessions.value.firstOrNull { it.kind == OfferKind.BACKUP } }
            val r = withTimeoutOrNull(12_000) { p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2))), p.ledger) }
            assertEquals(BackupRunner.Outcome.Done(2, 2 * 600_000L), r)
            settle(p, 2)
            for (n in 1..2) assertArrayEquals(bytes(n), File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, n)).readBytes())
            hang.countDown(); old.join()
        } finally { hang.countDown(); p.close() }
    }

    /** The computer says "new photo from Pixel": once per backup, and not for photos it already had. */
    @Test fun theComputerHearsWhatIsNewAndWhenABackupIsComplete() = runBlocking {
        val p = Pair(home, "told")
        try {
            p.connect()
            p.runner.run(p.peer, p.secret, (1..150).map { photo(it, bytes(it, 2_000)) }, p.ledger)     // two batches
            settle(p, 150)
            // Told after every batch, "more to come" until the last. A fast second batch may be filed together with the first.
            assertEquals(listOf(true, false), p.told.map { it.more })
            assertEquals(150, p.told.sumOf { it.files.size })
            assertEquals("Pixel", p.told[0].phone)
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1, 2_000)).let { BackupItem("p:900:1", it.meta, it.open) }), p.ledger)
            delay(300)
            assertEquals("the same bytes again are not news", emptyList<String>(), p.told.last().files)
        } finally { p.close() }
    }

    /** The backup folder on a slow or external drive: filing photo 1 is still going on while photo 2 arrives. */
    @Test fun aSlowBackupDriveLosesNothing() = runBlocking {
        val p = Pair(home, "slow")
        try {
            p.connect()
            p.mac.coordinator.hub.backupReceiver = object : BackupReceiver by p.rx {
                override suspend fun importBatch(pairId: String, peerName: String, offer: Offer, files: List<File>, roots: List<String>?) {
                    delay(300)
                    p.rx.importBatch(pairId, peerName, offer, files, roots)
                }
            }
            val shots = (1..12).map { photo(it, bytes(it)) }
            for (i in shots.indices) p.runner.run(p.peer, p.secret, shots.take(i + 1), p.ledger)
            settle(p, 12)
            assertEquals("the phone counts all as safe", 12, p.ledger.all().size)
            val missing = (1..12).filter { !File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, it)).isFile }
            assertEquals("photos the phone counts as safe but the computer doesn't have", emptyList<Int>(), missing)
        } finally { p.close() }
    }

    @Test fun aPhotoSentWhileTheBackupDriveIsMissingIsNotLost() = runBlocking {
        val p = Pair(home, "drive")
        try {
            p.connect()
            // The folder can't be written: the drive is unplugged (here: a file sits in its place).
            p.backups.parentFile.mkdirs(); p.backups.writeText("not a folder")
            val refused = p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1))), p.ledger)
            assertEquals(BackupRunner.Outcome.Stopped(0, "The computer can't save to its backup folder. Check its drive and free space."), refused)
            assertTrue(p.rx.cannotSave.value)
            assertEquals("nothing counts as safe", 0, p.ledger.all().size)
            // The drive is back, and the phone backs up again as it always does.
            assertTrue(p.backups.delete())
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2))), p.ledger)
            settle(p, 2)
            assertArrayEquals(bytes(2), File(p.folder, "2026/12/PXL_0002.jpg").readBytes())
            val first = File(p.folder, "2026/12/PXL_0001.jpg")
            assertTrue("the first photo is on the computer", first.isFile)
            assertArrayEquals(bytes(1), first.readBytes())
        } finally { p.close() }
    }

    /** The drive goes away between the last byte and the filing: the phone already counts the photo as safe. */
    @Test fun aPhotoThatArrivedButCouldNotBeFiledIsFiledLater() = runBlocking {
        for (restart in listOf(false, true)) {
            val p = Pair(home, "late-$restart")
            try {
                p.connect()
                p.mac.coordinator.hub.backupReceiver = object : BackupReceiver by p.rx {
                    override suspend fun importBatch(pairId: String, peerName: String, offer: Offer, files: List<File>, roots: List<String>?) {
                        p.backups.deleteRecursively(); p.backups.writeText("not a folder")
                        p.rx.importBatch(pairId, peerName, offer, files, roots)
                    }
                }
                p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1))), p.ledger)
                assertEquals(1, p.ledger.all().size)
                await("the computer noticed") { if (p.rx.cannotSave.value) Unit else null }
                assertTrue(p.backups.delete())
                if (restart) p.receiver().recover()
                else {
                    p.mac.coordinator.hub.backupReceiver = p.rx
                    p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2))), p.ledger)
                }
                val first = File(p.folder, "2026/12/PXL_0001.jpg")
                await("filed later (restart=$restart)") { if (first.isFile) Unit else null }
                assertArrayEquals(bytes(1), first.readBytes())
                delay(300)
                assertEquals("nothing left behind", emptyList<String>(), leftovers(p))
            } finally { p.close() }
        }
    }

    /** CrossDrop is stopped (a crash, a power cut) right after the last byte, before it even started filing. */
    @Test fun aPhotoThatArrivedJustBeforeACrashIsFiledAtTheNextLaunch() = runBlocking {
        val p = Pair(home, "crash")
        try {
            p.connect()
            p.mac.coordinator.hub.backupReceiver = object : BackupReceiver by p.rx {
                override suspend fun importBatch(pairId: String, peerName: String, offer: Offer, files: List<File>, roots: List<String>?) = Unit
            }
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2))), p.ledger)
            assertEquals(2, p.ledger.all().size)
            p.receiver().recover()
            for (n in 1..2) assertArrayEquals(bytes(n), File(p.folder, "2026/12/PXL_%04d.jpg".format(Locale.ROOT, n)).readBytes())
            assertEquals(emptyList<String>(), leftovers(p))
        } finally { p.close() }
    }

    @Test fun aNewBackupFolderIsUsedStraightAway() = runBlocking {
        val p = Pair(home, "moved")
        try {
            p.connect()
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1))), p.ledger)
            settle(p, 1)
            p.backups = File(p.mac.root, "Other drive")
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1)), photo(2, bytes(2))), p.ledger)
            settle(p, 2)
            assertTrue(File(p.mac.root, "Other drive/Pixel/2026/12/PXL_0002.jpg").isFile)
        } finally { p.close() }
    }

    private fun leftovers(p: Pair): List<String> =
        File(p.mac.root, "state/backup-in/${p.secret.id}").list().orEmpty().filter { !it.startsWith(".") }

    @Test fun monthFoldersAreTheSameInEveryLanguage() = runBlocking {
        val before = Locale.getDefault()
        val p = Pair(home, "locale")
        try {
            Locale.setDefault(Locale.forLanguageTag("fa-IR"))
            p.connect()
            p.runner.run(p.peer, p.secret, listOf(photo(1, bytes(1))), p.ledger)
            settle(p, 1)
            assertEquals(listOf("2026"), p.folder.list()!!.toList())
        } finally { Locale.setDefault(before); p.close() }
    }

    /** Filing happens just after the phone was told "received": give it a moment. */
    private suspend fun settle(p: Pair, items: Int) {
        withTimeoutOrNull(5_000) { while (p.rx.index(p.secret.id).size() < items) delay(50) }
        delay(300)
    }
}

private suspend fun <T> await(what: String, block: () -> T?): T =
    withTimeoutOrNull(20_000) {
        var v = block()
        while (v == null) { delay(50); v = block() }
        v
    } ?: error("timed out waiting for: $what")
