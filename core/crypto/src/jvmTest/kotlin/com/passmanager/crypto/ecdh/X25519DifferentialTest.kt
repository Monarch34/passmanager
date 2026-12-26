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

/**
 * The common implementation against the JVM's own `XDH`, on random inputs.
 *
 * RFC 7748's vectors pin four points; this pins ten thousand more, drawn at random, against
 * an implementation this project does not maintain. The platform is the oracle and never
 * the implementation: on Android below API 33 and on Apple it is not available at all.
 */
class X25519DifferentialTest {

    @Test
    fun `agrees with the JDK on random scalars and points`() {
        val random = SecureRandom()
        val factory = KeyFactory.getInstance("XDH")
        repeat(10_000) {
            val scalar = ByteArray(32).also(random::nextBytes)
            val point = ByteArray(32).also(random::nextBytes)
            // The JDK clamps the scalar and masks the point's high bit exactly as RFC 7748
            // says, so raw random bytes are a fair input to both.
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

    /** X25519(scalar, point) through the JCA, or null when the JDK refuses a small-order point. */
    private fun jdkX25519(factory: KeyFactory, scalar: ByteArray, point: ByteArray): ByteArray? {
        val spec = NamedParameterSpec.X25519
        val privateKey = factory.generatePrivate(XECPrivateKeySpec(spec, scalar))
        // The JCA takes the u-coordinate as a big integer with the high bit already masked.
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
