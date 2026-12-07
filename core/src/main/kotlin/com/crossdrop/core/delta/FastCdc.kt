package com.crossdrop.core.delta

import java.io.InputStream

/**
 * FastCDC-style content-defined chunking: a 32-bit gear rolling hash decides
 * cut points from byte content, so inserting/deleting bytes only perturbs
 * boundaries near the edit — ~95%+ of chunks stay identical across revisions.
 *
 * Exposed as a lazy [Sequence] — pull-based, so callers can do suspending
 * work (socket writes, progress) between chunks. Deterministic for a given
 * input, so sender and receiver produce identical chunk lists.
 *
 * Defaults target ~64 KB chunks: min 16 KB, avg 64 KB, max 256 KB.
 */
object FastCdc {

    const val MIN = 16 * 1024
    const val AVG = 64 * 1024
    const val MAX = 256 * 1024

    /** Deterministic gear table — both ends must share it, so a fixed
     *  SplitMix64 seed is used instead of an external constant table. */
    private val GEAR = run {
        var z = 0x243F6A8885A308D3L
        IntArray(256) {
            z += 0x9E3779B97F4A7C15uL.toLong()
            var r = z
            r = (r xor (r ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
            r = (r xor (r ushr 27)) * 0x94D049BB133111EBuL.toLong()
            (r xor (r ushr 31)).toInt()
        }
    }

    private const val MASK_S = (1 shl 17) - 1   // cut-favouring while below avg
    private const val MASK_L = (1 shl 15) - 1   // cut-resistant once above avg

    /** Lazily split [input]; yields `(chunkBytes, fileOffset)` pairs. */
    fun chunks(
        input: InputStream,
        minSize: Int = MIN,
        avgSize: Int = AVG,
        maxSize: Int = MAX,
    ): Sequence<Pair<ByteArray, Long>> = sequence {
        val chunk = ByteArray(maxSize)
        val buf = ByteArray(64 * 1024)
        val scan = Scan(minSize, avgSize, maxSize)
        var offset = 0L

        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            var i = 0
            while (i < n) {
                val had = scan.chunkLen
                val end = scan.advance(buf, i, n)
                System.arraycopy(buf, i, chunk, had, end - i)
                i = end
                if (scan.cut) {
                    yield(chunk.copyOf(scan.chunkLen) to offset)
                    offset += scan.chunkLen
                    scan.reset()
                }
            }
        }
        if (scan.chunkLen > 0) yield(chunk.copyOf(scan.chunkLen) to offset)
    }

    /**
     * The cut-point search, kept out of the coroutine above so the runtime can compile it as the tight loop it is. The byte
     * that makes a chunk [minSize] long is the first one hashed; everything before it is skipped, since nothing can be cut there.
     * Only the low 17 bits of the rolling hash are ever tested, so an Int holds all that matters.
     */
    private class Scan(private val minSize: Int, private val avgSize: Int, private val maxSize: Int) {
        var chunkLen = 0
            private set
        var cut = false
            private set
        private var fp = 0

        fun reset() { chunkLen = 0; fp = 0; cut = false }

        /** Takes bytes of [buf] from [from] up to [to] or the next cut; returns where it stopped and sets [cut]. */
        fun advance(buf: ByteArray, from: Int, to: Int): Int {
            val gear = GEAR
            var i = from
            var len = chunkLen
            var h = fp
            if (len < minSize - 1) {
                val skip = minOf(minSize - 1 - len, to - i)
                i += skip; len += skip
            }
            while (i < to) {
                h = (h shl 1) + gear[buf[i++].toInt() and 0xFF]
                len++
                if ((h and (if (len < avgSize) MASK_S else MASK_L)) == 0 || len >= maxSize) { cut = true; break }
            }
            chunkLen = len; fp = h
            return i
        }
    }

    /** Convenience: materialize a byte array's chunks. */
    fun split(data: ByteArray, minSize: Int = MIN, avgSize: Int = AVG, maxSize: Int = MAX):
        List<Pair<ByteArray, Long>> =
        data.inputStream().use { chunks(it, minSize, avgSize, maxSize).toList() }
}
