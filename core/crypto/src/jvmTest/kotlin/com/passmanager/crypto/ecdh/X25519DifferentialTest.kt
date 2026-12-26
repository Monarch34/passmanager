package com.passmanager.crypto.ecdh

import com.passmanager.crypto.Secret
import com.passmanager.crypto.toHex
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.NamedParameterSpec
import java.security.spec.XECPrivateKeySpec
import java.security.spec.XECPublicKeySpec
import java.math.BigInteger
import javax.crypto.KeyAgreement
import kotlin.test.Test
import kotlin.test.assertEquals

/** The JDK's own `XDH` as an oracle, on random inputs. */
class X25519DifferentialTest {

    @Test
    fun `agrees with the JDK on random scalars and points`() {
        val random = SecureRandom()
        val factory = KeyFactory.getInstance("XDH")
        repeat(10_000) {
            val scalar = ByteArray(32).also(random::nextBytes)
            val point = ByteArray(32).also(random::nextBytes)
            // The JDK clamps the scalar and masks the point too, so raw random bytes suit both.
            val expected = jdkX25519(factory, scalar, point) ?: return@repeat
            assertEquals(expected.toHex(), X25519.scalarMultiply(scalar, point).toHex())
        }
    }

    @Test
    fun `public keys agree with the JDK`() {
        val random = SecureRandom()
        val factory = KeyFactory.getInstance("XDH")
        repeat(1_000) {
            val scalar = ByteArray(32).also(random::nextBytes)
            val base = ByteArray(32).also { it[0] = 9 }
            val expected = jdkX25519(factory, scalar, base) ?: return@repeat
            assertEquals(expected.toHex(), X25519.publicKey(Secret.of(scalar)).toHex())
        }
    }

    /** Null when the JDK refuses a small-order point. */
    private fun jdkX25519(factory: KeyFactory, scalar: ByteArray, point: ByteArray): ByteArray? {
        val spec = NamedParameterSpec.X25519
        val privateKey = factory.generatePrivate(XECPrivateKeySpec(spec, scalar))
        // The JCA wants the high bit already masked.
        val masked = point.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() }
        val u = BigInteger(1, masked.reversedArray())
        val publicKey = factory.generatePublic(XECPublicKeySpec(spec, u))
        return try {
            KeyAgreement.getInstance("XDH").apply {
                init(privateKey)
                doPhase(publicKey, true)
            }.generateSecret()
        } catch (_: java.security.InvalidKeyException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }
}
