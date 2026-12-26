package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.Sha256Length
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.hkdfSha256
import com.passmanager.crypto.wipe

/** A Noise `SymmetricState` (§5.2). Noise's HKDF is RFC 5869's with an empty `info`, so `hkdfSha256` serves. */
internal class SymmetricState(protocolName: String) {

    private var chainingKey: ByteArray
    private var hash: ByteArray
    val cipher = CipherState()

    val handshakeHash: ByteArray get() = hash.copyOf()

    init {
        val name = protocolName.encodeToByteArray()
        require(name.size <= Sha256Length) { "protocol names longer than the hash are not used here" }
        // §5.2: a name shorter than the hash is padded with zeros.
        hash = ByteArray(Sha256Length).also { name.copyInto(it) }
        chainingKey = hash.copyOf()
    }

    fun mixHash(data: ByteArray) {
        val input = ByteArray(hash.size + data.size)
        hash.copyInto(input)
        data.copyInto(input, hash.size)
        hash = sha256(input)
        input.wipe()
    }

    fun mixKey(inputKeyMaterial: Secret) {
        val derived = hkdfSha256(inputKeyMaterial, salt = chainingKey, info = Empty, length = 2 * Sha256Length)
        derived.reveal { out ->
            chainingKey.wipe()
            chainingKey = out.copyOfRange(0, Sha256Length)
            cipher.initializeKey(Secret.adopt(out.copyOfRange(Sha256Length, 2 * Sha256Length)))
        }
        derived.destroy()
    }

    fun encryptAndHash(plaintext: ByteArray): ByteArray {
        val ciphertext = cipher.encryptWithAd(hash, plaintext)
        mixHash(ciphertext)
        return ciphertext
    }

    fun decryptAndHash(ciphertext: ByteArray): Secret? {
        val plaintext = cipher.decryptWithAd(hash, ciphertext) ?: return null
        mixHash(ciphertext)
        return plaintext
    }

    /** One state per direction, first the initiator's. This state is destroyed. */
    fun split(): Pair<CipherState, CipherState> {
        val derived = Secret.of(Empty).use { hkdfSha256(it, salt = chainingKey, info = Empty, length = 2 * Sha256Length) }
        val first = CipherState()
        val second = CipherState()
        derived.reveal { out ->
            first.initializeKey(Secret.adopt(out.copyOfRange(0, Sha256Length)))
            second.initializeKey(Secret.adopt(out.copyOfRange(Sha256Length, 2 * Sha256Length)))
        }
        derived.destroy()
        destroy()
        return first to second
    }

    fun destroy() {
        chainingKey.wipe()
        cipher.destroy()
    }

    private companion object {
        val Empty = ByteArray(0)
    }
}
