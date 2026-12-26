package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm

/**
 * A Noise `CipherState` (revision 34, §5.1). The nonce is never sent: it is a counter, so a frame that is replayed,
 * reordered or missing fails to authenticate.
 */
public class CipherState internal constructor() {

    private var key: Secret? = null
    private var counter: Long = 0

    public val hasKey: Boolean get() = key != null

    internal fun initializeKey(newKey: Secret) {
        key?.destroy()
        key = newKey
        counter = 0
    }

    /** Before the first key the plaintext passes through unchanged, as Noise defines. */
    public fun encryptWithAd(associatedData: ByteArray, plaintext: ByteArray): ByteArray {
        check(counter < MaxMessages) { "this cipher state is erased or has reached its message limit" }
        val k = key ?: return plaintext.copyOf()
        val nonce = nonceFor(counter++)
        return Secret.of(plaintext).use { AesGcm.seal(k, nonce, it, associatedData) }
    }

    /**
     * Null on failure. The counter advances only on success, or a forged frame could desynchronise the two ends. The
     * caller owns the result.
     */
    public fun decryptWithAd(associatedData: ByteArray, ciphertext: ByteArray): Secret? {
        if (counter >= MaxMessages) return null
        val k = key ?: return Secret.of(ciphertext)
        val opened = AesGcm.open(k, nonceFor(counter), ciphertext, associatedData) ?: return null
        counter++
        return opened
    }

    /** Erases the key and spends the counter, so that nothing passes through unencrypted afterwards. */
    public fun destroy() {
        key?.destroy()
        key = null
        counter = MaxMessages
    }

    private fun nonceFor(n: Long): ByteArray {
        val nonce = ByteArray(AesGcm.NonceSize)
        for (i in 0 until 8) nonce[4 + i] = (n ushr (56 - 8 * i)).toByte()
        return nonce
    }

    public companion object {
        /** The conservative AES-GCM bound for one key; Noise itself allows 2^64 − 1. */
        public const val MaxMessages: Long = 1L shl 32
    }
}
