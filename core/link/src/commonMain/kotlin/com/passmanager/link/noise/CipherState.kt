package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm

/**
 * A Noise `CipherState` (revision 34, §5.1): one AES-256-GCM key and a counter.
 *
 * The nonce is never transmitted. It is the counter, encoded as the AESGCM section of the
 * specification says — 32 zero bits followed by the 64-bit counter, big-endian — so a frame
 * that arrives out of order, twice, or with one missing simply fails to authenticate. That
 * is the whole replay defence and it needs no bookkeeping beyond this integer.
 *
 * Bound at [MaxMessages] rather than at the specification's 2^64 − 1. NIST's counsel for
 * GCM under one key is a 2^32 ceiling on invocations, and a link session sends thousands of
 * frames, not billions; refusing past the ceiling costs nothing and turns a theoretical
 * limit into a line of code.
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

    /**
     * Encrypts with the current nonce and advances it. Before a key exists — the first
     * messages of some handshake patterns — the plaintext passes through unchanged, as the
     * specification defines; the NK pattern used here never reaches that branch after its
     * first token.
     */
    public fun encryptWithAd(associatedData: ByteArray, plaintext: ByteArray): ByteArray {
        val k = key ?: return plaintext.copyOf()
        val nonce = nonceFor(takeCounter())
        return Secret.of(plaintext).use { AesGcm.seal(k, nonce, it, associatedData) }
    }

    /**
     * Decrypts with the current nonce and advances it only on success: a forged frame must
     * not move the counter, or an attacker could desynchronise the two ends with garbage.
     * Null on failure, and nothing more — which frame, how, and why is not information the
     * sender of a bad frame should be given.
     */
    public fun decryptWithAd(associatedData: ByteArray, ciphertext: ByteArray): Secret? {
        val k = key ?: return Secret.of(ciphertext)
        if (counter >= MaxMessages) return null
        val opened = AesGcm.open(k, nonceFor(counter), ciphertext, associatedData) ?: return null
        counter++
        return opened
    }

    /** Erases the key. The state is spent afterwards and every call fails. */
    public fun destroy() {
        key?.destroy()
        key = null
        counter = MaxMessages
    }

    private fun takeCounter(): Long {
        check(counter < MaxMessages) { "this cipher state has reached its message limit" }
        return counter++
    }

    private fun nonceFor(n: Long): ByteArray {
        val nonce = ByteArray(AesGcm.NonceSize)
        for (i in 0 until 8) nonce[4 + i] = (n ushr (56 - 8 * i)).toByte()
        return nonce
    }

    public companion object {
        /** 2^32 frames under one key, the conservative GCM bound. */
        public const val MaxMessages: Long = 1L shl 32
    }
}
