package com.crossdrop.core.transfer

import com.crossdrop.core.delta.Blake3
import com.crossdrop.core.delta.ChunkCodec
import com.crossdrop.core.delta.FastCdc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch

/**
 * The work around the socket, done beside it instead of in between: while one chunk is on the wire the next ones are
 * already being read, cut and hashed (sending) or checked and written (receiving), each step on its own core.
 *
 * The socket itself stays with the engine's coroutine, the only one that reads or writes frames and emits events. Everything
 * here is ordered and bounded: at most [AHEAD] chunks (about 2 MB, 8 MB at worst) wait in a queue, so a slow network or disk
 * simply makes the faster steps wait. Nothing about the wire format changes.
 */
internal const val AHEAD = 32

/** What [cutAhead] produces, in file order: every chunk of a file, then its end. */
internal sealed interface Cut {
    val file: Int

    class Piece(override val file: Int, val bytes: ByteArray, val offset: Long, val hash: Deferred<ByteArray>) : Cut

    /** [size] is what the file really held, for the caller to compare with what was offered. */
    class End(override val file: Int, val count: Int, val size: Long, val root: Deferred<ByteArray>) : Cut
}

/**
 * Reads and cuts [files] ahead of the caller. A file that can't be read ends the queue with its exception, after the chunks
 * that came before it, so the caller meets it exactly where a plain loop would.
 */
internal fun CoroutineScope.cutAhead(files: List<OutgoingFile>): ReceiveChannel<Cut> {
    val out = Channel<Cut>(AHEAD)
    launch {
        try {
            files.forEachIndexed { index, file -> cut(index, file, out) }
            out.close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            out.close(e)
        }
    }
    return out
}

private suspend fun CoroutineScope.cut(index: Int, file: OutgoingFile, out: Channel<Cut>) {
    var count = 0
    var size = 0L
    val whole = RootHasher(this)
    try {
        file.open().use { input ->
            for ((bytes, offset) in FastCdc.chunks(input)) {
                val hash = async(Dispatchers.Default) { Blake3.hash(bytes) }
                whole.add(bytes, 0)
                out.send(Cut.Piece(index, bytes, offset, hash))
                count++; size += bytes.size
            }
        }
    } finally {
        whole.close()
    }
    out.send(Cut.End(index, count, size, whole.root))
}

/** A whole file's BLAKE3, fed chunk by chunk and worked out on another core. Always [close] it: [root] waits for that. */
internal class RootHasher(scope: CoroutineScope) {
    private class Part(val bytes: ByteArray, val offset: Int)

    private val parts = Channel<Part>(AHEAD)
    val root: Deferred<ByteArray> = scope.async(Dispatchers.Default) {
        val hasher = Blake3()
        for (p in parts) hasher.update(p.bytes, p.offset)
        hasher.digest()
    }

    /** Adds everything in [bytes] from [offset] on. */
    suspend fun add(bytes: ByteArray, offset: Int) = parts.send(Part(bytes, offset))
    fun close() { parts.close() }
}

/** What the receiver's network side hands to its disk side, in the order it arrived. */
internal sealed interface Pushed {
    /** [hash] is what the bytes really hash to; [ChunkCodec.PushChunk.hash] is what the sender said. */
    class Piece(val chunk: ChunkCodec.PushChunk, val hash: Deferred<ByteArray>) : Pushed
    class End(val root: ByteArray) : Pushed
}
