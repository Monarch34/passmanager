package com.passmanager.crypto.aead

import com.passmanager.crypto.constantTimeEquals
import com.passmanager.crypto.wipe

/**
 * AES-256-GCM built from a raw AES block function and [GHash] (NIST SP 800-38D).
 *
 * For Apple only, where Kotlin can reach AES but not AES-GCM. It is common code so that the JVM can
 * test it against NIST's vectors and `javax.crypto` (ADR-0015).
 *
 * [encryptBlocks] takes a 32-byte key and whole 16-byte blocks, and returns AES of each block with
 * no chaining and no padding.
 */
internal class GcmConstruction(private val encryptBlocks: (key: ByteArray, input: ByteArray) -> ByteArray) {

    fun seal(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val initialCounter = initialCounter(nonce)
        val sealed = ByteArray(plaintext.size + AesGcm.TagSize)

        val keystream = keystream(key, initialCounter, plaintext.size)
        for (i in plaintext.indices) {
            sealed[i] = (plaintext[i].toInt() xor keystream[i].toInt()).toByte()
        }
        keystream.wipe()

        val tag = tag(key, initialCounter, associatedData, sealed, plaintext.size)
        tag.copyInto(sealed, plaintext.size)
        return sealed
    }

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, associatedData: ByteArray): ByteArray? {
        val ciphertextLength = sealed.size - AesGcm.TagSize
        val initialCounter = initialCounter(nonce)

        // The tag is checked before any byte is decrypted: unauthenticated plaintext is never released.
        val expected = tag(key, initialCounter, associatedData, sealed, ciphertextLength)
        val received = sealed.copyOfRange(ciphertextLength, sealed.size)
        val authentic = constantTimeEquals(expected, received)
        expected.wipe()
        if (!authentic) return null

        val keystream = keystream(key, initialCounter, ciphertextLength)
        val plaintext = ByteArray(ciphertextLength)
        for (i in 0 until ciphertextLength) {
            plaintext[i] = (sealed[i].toInt() xor keystream[i].toInt()).toByte()
        }
        keystream.wipe()
        return plaintext
    }

    /** J0 for a 96-bit nonce: the nonce, then the counter starting at one. */
    private fun initialCounter(nonce: ByteArray): ByteArray {
        val block = ByteArray(BlockSize)
        nonce.copyInto(block)
        block[BlockSize - 1] = 1
        return block
    }

    /**
     * The counters are built here because CommonCrypto's CTR mode increments all 128 bits, while GCM
     * increments only the last 32.
     */
    private fun keystream(key: ByteArray, initialCounter: ByteArray, length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        val blocks = (length + BlockSize - 1) / BlockSize
        val counters = ByteArray(blocks * BlockSize)
        val counter = initialCounter.copyOf()
        for (block in 0 until blocks) {
            incrementCounter(counter)
            counter.copyInto(counters, block * BlockSize)
        }
        counter.wipe()
        val keystream = encryptBlocks(key, counters)
        counters.wipe()
        return keystream
    }

    /** GCM's inc32: the last four bytes only, wrapping within themselves. */
    private fun incrementCounter(block: ByteArray) {
        for (i in BlockSize - 1 downTo BlockSize - 4) {
            val incremented = (block[i].toInt() and 0xff) + 1
            block[i] = incremented.toByte()
            if (incremented <= 0xff) return
        }
    }

    /** GHASH over the associated data and the ciphertext, masked by AES of the initial counter. */
    private fun tag(
        key: ByteArray,
        initialCounter: ByteArray,
        associatedData: ByteArray,
        ciphertext: ByteArray,
        ciphertextLength: Int,
    ): ByteArray {
        val subkey = encryptBlocks(key, ByteArray(BlockSize))
        val hash = GHash(subkey)
        subkey.wipe()

        hash.update(associatedData)
        hash.update(ciphertext, 0, ciphertextLength)
        hash.updateLengths(associatedData.size, ciphertextLength)

        val tag = hash.digest()
        val mask = encryptBlocks(key, initialCounter)
        for (i in tag.indices) {
            tag[i] = (tag[i].toInt() xor mask[i].toInt()).toByte()
        }
        mask.wipe()
        return tag
    }

    private companion object {
        const val BlockSize = 16
    }
}
