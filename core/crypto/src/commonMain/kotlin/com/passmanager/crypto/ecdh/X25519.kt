package com.passmanager.crypto.ecdh

import com.passmanager.crypto.Secret
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe

/**
 * X25519 (RFC 7748): Diffie–Hellman on Curve25519, in common Kotlin.
 *
 * ### Why this is here and not taken from the platform
 *
 * The rule of this module is that primitives come from the platform and only the
 * composition is shared. X25519 is the third exception, for the same reason as Argon2id
 * and BLAKE2b: two of the three targets do not have it. The JCA offers `XDH` from Java 11,
 * but Android only from API 33 (the floor is 26); Apple has Curve25519 only in CryptoKit,
 * which is Swift-only and unreachable from Kotlin/Native. The alternative to one shared
 * implementation is a bundled provider on Android (eight megabytes in 1.x) and a fourth
 * implementation in Swift, all of which must agree byte for byte with the desktop forever
 * — and a link handshake is exactly the place where "agree byte for byte" is load-bearing.
 *
 * ### What is implemented
 *
 * The Montgomery ladder of RFC 7748 §5 over the field 2^255 − 19, in the representation
 * TweetNaCl uses: sixteen 16-bit limbs held in `Long`s, so a limb product fits in 64 bits
 * and carries are ordinary integer arithmetic. It is not the fastest way to write this — a
 * handshake needs three of these and each costs on the order of a millisecond on a phone,
 * which is fine — but it is the shortest correct one, and short is what a solo maintainer
 * can keep vector-clean.
 *
 * Every conditional on secret data is a mask: the ladder swap is arithmetic
 * (`conditionalSwap`), never a branch, so the sequence of operations does not depend on
 * the scalar. The all-zero output check is done by ORing bytes, as §6.1 prescribes. What
 * this code cannot promise is that a JIT keeps it that way; the design keeps the exposure
 * small by using every key exactly twice and wiping it, so there is no long-lived key
 * for repeated measurement to target.
 *
 * ### Contract
 *
 * - [scalarMultiply] clamps the scalar and masks the u-coordinate's high bit exactly as
 *   §5 says, so any 32 bytes are a valid input and the same input always gives the same
 *   output on every target.
 * - [sharedSecret] refuses the all-zero result that a small-order point produces. RFC 7748
 *   says implementations MAY check; here it is mandatory, because a peer that sends such a
 *   point is either broken or hostile and either way there is no session to have.
 * - Published vectors (§5.2 including the iterated ones, §6.1) run on every target, and on
 *   the JVM the result is also compared against the platform's own `XDH`, which is used as
 *   an oracle and never as the implementation.
 */
public object X25519 {

    public const val KeySize: Int = 32

    /** A private key: 32 random bytes. Clamping happens at use, so the raw bytes are kept. */
    public fun generatePrivateKey(): Secret = Secret.adopt(secureRandomBytes(KeySize))

    /** The public key for [privateKey]: X25519(k, 9). */
    public fun publicKey(privateKey: Secret): ByteArray {
        require(privateKey.size == KeySize) { "private key is ${privateKey.size} bytes; X25519 needs $KeySize" }
        return privateKey.reveal { scalarMultiply(it, BasePoint) }
    }

    /**
     * X25519(k, u) for a peer's public key, or `null` if the result is all zero.
     *
     * Null rather than an exception, and not distinguishable from any other failure a
     * handshake reports: which of the small-order points was sent is not information the
     * sender needs.
     */
    public fun sharedSecret(privateKey: Secret, peerPublicKey: ByteArray): Secret? {
        require(privateKey.size == KeySize) { "private key is ${privateKey.size} bytes; X25519 needs $KeySize" }
        require(peerPublicKey.size == KeySize) { "public key is ${peerPublicKey.size} bytes; X25519 needs $KeySize" }
        val shared = privateKey.reveal { scalarMultiply(it, peerPublicKey) }
        var accumulated = 0
        for (byte in shared) accumulated = accumulated or byte.toInt()
        if (accumulated and 0xff == 0) {
            shared.wipe()
            return null
        }
        return Secret.adopt(shared)
    }

    /**
     * The raw function of RFC 7748 §5: `k` is clamped, `u`'s high bit is masked, and the
     * result is the u-coordinate of the scalar multiple. Exposed for the vector tests; the
     * two functions above are what callers use.
     */
    public fun scalarMultiply(scalar: ByteArray, u: ByteArray): ByteArray {
        require(scalar.size == KeySize && u.size == KeySize)
        val k = scalar.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()

        val x = unpack(u)
        val a = LongArray(Limbs).also { it[0] = 1 }
        val b = x.copyOf()
        val c = LongArray(Limbs)
        val d = LongArray(Limbs).also { it[0] = 1 }
        val e = LongArray(Limbs)
        val f = LongArray(Limbs)

        for (i in 254 downTo 0) {
            val bit = ((k[i shr 3].toInt() ushr (i and 7)) and 1).toLong()
            conditionalSwap(a, b, bit)
            conditionalSwap(c, d, bit)
            add(e, a, c)
            subtract(a, a, c)
            add(c, b, d)
            subtract(b, b, d)
            square(d, e)
            square(f, a)
            multiply(a, c, a)
            multiply(c, b, e)
            add(e, a, c)
            subtract(a, a, c)
            square(b, a)
            subtract(c, d, f)
            multiply(a, c, A24)
            add(a, a, d)
            multiply(c, c, a)
            multiply(a, d, f)
            multiply(d, b, x)
            square(b, e)
            conditionalSwap(a, b, bit)
            conditionalSwap(c, d, bit)
        }

        invert(c, c)
        multiply(a, a, c)
        val out = pack(a)

        k.wipe()
        for (limbs in arrayOf(x, a, b, c, d, e, f)) limbs.fill(0)
        return out
    }

    // ── Field arithmetic over 2^255 − 19, sixteen 16-bit limbs in Longs ──────────────────

    private const val Limbs = 16

    /** The u-coordinate of the base point: 9. */
    private val BasePoint = ByteArray(KeySize).also { it[0] = 9 }

    /** (A − 2) / 4 = 121665, the constant in the ladder's doubling step. */
    private val A24 = LongArray(Limbs).also { it[0] = 0xDB41; it[1] = 1 }

    private fun unpack(bytes: ByteArray): LongArray {
        val out = LongArray(Limbs)
        for (i in 0 until Limbs) {
            out[i] = (bytes[2 * i].toLong() and 0xff) or ((bytes[2 * i + 1].toLong() and 0xff) shl 8)
        }
        // RFC 7748 §5: the high bit of the last byte is ignored.
        out[15] = out[15] and 0x7fff
        return out
    }

    /** Fully reduces modulo 2^255 − 19 and serialises little-endian. */
    private fun pack(n: LongArray): ByteArray {
        val t = n.copyOf()
        carry(t); carry(t); carry(t)
        val m = LongArray(Limbs)
        repeat(2) {
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) {
                m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1)
                m[i - 1] = m[i - 1] and 0xffff
            }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val borrow = (m[15] shr 16) and 1
            m[14] = m[14] and 0xffff
            conditionalSwap(t, m, 1 - borrow)
        }
        val out = ByteArray(KeySize)
        for (i in 0 until Limbs) {
            out[2 * i] = (t[i] and 0xff).toByte()
            out[2 * i + 1] = ((t[i] shr 8) and 0xff).toByte()
        }
        t.fill(0); m.fill(0)
        return out
    }

    /** Propagates carries; the top limb's overflow wraps to the bottom as 38 = 2 · 19. */
    private fun carry(o: LongArray) {
        for (i in 0 until Limbs) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c shl 16
        }
    }

    /** Swaps `p` and `q` when `bit` is 1, through a mask and never a branch. */
    private fun conditionalSwap(p: LongArray, q: LongArray, bit: Long) {
        val mask = -bit // 0 or all ones
        for (i in 0 until Limbs) {
            val t = mask and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun add(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until Limbs) o[i] = a[i] + b[i]
    }

    private fun subtract(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until Limbs) o[i] = a[i] - b[i]
    }

    private fun multiply(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until Limbs) {
            val ai = a[i]
            for (j in 0 until Limbs) t[i + j] += ai * b[j]
        }
        // 2^256 ≡ 38 (mod 2^255 − 19): fold the upper half back down.
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        for (i in 0 until Limbs) o[i] = t[i]
        carry(o)
        carry(o)
        t.fill(0)
    }

    private fun square(o: LongArray, a: LongArray) = multiply(o, a, a)

    /** Inversion by Fermat: a^(p − 2), with the exponent's two zero bits at positions 2 and 4. */
    private fun invert(o: LongArray, i: LongArray) {
        val c = i.copyOf()
        for (a in 253 downTo 0) {
            square(c, c)
            if (a != 2 && a != 4) multiply(c, c, i)
        }
        c.copyInto(o)
        c.fill(0)
    }
}
