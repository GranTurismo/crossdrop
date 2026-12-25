package com.crossdrop

import com.crossdrop.core.Endpoint
import com.crossdrop.core.Peer
import com.crossdrop.core.backup.BackupLedger
import com.crossdrop.core.pairing.PairingStore
import com.crossdrop.core.protocol.FileMeta
import com.crossdrop.core.protocol.ItemCategory
import com.crossdrop.net.BackupItem
import com.crossdrop.net.BackupRunner
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The phone's own backup code against the Mac App Store app's receiver (Swift `BackupKeeper` in `crossdrop-cli keep`): pair,
 * back up, re-check, drive missing. Needs the built tool, like `SwiftInteropTest`:
 *   CROSSDROP_SWIFT_CLI=…/crossdrop-cli ./gradlew :desktop:test --tests '*SwiftKeeperInterop*'
 */
class SwiftKeeperInteropTest {
    private val cli: String? = System.getenv("CROSSDROP_SWIFT_CLI")?.takeIf { File(it).canExecute() }

    @Test fun aPhoneBacksUpToTheMacAppStoreApp() = runBlocking {
        assumeTrue("CROSSDROP_SWIFT_CLI not set", cli != null)
        val home = Files.createTempDirectory("crossdrop-keeper").toFile()
        System.setProperty("crossdrop.home", File(home, "support").path)
        val backups = File(home, "Backups")
        val mac = ProcessBuilder(cli, "keep", backups.path, File(home, "state").path, "--agree").redirectErrorStream(true).start()
        val phone = LinkAndBackupTest.Node("Pixel", File(home, "phone"))
        try {
            val port = mac.inputStream.bufferedReader().readLine().removePrefix("LISTENING ").trim().toInt()
            val peer = Peer("5e1f7c11", "MacBook", Endpoint("127.0.0.1", port))
            val pairs = PairingStore(File(home, "pairings.json")).also { phone.coordinator.hub.pairings = it }
            val runner = BackupRunner(phone.coordinator.hub, phone.engine)
            val ledger = BackupLedger(File(home, "ledger.log"))
            val secret = runner.pair(peer, pairs) { }
            assertNotNull("the Mac agreed", secret)
            secret!!

            fun bytes(n: Int) = ByteArray(700_000).also { java.util.Random(n.toLong()).nextBytes(it) }
            val time = java.time.LocalDateTime.parse("2026-12-24T10:15:00").atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            fun photo(n: Int) = BackupItem("p:$n:1", FileMeta("ფოტო $n.jpg", 700_000, "image/jpeg", cat = ItemCategory.PHOTO, mtime = time)) { bytes(n).inputStream() }

            val shots = (1..15).map(::photo)
            for (i in shots.indices) {
                val r = runner.run(peer, secret, shots.take(i + 1), ledger)
                assertTrue("photo ${i + 1}: $r", r is BackupRunner.Outcome.Done)
            }
            val month = File(backups, "Pixel/2026/12")
            await("all filed") { if ((month.list()?.size ?: 0) == 15) Unit else null }
            for (n in 1..15) assertArrayEquals(bytes(n), File(month, "ფოტო $n.jpg").readBytes())

            // "Free up space" only gets what the Mac re-read and found intact.
            File(month, "ფოტო 3.jpg").delete()
            val entries = ledger.all()
            assertEquals(15, entries.size)
            val ok = runner.verify(peer, secret, entries)
            assertEquals(entries.map { it.key }.toSet() - "p:3:1", ok)

            // The backup folder is gone: refused before a byte is sent, nothing counts as safe, the reason is said.
            backups.deleteRecursively(); backups.writeText("not a folder")
            val r = runner.run(peer, secret, listOf(photo(99)), ledger)
            assertEquals(BackupRunner.Outcome.Stopped(0, "The computer can't save to its backup folder. Check its drive and free space."), r)
            assertNull(ledger.get("p:99:1"))
        } finally {
            mac.destroy(); phone.close(); home.deleteRecursively()
        }
    }

    private suspend fun <T> await(what: String, block: () -> T?): T =
        withTimeoutOrNull(20_000) { var v = block(); while (v == null) { delay(20); v = block() }; v } ?: error("timed out waiting for $what")
}
