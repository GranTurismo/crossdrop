package com.crossdrop.core

import com.crossdrop.core.crypto.RecordCipher
import com.crossdrop.core.crypto.SessionCrypto
import com.crossdrop.core.crypto.SessionIdentity
import org.bouncycastle.crypto.InvalidCipherTextException
import org.junit.Assert.*
import org.junit.Test

class CryptoTest {

    @Test
    fun `both sides derive symmetric keys and identical SAS`() {
        val a = SessionIdentity()
        val b = SessionIdentity()

        val ka = SessionCrypto.deriveSession(a, b.publicKey, isInitiator = true)
        val kb = SessionCrypto.deriveSession(b, a.publicKey, isInitiator = false)

        // A writes with what B reads, and vice versa.
        assertArrayEquals(ka.sendKey, kb.recvKey)
        assertArrayEquals(ka.recvKey, kb.sendKey)
        assertEquals(ka.sas, kb.sas)
        assertEquals(6, ka.sas.length)
    }

    @Test
    fun `record cipher roundtrip`() {
        val key = ByteArray(32) { it.toByte() }
        val seal = RecordCipher(key)
        val open = RecordCipher(key)

        val msgs = listOf("hello".toByteArray(), ByteArray(0), ByteArray(100_000) { 0x5A })
        val sealed = msgs.map { seal.seal(it) }
        sealed.forEachIndexed { i, ct -> assertArrayEquals(msgs[i], open.open(ct)) }
    }

    @Test(expected = InvalidCipherTextException::class)
    fun `tampered ciphertext fails`() {
        val key = ByteArray(32) { 7 }
        val ct = RecordCipher(key).seal("payload".toByteArray())
        ct[ct.size / 2] = (ct[ct.size / 2] + 1).toByte()
        RecordCipher(key).open(ct)
    }

    @Test(expected = InvalidCipherTextException::class)
    fun `reordered records fail (nonce mismatch)`() {
        val key = ByteArray(32) { 9 }
        val seal = RecordCipher(key)
        val first = seal.seal("one".toByteArray())
        val second = seal.seal("two".toByteArray())
        val open = RecordCipher(key)
        open.open(second) // skipping `first` desynchronizes the counter
        open.open(first)
    }

    // The platform's cipher and BouncyCastle must be interchangeable: every device on an older build uses the latter.

    @Test
    fun `the platform's cipher is used here and gives the same bytes as before`() {
        val platform = RecordCipher.platformTransformation
        assertNotNull("this JVM has ChaCha20-Poly1305", platform)
        val key = ByteArray(32) { (it * 3).toByte() }
        val old = RecordCipher(key, null)
        val new = RecordCipher(key, platform)
        val oldReader = RecordCipher(key, null)
        val newReader = RecordCipher(key, platform)
        for (size in listOf(0, 1, 15, 16, 17, 63, 64, 65, 4_096, 72_001, 262_181)) {
            val plain = kotlin.random.Random(size).nextBytes(size)
            val a = old.seal(plain)
            val b = new.seal(plain)
            assertArrayEquals("size $size", a, b)
            assertArrayEquals(plain, oldReader.open(b))
            assertArrayEquals(plain, newReader.open(a))
        }
    }

    @Test
    fun `sealing into a larger buffer touches only its own part`() {
        for (name in listOf(null, RecordCipher.platformTransformation)) {
            val key = ByteArray(32) { 5 }
            val plain = ByteArray(1_000) { it.toByte() }
            val buf = ByteArray(4 + plain.size + RecordCipher.TAG_BYTES + 3) { 0x77 }
            RecordCipher(key, name).seal(plain + ByteArray(50) { 0x55 }, plain.size, buf, 4)      // a longer input buffer too
            assertTrue((0..3).all { buf[it] == 0x77.toByte() } && (buf.size - 3 until buf.size).all { buf[it] == 0x77.toByte() })
            assertArrayEquals(plain, RecordCipher(key, name).open(buf.copyOfRange(4, buf.size - 3)))
            assertArrayEquals(plain, RecordCipher(key, name).open(buf.copyOfRange(4, buf.size), plain.size + RecordCipher.TAG_BYTES))
        }
    }

    @Test
    fun `damaged, cut short or empty records fail the same way with either cipher`() {
        val key = ByteArray(32) { 7 }
        val good = RecordCipher(key).seal("payload".toByteArray())
        val damaged = good.copyOf().also { it[0] = (it[0] + 1).toByte() }
        for (name in listOf(null, RecordCipher.platformTransformation)) {
            for (bad in listOf(damaged, good.copyOf(good.size - 1), ByteArray(5), ByteArray(0))) {
                assertThrows(InvalidCipherTextException::class.java) { RecordCipher(key, name).open(bad) }
            }
        }
    }
}
