package com.passmanager.crypto.kdf

import com.passmanager.crypto.Secret
import com.passmanager.crypto.repeatedByte
import com.passmanager.crypto.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** No platform has Argon2 to compare with, so these published tags are the only proof. */
class Argon2idTest {

    /** §5.3. The only vector here with several lanes, a pepper and associated data. */
    @Test
    fun `R-CRYPTO-02 RFC 9106 Argon2id vector`() {
        val tag = argon2id(
            password = Secret.of(repeatedByte(0x01, 32)),
            salt = repeatedByte(0x02, 16),
            parameters = Argon2Parameters(memoryKib = 32, iterations = 3, parallelism = 4),
            tagLength = 32,
            pepper = Secret.of(repeatedByte(0x03, 8)),
            associatedData = repeatedByte(0x04, 12),
        )
        assertEquals(
            "0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659",
            tag.toByteArray().toHex(),
        )
    }

    /** The reference implementation's vector, at the cost real use has. */
    @Test
    fun `reference implementation vector at production cost`() {
        val tag = argon2id(
            password = Secret.ofUtf8("password"),
            salt = "somesalt".encodeToByteArray(),
            parameters = Argon2Parameters(memoryKib = 65536, iterations = 2, parallelism = 1),
        )
        assertEquals(
            "09316115d5cf24ed5a15a31a3ba326e5cf32edc24702987c02b6566f61913cf7",
            tag.toByteArray().toHex(),
        )
    }

    /** An ignored parameter would let a vault open more cheaply than it says. */
    @Test
    fun `every input changes the tag`() {
        val password = Secret.ofUtf8("correct horse battery staple")
        val salt = repeatedByte(0x11, 16)
        val parameters = Argon2Parameters(memoryKib = 64, iterations = 2, parallelism = 2)
        val baseline = argon2id(password, salt, parameters).toByteArray().toHex()

        assertNotEquals(baseline, argon2id(Secret.adopt(password.toByteArray() + 0x21.toByte()), salt, parameters).toByteArray().toHex(), "password")
        assertNotEquals(baseline, argon2id(password, repeatedByte(0x12, 16), parameters).toByteArray().toHex(), "salt")
        assertNotEquals(
            baseline,
            argon2id(password, salt, parameters.copy(memoryKib = 128)).toByteArray().toHex(),
            "memory",
        )
        assertNotEquals(
            baseline,
            argon2id(password, salt, parameters.copy(iterations = 3)).toByteArray().toHex(),
            "iterations",
        )
        assertNotEquals(
            baseline,
            argon2id(password, salt, parameters.copy(parallelism = 1)).toByteArray().toHex(),
            "parallelism",
        )
        assertNotEquals(
            baseline,
            argon2id(password, salt, parameters, pepper = Secret.of(repeatedByte(0x33, 8))).toByteArray().toHex(),
            "pepper",
        )
        assertNotEquals(
            baseline,
            argon2id(password, salt, parameters, associatedData = repeatedByte(0x44, 4)).toByteArray().toHex(),
            "associated data",
        )
    }

    /** Above 64 bytes the tag comes from the chained digest (§3.3). */
    @Test
    fun `tag length is honoured on both sides of the digest ceiling`() {
        val parameters = Argon2Parameters(memoryKib = 32, iterations = 1, parallelism = 1)
        for (length in intArrayOf(4, 16, 32, 63, 64, 65, 96, 128, 1024)) {
            val tag = argon2id(
                password = Secret.ofUtf8("p"),
                salt = repeatedByte(0x55, 16),
                parameters = parameters,
                tagLength = length,
            )
            assertEquals(length, tag.size, "tag length $length")
        }
    }

    /** All three round to the same memory. */
    @Test
    fun `the requested memory is bound into the hash rather than the rounded value`() {
        val password = Secret.ofUtf8("p")
        val salt = repeatedByte(0x66, 16)
        val eight = argon2id(password, salt, Argon2Parameters(8, 1, 1)).toByteArray().toHex()
        val nine = argon2id(password, salt, Argon2Parameters(9, 1, 1)).toByteArray().toHex()
        val ten = argon2id(password, salt, Argon2Parameters(10, 1, 1)).toByteArray().toHex()
        assertNotEquals(eight, nine)
        assertNotEquals(nine, ten)
    }

    @Test
    fun `rejects parameters below the specified floors`() {
        assertFailsWith<IllegalArgumentException> { Argon2Parameters(7, 1, 1) }
        assertFailsWith<IllegalArgumentException> { Argon2Parameters(8, 0, 1) }
        assertFailsWith<IllegalArgumentException> { Argon2Parameters(8, 1, 0) }
        assertFailsWith<IllegalArgumentException> { Argon2Parameters(16, 1, 4) }
    }

    @Test
    fun `rejects a salt shorter than the specification allows`() {
        val parameters = Argon2Parameters(8, 1, 1)
        assertFailsWith<IllegalArgumentException> {
            argon2id(Secret.ofUtf8("p"), repeatedByte(0, 7), parameters)
        }
    }

    @Test
    fun `the shipped default is the cost this project intends`() {
        assertEquals(64 * 1024, Argon2Parameters.Default.memoryKib)
        assertEquals(3, Argon2Parameters.Default.iterations)
        assertEquals(1, Argon2Parameters.Default.parallelism)
    }
}
