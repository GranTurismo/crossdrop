package com.crossdrop.core.protocol

import com.crossdrop.core.crypto.RecordCipher
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Wire frame types. HELLO/HELLO_ACK are cleartext; everything after them is AEAD-sealed. */
enum class FrameType(val code: Int) {
    HELLO(0), HELLO_ACK(1), OFFER(2), ACCEPT(3), DECLINE(4),
    DATA(5), DONE(6), CANCEL(7), ERROR(8),
    /** v2 delta path: chunked manifest, missing-index request, chunk payload. */
    CHUNK_MAP(9), CHUNK_REQ(10), CHUNK(11),
    /** v3 push path: chunks stream straight out with no manifest round trip. */
    PUSH_CHUNK(12), PUSH_END(13),
    /** LAN vault: browse/stat/pull/push + PIN auth (see core/vault/). */
    VAULT_LS(0x10), VAULT_DIR(0x11), VAULT_STAT(0x12), VAULT_ATTR(0x13),
    VAULT_PULL(0x14), VAULT_DATA(0x15), VAULT_PUSH_INIT(0x16),
    VAULT_PUSH_ACK(0x17), VAULT_DONE(0x18), VAULT_ERR(0x19), VAULT_AUTH(0x1A),
    /**
     * Exchanges that carry no files, sent instead of an OFFER right after the handshake (see
     * [com.crossdrop.core.transfer.ControlChannel]). Builds that predate them fail the unknown frame
     * before any session exists, so nothing shows on their side.
     */
    ANNOUNCE(0x20), PAIR(0x21), PAIR_CHECK(0x22), BACKUP_VERIFY(0x23),
    /** "I was just shaken" (shake to connect); see [com.crossdrop.core.shake.ShakeMatcher]. */
    SHAKE(0x24),
    /** Clipboard sharing between paired devices (only after a successful PAIR_CHECK on the same connection). */
    CLIPBOARD(0x25);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun from(code: Int) = byCode[code] ?: throw ProtocolException("unknown frame type $code")
    }
}

class ProtocolException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The file being sent changed (or came up short) while it was being read: the sender's file, not the connection. */
class SourceChangedException(message: String) : Exception(message)

/**
 * Frame layout: `[u32 BE bodyLen][body]` where body = `[u8 type][payload]` —
 * or, once a session is established, `seal(type || payload)`. Length covers the
 * (possibly sealed) body only.
 */
class FrameIO(
    private val input: InputStream,
    private val output: OutputStream,
) {
    var readCipher: RecordCipher? = null
    var writeCipher: RecordCipher? = null

    private val header = ByteArray(4)

    // A transfer is thousands of frames a second. Fresh buffers for each would keep a phone's memory cleaner busy all the way
    // through, so the ones that never leave this class are used again.
    private val plain = Scratch()
    private val frame = Scratch()
    private val incoming = Scratch()

    /** Sends one frame whose payload is [parts], one after the other. */
    fun write(type: FrameType, vararg parts: ByteArray) {
        val plainLen = 1 + parts.sumOf { it.size }
        synchronized(output) {
            val cipher = writeCipher
            val bodyLen = plainLen + if (cipher != null) RecordCipher.TAG_BYTES else 0
            require(bodyLen <= MAX_FRAME) { "frame too large: $bodyLen" }
            // Length and body go out in one write: on a socket without Nagle a separate 4-byte write is a packet of its own.
            val out = frame.atLeast(4 + bodyLen)
            ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN).putInt(bodyLen)
            val body = if (cipher != null) plain.atLeast(plainLen) else out
            var at = if (cipher != null) 0 else 4
            body[at++] = type.code.toByte()
            for (p in parts) { p.copyInto(body, at); at += p.size }
            cipher?.seal(body, plainLen, out, 4)
            output.write(out, 0, 4 + bodyLen)
            output.flush()
        }
    }

    /** Blocks until a full frame arrives. Throws [EOFException] on clean close. */
    fun read(): Pair<FrameType, ByteArray> = readFrame().let { it.type to it.body.copyOfRange(1, it.body.size) }

    /** A frame as it arrived: the payload is [body] from index 1 on. The array is the caller's to keep. */
    class Frame(val type: FrameType, val body: ByteArray)

    /** [read] without copying the payload out of the frame, for the large ones. */
    fun readFrame(): Frame {
        readFully(header, header.size)
        val len = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).int
        if (len <= 0 || len > MAX_FRAME) throw ProtocolException("bad frame length $len")
        val cipher = readCipher
        val raw = if (cipher != null) incoming.atLeast(len) else ByteArray(len)
        readFully(raw, len)
        val body = cipher?.open(raw, len) ?: raw
        if (body.isEmpty()) throw ProtocolException("empty frame body")
        return Frame(FrameType.from(body[0].toInt() and 0xFF), body)
    }

    /** A buffer that is kept between frames, except for the rare huge one (a long list of files). */
    private class Scratch {
        private var kept = ByteArray(0)
        fun atLeast(size: Int): ByteArray = when {
            size <= kept.size -> kept
            size > KEEP -> ByteArray(size)
            else -> ByteArray(minOf(KEEP, maxOf(size, kept.size * 2))).also { kept = it }
        }
    }

    private fun readFully(buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) throw EOFException("stream closed")
            off += n
        }
    }

    companion object {
        const val MAX_FRAME = 4 * 1024 * 1024
        private const val KEEP = 512 * 1024
    }
}
