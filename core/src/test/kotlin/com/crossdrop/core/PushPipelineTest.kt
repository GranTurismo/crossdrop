package com.crossdrop.core

import com.crossdrop.core.crypto.RecordCipher
import com.crossdrop.core.crypto.SessionCrypto
import com.crossdrop.core.crypto.SessionIdentity
import com.crossdrop.core.delta.Blake3
import com.crossdrop.core.delta.ChunkCodec
import com.crossdrop.core.delta.DeltaReceiver
import com.crossdrop.core.delta.FastCdc
import com.crossdrop.core.delta.FileDeltaStore
import com.crossdrop.core.protocol.*
import com.crossdrop.core.transfer.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Reading, hashing and writing run beside the socket now: the same outcomes as the plain loop, in the same order. */
class PushPipelineTest {

    private fun engine(name: String) =
        TransferEngine(identity = SessionIdentity(), deviceName = { name }, instanceId = name.take(8))

    private fun content(size: Int, seed: Int) = Random(seed).nextBytes(size)
    private fun tempDir() = Files.createTempDirectory("pipe").toFile()
    private fun file(name: String, bytes: ByteArray) =
        OutgoingFile(FileMeta(name, bytes.size.toLong())) { ByteArrayInputStream(bytes) }

    private fun run(files: List<OutgoingFile>, store: DeltaReceiver): Pair<List<TransferEvent>, List<TransferEvent>> = runBlocking {
        withTimeout(60_000) {
            loopbackListener().use { listener ->
                val server = async(Dispatchers.IO) {
                    engine("receiver").receive(listener.accept()) { _, _ ->
                        ReceiveDecision.Accept({ ByteArrayOutputStream() }, delta = store)
                    }.toList()
                }
                val client = engine("sender").send(Endpoint("127.0.0.1", listener.localPort), files).toList()
                client to server.await()
            }
        }
    }

    // ------------------------------------------------------------ the cutter --

    /** The cutter as it was: the cut points are part of the protocol's delta sync, so they may never move. */
    private fun oldSplit(data: ByteArray, min: Int, avg: Int, max: Int): List<Int> {
        var z = 0x243F6A8885A308D3L
        val gear = IntArray(256) {
            z += 0x9E3779B97F4A7C15uL.toLong()
            var r = z
            r = (r xor (r ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
            r = (r xor (r ushr 27)) * 0x94D049BB133111EBuL.toLong()
            (r xor (r ushr 31)).toInt()
        }
        val sizes = ArrayList<Int>()
        var fp = 0L
        var len = 0
        for (b in data) {
            len++
            if (len >= min) {
                fp = (fp shl 1) + (gear[b.toInt() and 0xFF].toLong() and 0xFFFF_FFFFL)
                val mask = if (len < avg) (1 shl 17) - 1 else (1 shl 15) - 1
                if ((fp and mask.toLong()) == 0L || len >= max) { sizes += len; len = 0; fp = 0 }
            }
        }
        if (len > 0) sizes += len
        return sizes
    }

    /** Hands out awkward little reads, the way a content provider may. */
    private class Trickle(data: ByteArray, seed: Int) : FilterInputStream(ByteArrayInputStream(data)) {
        private val r = Random(seed)
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1 + r.nextInt(5_000)))
    }

    @Test
    fun `files are cut exactly where they always were`() {
        val samples = listOf(
            ByteArray(0), ByteArray(1), content(FastCdc.MIN - 1, 1), content(FastCdc.MIN, 2), content(FastCdc.MIN + 1, 3),
            content(5_000_000, 4), ByteArray(1_000_000), ByteArray(700_000) { (it % 251).toByte() },
            ByteArray(900_000) { if (it % 3 == 0) 0x55 else (it / 1000).toByte() },
        )
        for ((n, data) in samples.withIndex()) {
            val want = oldSplit(data, FastCdc.MIN, FastCdc.AVG, FastCdc.MAX)
            assertEquals("sample $n", want, FastCdc.split(data).map { it.first.size })
            val trickled = FastCdc.chunks(Trickle(data, n)).toList()
            assertEquals("sample $n, short reads", want, trickled.map { it.first.size })
            assertEquals(want.runningFold(0L) { a, b -> a + b }.dropLast(1), trickled.map { it.second })
            assertArrayEquals(data, ByteArrayOutputStream().also { o -> trickled.forEach { o.write(it.first) } }.toByteArray())
            assertEquals(oldSplit(data, 64, 256, 1024), FastCdc.split(data, 64, 256, 1024).map { it.first.size })
        }
    }

    // -------------------------------------------------------- whole transfers --

    @Test
    fun `many files of every size arrive whole and in order`() {
        val dir = tempDir()
        val files = (0 until 60).map { i ->
            "f%02d.bin".format(i) to content(intArrayOf(0, 1, 900, 16_384, 70_000, 400_000, 1_300_000)[i % 7], i)
        }
        val published = ArrayList<String>()
        val inner = FileDeltaStore(dir)
        val store = object : DeltaReceiver by inner {
            override fun publishIndex(file: File, chunks: List<com.crossdrop.core.delta.ChunkEntry>, root: String) {
                published += file.name; inner.publishIndex(file, chunks, root)
            }
        }
        val (client, server) = run(files.map { (n, b) -> file(n, b) }, store)
        assertTrue("$client", client.last() is TransferEvent.Completed)
        assertEquals(files.map { Blake3.hash(it.second).hex() }, (server.last() as TransferEvent.Completed).roots)
        assertEquals(files.map { it.first }, published)
        for ((name, bytes) in files) assertArrayEquals(name, bytes, File(dir, name).readBytes())
        val progress = server.filterIsInstance<TransferEvent.Progress>().map { it.bytesDone }
        assertEquals(progress.sorted(), progress)
        assertEquals(files.sumOf { it.second.size }.toLong(), progress.last())
    }

    @Test
    fun `a file that can't be read fails only after the ones before it arrived`() {
        val dir = tempDir()
        val a = content(3_000_000, 1)
        val (client, server) = run(listOf(
            file("a.bin", a),
            OutgoingFile(FileMeta("gone.bin", 10)) { throw FileNotFoundException("gone.bin") },
            file("c.bin", content(1_000, 3)),
        ), FileDeltaStore(dir))
        val failed = client.last() as TransferEvent.Failed
        assertEquals(FailureKind.SOURCE_UNREADABLE, FailureAdvice.kindOf(failed.cause, failed.kind))
        assertTrue(server.last() is TransferEvent.Failed)
        assertArrayEquals(a, File(dir, "a.bin").readBytes())
        assertEquals(listOf("a.bin"), dir.listFiles()!!.filter { it.isFile && !it.name.startsWith(".") }.map { it.name })
    }

    @Test
    fun `a file that is not the size it was offered at is refused by the sender`() {
        for (real in listOf(500_000, 900_000)) {
            val dir = tempDir()
            val (client, _) = run(listOf(
                OutgoingFile(FileMeta("edit.bin", 700_000)) { ByteArrayInputStream(content(real, 5)) }), FileDeltaStore(dir))
            assertFalse(client.any { it is TransferEvent.Completed })
            assertFalse(File(dir, "edit.bin").exists())
        }
    }

    @Test
    fun `a disk that stops taking data ends the transfer on both sides, naming the disk`() {
        val dir = tempDir()
        val inner = FileDeltaStore(dir)
        val store = object : DeltaReceiver by inner {
            override fun targetFor(meta: FileMeta): File =
                if (meta.name == "b.bin") throw IOException("No space left on device") else inner.targetFor(meta)
        }
        val (client, server) = run(listOf(file("a.bin", content(200_000, 1)), file("b.bin", content(30_000_000, 2))), store)
        val failed = server.last() as TransferEvent.Failed
        assertEquals(FailureKind.DISK_FULL, FailureAdvice.kindOf(failed.cause, failed.kind, sending = false))
        assertTrue(client.last() is TransferEvent.Failed)
        assertTrue(File(dir, "a.bin").exists())
    }

    // ------------------------------------------------------------- cancelling --

    /** A slow source (60 MB takes a second or more, so a cancel always has something to stop) that counts who has it open. */
    private class Slow(bytes: ByteArray, private val open: AtomicInteger = AtomicInteger()) : ByteArrayInputStream(bytes) {
        init { open.incrementAndGet() }
        override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(1); return super.read(b, off, len) }
        override fun close() { open.decrementAndGet() }
    }

    @Test
    fun `cancelling a send stops the reading too and tells the receiver`() = runBlocking {
        withTimeout(60_000) {
            val dir = tempDir()
            val big = content(60_000_000, 1)
            val open = AtomicInteger()
            loopbackListener().use { listener ->
                val server = async(Dispatchers.IO) {
                    engine("receiver").receive(listener.accept()) { _, _ ->
                        ReceiveDecision.Accept({ ByteArrayOutputStream() }, delta = FileDeltaStore(dir))
                    }.toList()
                }
                val job = launch(Dispatchers.IO) {
                    engine("sender").send(Endpoint("127.0.0.1", listener.localPort),
                        listOf(OutgoingFile(FileMeta("big.bin", big.size.toLong())) { Slow(big, open) })).collect {
                        if (it is TransferEvent.Progress) this@launch.cancel()
                    }
                }
                job.join()
                assertEquals("the source is closed once the send has ended", 0, open.get())
                assertEquals(TransferEvent.Cancelled, server.await().last())
            }
            assertFalse(File(dir, "big.bin").exists())
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".part") })
        }
    }

    @Test
    fun `cancelling a receive keeps what arrived and leaves no half file`() = runBlocking {
        withTimeout(60_000) {
            val dir = tempDir()
            val big = content(60_000_000, 1)
            loopbackListener().use { listener ->
                val job = launch(Dispatchers.IO) {
                    engine("receiver").receive(listener.accept()) { _, _ ->
                        ReceiveDecision.Accept({ ByteArrayOutputStream() }, delta = FileDeltaStore(dir))
                    }.collect { if (it is TransferEvent.Progress && it.bytesDone > 5_000_000) this@launch.cancel() }
                }
                val client = engine("sender").send(Endpoint("127.0.0.1", listener.localPort),
                    listOf(OutgoingFile(FileMeta("big.bin", big.size.toLong())) { Slow(big) })).toList()
                job.join()
                assertFalse(client.last() is TransferEvent.Completed)
            }
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".part") || it.name == "big.bin" })
            assertTrue(FileDeltaStore(dir).stagingPool().listFiles().orEmpty().isNotEmpty())
        }
    }

    // ------------------------------------------- a sender that misbehaves or dies --

    private val json = protocolJson
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    /** Speaks the protocol by hand up to the push, then lets [push] do what it likes with the connection. */
    private fun byHand(dir: File, meta: FileMeta, push: (Socket, FrameIO) -> Unit): List<TransferEvent> = runBlocking {
        withTimeout(60_000) {
            loopbackListener().use { listener ->
                val server = async(Dispatchers.IO) {
                    engine("receiver").receive(listener.accept()) { _, _ ->
                        ReceiveDecision.Accept({ ByteArrayOutputStream() }, delta = FileDeltaStore(dir))
                    }.toList()
                }
                withContext(Dispatchers.IO) {
                    Socket("127.0.0.1", listener.localPort).use { socket ->
                        val id = SessionIdentity()
                        val io = FrameIO(socket.getInputStream(), socket.getOutputStream())
                        io.write(FrameType.HELLO, json.encodeToString(Hello.serializer(), Hello(version = 3, deviceName = "hand",
                            publicKeyB64 = Base64.getEncoder().encodeToString(id.publicKey), instanceId = "hand")).toByteArray())
                        val ack = json.decodeFromString(HelloAck.serializer(), io.read().second.toString(Charsets.UTF_8))
                        val keys = SessionCrypto.deriveSession(id, Base64.getDecoder().decode(ack.publicKeyB64), isInitiator = true)
                        // An older build: BouncyCastle's cipher on this side, whatever the receiver uses.
                        io.writeCipher = RecordCipher(keys.sendKey, null)
                        io.readCipher = RecordCipher(keys.recvKey, null)
                        io.write(FrameType.OFFER, json.encodeToString(Offer.serializer(), Offer("t1", listOf(meta))).toByteArray())
                        assertTrue(json.decodeFromString(Accept.serializer(), io.read().second.toString(Charsets.UTF_8)).push)
                        push(socket, io)
                    }
                }
                server.await()
            }
        }
    }

    private fun pool(dir: File) = FileDeltaStore(dir).stagingPool().listFiles().orEmpty().map { it.name.removeSuffix(".bin") }.toSet()

    @Test
    fun `when the connection drops every chunk that arrived is kept for the retry`() {
        val dir = tempDir()
        val data = content(6_000_000, 8)
        val sent = FastCdc.split(data).map { it.first }.take(50)
        val events = byHand(dir, FileMeta("cut.bin", data.size.toLong())) { socket, io ->
            for (c in sent) io.write(FrameType.PUSH_CHUNK, ChunkCodec.encodePushHeader(0, Blake3.hash(c)), c)
            socket.shutdownOutput()
            while (socket.getInputStream().read() >= 0) Unit     // until the receiver has hung up
        }
        val failed = events.last() as TransferEvent.Failed
        assertEquals(FailureKind.CONNECTION_LOST, FailureAdvice.kindOf(failed.cause, failed.kind, sending = false))
        assertEquals(sent.map { Blake3.hash(it).hex() }.toSet(), pool(dir))
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun `when the sender cancels every chunk that arrived is kept too`() {
        val dir = tempDir()
        val data = content(3_000_000, 9)
        val sent = FastCdc.split(data).map { it.first }.take(20)
        val events = byHand(dir, FileMeta("cut.bin", data.size.toLong())) { _, io ->
            for (c in sent) io.write(FrameType.PUSH_CHUNK, ChunkCodec.encodePushHeader(0, Blake3.hash(c)), c)
            io.write(FrameType.CANCEL, json.encodeToString(Cancel.serializer(), Cancel("changed my mind")).toByteArray())
        }
        assertEquals(TransferEvent.Cancelled, events.last())
        assertEquals(sent.map { Blake3.hash(it).hex() }.toSet(), pool(dir))
    }

    @Test
    fun `a damaged chunk, a wrong file hash or too much data never becomes a file`() {
        val data = content(400_000, 10)
        val chunks = FastCdc.split(data).map { it.first }
        fun FrameIO.chunk(c: ByteArray, hash: ByteArray = Blake3.hash(c)) = write(FrameType.PUSH_CHUNK, ChunkCodec.encodePushHeader(0, hash), c)
        fun hangUp(s: Socket) { runCatching { s.shutdownOutput(); while (s.getInputStream().read() >= 0) Unit } }
        val cases = mapOf<String, (Socket, FrameIO) -> Unit>(
            "hash check" to { s, io -> io.chunk(chunks[0]); io.chunk(chunks[1], ByteArray(32)); hangUp(s) },
            "integrity" to { s, io ->
                chunks.forEach { io.chunk(it) }
                io.write(FrameType.PUSH_END, ChunkCodec.encodePushEnd(0, chunks.size, ByteArray(32))); hangUp(s)
            },
            "overruns" to { s, io -> chunks.forEach { io.chunk(it) }; io.chunk(chunks[0]); hangUp(s) },
            "ended inconsistently" to { s, io ->
                io.chunk(chunks[0]); io.write(FrameType.PUSH_END, ChunkCodec.encodePushEnd(0, 1, Blake3.hash(chunks[0]))); hangUp(s)
            },
            "expected PUSH_CHUNK" to { s, io -> io.chunk(chunks[0]); io.write(FrameType.DATA, ByteArray(4)); hangUp(s) },
        )
        for ((message, push) in cases) {
            val dir = tempDir()
            val failed = byHand(dir, FileMeta("bad.bin", data.size.toLong()), push).last() as? TransferEvent.Failed
            assertTrue("$message: got ${failed?.message}", failed != null && message in failed.message)
            assertFalse(message, File(dir, "bad.bin").exists())
            assertTrue(message, dir.listFiles()!!.none { it.name.endsWith(".part") })
        }
    }
}
