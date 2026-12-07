package com.crossdrop.core

import com.crossdrop.core.crypto.RecordCipher
import com.crossdrop.core.protocol.FrameIO
import com.crossdrop.core.protocol.FrameType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.random.Random

/** The frame buffers are used again for every frame: none may leak into the next one, or change after it was handed out. */
class FrameIOTest {

    private val sizes = listOf(0, 70_000, 3, 262_180, 1, 600_000, 5, 3_000_000, 0, 64_000)
    private val key = ByteArray(32) { 9 }

    @Test
    fun `frames of every size arrive as sent, and stay as they were read`() {
        for (sealed in listOf(false, true)) {
            val wire = ByteArrayOutputStream()
            val writer = FrameIO(ByteArrayInputStream(ByteArray(0)), wire).apply { if (sealed) writeCipher = RecordCipher(key) }
            val sent = sizes.map { Random(it).nextBytes(it) }
            sent.forEach { writer.write(FrameType.DATA, it) }
            val reader = FrameIO(ByteArrayInputStream(wire.toByteArray()), ByteArrayOutputStream()).apply { if (sealed) readCipher = RecordCipher(key) }
            val got = sizes.indices.map { if (it % 2 == 0) reader.readFrame().body.let { b -> { b.copyOfRange(1, b.size) } } else reader.read().second.let { b -> { b } } }
            sent.zip(got).forEach { (a, b) -> assertArrayEquals("sealed=$sealed, ${a.size} bytes", a, b()) }
        }
    }

    @Test
    fun `the bytes on the wire are length, then the sealed type and payload, in one piece or several`() {
        val payload = Random(1).nextBytes(5_000)
        val body = byteArrayOf(FrameType.DATA.code.toByte()) + payload
        val expected = RecordCipher(key).seal(body).let { ByteBuffer.allocate(4 + it.size).putInt(it.size).put(it).array() }
        for (parts in listOf(arrayOf(payload), arrayOf(payload.copyOf(36), ByteArray(0), payload.copyOfRange(36, payload.size)))) {
            val wire = ByteArrayOutputStream()
            FrameIO(ByteArrayInputStream(ByteArray(0)), wire).apply { writeCipher = RecordCipher(key) }.write(FrameType.DATA, *parts)
            assertArrayEquals(expected, wire.toByteArray())
        }
    }

    @Test
    fun `a frame that is too large is refused before anything is written`() {
        val wire = ByteArrayOutputStream()
        val io = FrameIO(ByteArrayInputStream(ByteArray(0)), wire).apply { writeCipher = RecordCipher(key) }
        runCatching { io.write(FrameType.DATA, ByteArray(FrameIO.MAX_FRAME)) }.also { assertEquals(true, it.isFailure) }
        assertEquals(0, wire.size())
        io.write(FrameType.DATA, ByteArray(10) { 1 })      // and the refused one used up no record number
        val back = FrameIO(ByteArrayInputStream(wire.toByteArray()), ByteArrayOutputStream()).apply { readCipher = RecordCipher(key) }
        assertArrayEquals(ByteArray(10) { 1 }, back.read().second)
    }
}
