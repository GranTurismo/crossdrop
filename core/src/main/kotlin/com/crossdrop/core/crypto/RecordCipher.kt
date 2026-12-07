package com.crossdrop.core.crypto

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * TLS-record-style AEAD: each frame is sealed with ChaCha20-Poly1305 under a
 * nonce derived from a monotonically increasing per-direction counter.
 * Reordered, dropped, replayed or tampered records all fail authentication.
 *
 * The work is done by the platform's own cipher (BoringSSL on Android, the JDK's on desktop: the same bytes, several
 * times faster), or by BouncyCastle where the platform has none or it fails [platformTransformation]'s check.
 */
class RecordCipher internal constructor(key: ByteArray, transformation: String?) {
    constructor(key: ByteArray) : this(key, platformTransformation)

    private val platform: Cipher? = transformation?.let { Cipher.getInstance(it) }
    private val platformKey = SecretKeySpec(key, "ChaCha20")
    private val keyParam = KeyParameter(key)
    private var counter: Long = 0

    fun seal(plaintext: ByteArray): ByteArray =
        ByteArray(plaintext.size + TAG_BYTES).also { seal(plaintext, plaintext.size, it, 0) }

    /** Seals the first [len] bytes of [plaintext] into [out] from [offset]: `len + TAG_BYTES` bytes. */
    fun seal(plaintext: ByteArray, len: Int, out: ByteArray, offset: Int) {
        val nonce = nextNonce()
        if (platform != null) {
            platform.init(Cipher.ENCRYPT_MODE, platformKey, IvParameterSpec(nonce))
            platform.doFinal(plaintext, 0, len, out, offset)
        } else {
            val cipher = ChaCha20Poly1305()
            cipher.init(true, AEADParameters(keyParam, TAG_BYTES * 8, nonce))
            val n = cipher.processBytes(plaintext, 0, len, out, offset)
            cipher.doFinal(out, offset + n)
        }
    }

    /** Opens the first [len] bytes. Throws [InvalidCipherTextException] when they aren't exactly what the other side sealed next. */
    fun open(ciphertext: ByteArray, len: Int = ciphertext.size): ByteArray {
        val nonce = nextNonce()
        if (len < TAG_BYTES) throw InvalidCipherTextException("record too short")
        val out = ByteArray(len - TAG_BYTES)
        if (platform != null) {
            try {
                platform.init(Cipher.DECRYPT_MODE, platformKey, IvParameterSpec(nonce))
                platform.doFinal(ciphertext, 0, len, out, 0)
                return out
            } catch (e: GeneralSecurityException) {
                throw InvalidCipherTextException("record failed authentication", e)
            }
        }
        val cipher = ChaCha20Poly1305()
        cipher.init(false, AEADParameters(keyParam, TAG_BYTES * 8, nonce))
        val n = cipher.processBytes(ciphertext, 0, len, out, 0)
        cipher.doFinal(out, n)
        return out
    }

    private fun nextNonce(): ByteArray {
        // 12-byte nonce: 4 zero bytes || u64 big-endian counter.
        val n = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
            .putInt(0).putLong(counter)
            .array()
        counter++
        return n
    }

    companion object {
        const val TAG_BYTES = 16

        /**
         * What this platform calls ChaCha20-Poly1305 (Android's name first, then the JDK's), or null to use BouncyCastle.
         * Only trusted after sealing two records to exactly BouncyCastle's bytes and opening them again: a cipher that
         * disagreed would make this device unable to talk to any other.
         */
        internal val platformTransformation: String? by lazy {
            listOf("ChaCha20/Poly1305/NoPadding", "ChaCha20-Poly1305").firstOrNull { name ->
                runCatching {
                    val key = ByteArray(32) { (it * 7 + 1).toByte() }
                    val ours = RecordCipher(key, null)
                    val theirs = RecordCipher(key, name)
                    val back = RecordCipher(key, name)
                    listOf(ByteArray(0), ByteArray(1_000) { it.toByte() }).all { plain ->
                        val sealed = theirs.seal(plain)
                        sealed.contentEquals(ours.seal(plain)) && back.open(sealed).contentEquals(plain)
                    }
                }.getOrDefault(false)
            }
        }
    }
}
