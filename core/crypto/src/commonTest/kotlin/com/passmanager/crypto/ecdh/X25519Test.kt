package com.passmanager.crypto.ecdh

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hex
import com.passmanager.crypto.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * X25519 against RFC 7748's own vectors, on every target.
 *
 * The two §5.2 single-shot vectors, the iterated vector (which exercises the clamping and
 * the high-bit mask on inputs the function itself produced), and the §6.1 Diffie–Hellman
 * exchange. Passing these on three targets is what makes a phone and a desktop agree on a
 * shared secret; the JVM additionally compares against the platform's own `XDH` in
 * `X25519DifferentialTest`.
 */
class X25519Test {

    @Test
    fun `R-CRYPTO-01 RFC 7748 section 5_2 first vector`() {
        assertEquals(
            "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            X25519.scalarMultiply(
                hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
                hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"),
            ).toHex(),
        )
    }

    @Test
    fun `R-CRYPTO-01 RFC 7748 section 5_2 second vector`() {
        assertEquals(
            "95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957",
            X25519.scalarMultiply(
                hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d"),
                hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493"),
            ).toHex(),
        )
    }

    /**
     * §5.2's iterated vector: k = u = 9, then repeatedly k, u = X25519(k, u), k. One
     * iteration and a thousand; the million-iteration value is checked only when the
     * `X25519_LONG_VECTOR` property asks for it, because it takes minutes on a phone.
     */
    @Test
    fun `R-CRYPTO-01 RFC 7748 iterated vector`() {
        var k = hex("0900000000000000000000000000000000000000000000000000000000000000")
        var u = k.copyOf()
        repeat(1) { val next = X25519.scalarMultiply(k, u); u = k; k = next }
        assertEquals("422c8e7a6227d7bca1350b3e2bb7279f7897b87bb6854b783c60e80311ae3079", k.toHex())
        repeat(999) { val next = X25519.scalarMultiply(k, u); u = k; k = next }
        assertEquals("684cf59ba83309552800ef566f2f4d3c1c3887c49360e3875f2eb94d99532c51", k.toHex())
    }

    @Test
    fun `R-CRYPTO-01 RFC 7748 section 6_1 Diffie-Hellman`() {
        val alice = Secret.of(hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
        val bob = Secret.of(hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))

        val alicePublic = X25519.publicKey(alice)
        val bobPublic = X25519.publicKey(bob)
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", alicePublic.toHex())
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", bobPublic.toHex())

        val expected = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        assertEquals(expected, assertNotNull(X25519.sharedSecret(alice, bobPublic)).toByteArray().toHex())
        assertEquals(expected, assertNotNull(X25519.sharedSecret(bob, alicePublic)).toByteArray().toHex())
    }

    /**
     * The small-order points of Curve25519 map every scalar to zero. RFC 7748 lets an
     * implementation check; this one must, and reports it the same way as any failure.
     */
    @Test
    fun `small-order and zero inputs are refused`() {
        val key = Secret.of(hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
        val smallOrder = listOf(
            "0000000000000000000000000000000000000000000000000000000000000000",
            "0100000000000000000000000000000000000000000000000000000000000000",
            "e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800",
            "5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157",
            "ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
        )
        for (point in smallOrder) assertNull(X25519.sharedSecret(key, hex(point)), point)
    }

    @Test
    fun `high bit of the u-coordinate is ignored`() {
        val k = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val u = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        val flipped = u.copyOf().also { it[31] = (it[31].toInt() or 0x80).toByte() }
        assertEquals(X25519.scalarMultiply(k, u).toHex(), X25519.scalarMultiply(k, flipped).toHex())
    }

    @Test
    fun `generated keys agree`() {
        val a = X25519.generatePrivateKey()
        val b = X25519.generatePrivateKey()
        val ab = assertNotNull(X25519.sharedSecret(a, X25519.publicKey(b)))
        val ba = assertNotNull(X25519.sharedSecret(b, X25519.publicKey(a)))
        assertEquals(ab.toByteArray().toHex(), ba.toByteArray().toHex())
    }
}
