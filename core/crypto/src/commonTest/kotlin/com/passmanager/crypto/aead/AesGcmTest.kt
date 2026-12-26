package com.passmanager.crypto.aead

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hex
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** On Apple this is what checks the CommonCrypto call around [GcmConstruction]. */
class AesGcmTest {

    private val zeroKey = Secret.of(
        hex("0000000000000000000000000000000000000000000000000000000000000000")
    )
    private val vectorKey = Secret.of(
        hex("feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308")
    )

    @Test
    fun `vector 13 - an empty message`() {
        assertEquals(
            "530f8afbc74536b9a963b4f1c4cb738b",
            AesGcm.seal(zeroKey, hex("000000000000000000000000"), Secret.of(ByteArray(0))).toHex(),
        )
    }

    @Test
    fun `vector 14 - exactly one block`() {
        assertEquals(
            "cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919",
            AesGcm.seal(zeroKey, hex("000000000000000000000000"), Secret.of(hex(SixteenZeroBytes))).toHex(),
        )
    }

    /** The message and the associated data both end in a partial block, and each is padded separately. */
    @Test
    fun `vector 16 - a partial final block with associated data`() {
        assertEquals(
            VectorCiphertext + "76fc6ece0f4e1768cddf8853bb2d551b",
            AesGcm.seal(
                vectorKey,
                hex(VectorNonce),
                Secret.of(hex(VectorPlaintext)),
                hex("feedfacedeadbeeffeedfacedeadbeefabaddad2"),
            ).toHex(),
        )
    }

    @Test
    fun `associated data changes the tag and nothing else`() {
        val withAad = AesGcm.seal(
            vectorKey,
            hex(VectorNonce),
            Secret.of(hex(VectorPlaintext)),
            hex("feedfacedeadbeeffeedfacedeadbeefabaddad2"),
        ).toHex()
        val withoutAad = AesGcm.seal(vectorKey, hex(VectorNonce), Secret.of(hex(VectorPlaintext))).toHex()

        val ciphertextLength = VectorCiphertext.length
        assertEquals(withoutAad.substring(0, ciphertextLength), withAad.substring(0, ciphertextLength))
        assertNotEquals(withoutAad.substring(ciphertextLength), withAad.substring(ciphertextLength))
    }

    /** Partial, exactly full and just-over blocks, for the message and the associated data. */
    @Test
    fun `round trips at every boundary length`() {
        val key = Secret.random(AesGcm.KeySize)
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        for (messageSize in intArrayOf(0, 1, 15, 16, 17, 31, 32, 33, 127, 128, 129, 1000)) {
            for (aadSize in intArrayOf(0, 1, 16, 17, 64)) {
                val plaintext = ByteArray(messageSize) { (it * 7 and 0xff).toByte() }
                val aad = ByteArray(aadSize) { (it * 13 and 0xff).toByte() }
                val sealed = AesGcm.seal(key, nonce, Secret.of(plaintext), aad)
                assertEquals(messageSize + AesGcm.TagSize, sealed.size)
                assertEquals(
                    plaintext.toHex(),
                    assertNotNull(
                        AesGcm.open(key, nonce, sealed, aad),
                        "message $messageSize, associated data $aadSize",
                    ).toByteArray().toHex(),
                )
            }
        }
    }

    @Test
    fun `R-CRYPTO-03 rejects anything that was altered`() {
        val key = Secret.random(AesGcm.KeySize)
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        val aad = "version=2".encodeToByteArray()
        val sealed = AesGcm.seal(key, nonce, Secret.ofUtf8("the secret"), aad)

        for (index in sealed.indices) {
            val altered = sealed.copyOf()
            altered[index] = (altered[index].toInt() xor 1).toByte()
            assertNull(AesGcm.open(key, nonce, altered, aad), "flipped a bit at byte $index")
        }
        assertNull(AesGcm.open(key, nonce, sealed, "version=3".encodeToByteArray()), "associated data")
        assertNull(AesGcm.open(key, secureRandomBytes(AesGcm.NonceSize), sealed, aad), "nonce")
        assertNull(AesGcm.open(Secret.random(AesGcm.KeySize), nonce, sealed, aad), "key")
    }

    @Test
    fun `rejects input too short to contain a tag`() {
        val key = Secret.random(AesGcm.KeySize)
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        for (size in 0 until AesGcm.TagSize) {
            assertNull(AesGcm.open(key, nonce, ByteArray(size)), "$size bytes")
        }
    }

    @Test
    fun `rejects key and nonce sizes other than the fixed ones`() {
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        assertFailsWith<IllegalArgumentException> {
            AesGcm.seal(Secret.random(16), nonce, Secret.random(1))
        }
        assertFailsWith<IllegalArgumentException> {
            AesGcm.seal(Secret.random(AesGcm.KeySize), secureRandomBytes(16), Secret.random(1))
        }
    }

    private companion object {
        const val SixteenZeroBytes = "00000000000000000000000000000000"
        const val VectorNonce = "cafebabefacedbaddecaf888"
        const val VectorPlaintext =
            "d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a72" +
                "1c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39"
        const val VectorCiphertext =
            "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa" +
                "8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662"
    }
}
