package com.passmanager.crypto.aead

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The AES-GCM construction iOS uses, run here with the JVM's AES block in place of
 * CommonCrypto's (ADR-0015). Everything but the block cipher is the code an iPhone runs.
 */
class GcmConstructionTest {

    private val construction = GcmConstruction { key, input ->
        Cipher.getInstance("AES/ECB/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            doFinal(input)
        }
    }

    @Test
    fun `R-CRYPTO-06 every NIST vector for AES-256 with a 96-bit nonce and a 128-bit tag`() {
        val lines = checkNotNull(javaClass.getResourceAsStream("/nist/gcm-aes256-iv96-tag128.txt"))
            .bufferedReader().use { it.readLines() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
        var sealed = 0
        var opened = 0
        var refused = 0
        for ((index, line) in lines.withIndex()) {
            val f = line.split(' ')
            val at = "vector ${index + 1}: $line"
            when (f[0]) {
                "E" -> {
                    val key = hex(f[1])
                    val nonce = hex(f[2])
                    val plaintext = hex(f[3])
                    val aad = hex(f[4])
                    val expected = hex(f[5]) + hex(f[6])
                    assertContentEquals(expected, construction.seal(key, nonce, plaintext, aad), at)
                    assertContentEquals(plaintext, construction.open(key, nonce, expected, aad), at)
                    sealed++
                }
                "D" -> {
                    val result = construction.open(hex(f[1]), hex(f[2]), hex(f[3]) + hex(f[5]), hex(f[4]))
                    if (f[6] == "FAIL") {
                        assertNull(result, "$at: a wrong tag was accepted")
                        refused++
                    } else {
                        assertContentEquals(hex(f[6]), result, at)
                        opened++
                    }
                }
                else -> error("unknown line: $line")
            }
        }
        // The file is the whole set; a truncated copy must not pass as one.
        assertEquals(listOf(375, 184, 191), listOf(sealed, opened, refused))
    }

    @Test
    fun `R-CRYPTO-06 the construction and the platform's AES-GCM give the same bytes`() {
        val random = Random(20261218)
        repeat(Cases) { case ->
            val key = random.nextBytes(AesGcm.KeySize)
            val nonce = random.nextBytes(AesGcm.NonceSize)
            val plaintext = random.nextBytes(random.nextInt(4097))
            val aad = random.nextBytes(random.nextInt(513))
            val at = "case $case (${plaintext.size} bytes, ${aad.size} associated)"

            val ours = construction.seal(key, nonce, plaintext, aad)
            val platforms = platformAesGcmSeal(key, nonce, plaintext, aad)
            assertContentEquals(platforms, ours, at)
            assertContentEquals(plaintext, construction.open(key, nonce, platforms, aad), at)
            assertContentEquals(plaintext, platformAesGcmOpen(key, nonce, ours, aad), at)

            // One bit changed anywhere, the tag included: refused.
            val bit = random.nextInt(ours.size * 8)
            val altered = ours.copyOf()
            altered[bit / 8] = (altered[bit / 8].toInt() xor (1 shl (bit % 8))).toByte()
            assertNull(construction.open(key, nonce, altered, aad), "$at: bit $bit")
        }
    }

    private fun hex(text: String): ByteArray =
        if (text == "-") ByteArray(0) else ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private companion object {
        const val Cases = 10_000
    }
}
