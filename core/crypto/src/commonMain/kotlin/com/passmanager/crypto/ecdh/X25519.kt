package com.passmanager.crypto.ecdh

import com.passmanager.crypto.Secret
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe

/**
 * X25519 (RFC 7748) in common Kotlin: Android has it only from API 33, and Apple only in Swift.
 *
 * The Montgomery ladder of §5 on sixteen 16-bit limbs held in `Long`s, as in TweetNaCl. A condition
 * on secret data is always a mask, never a branch.
 */
public object X25519 {

    public const val KeySize: Int = 32

    /** 32 random bytes; clamping happens at use. */
    public fun generatePrivateKey(): Secret = Secret.adopt(secureRandomBytes(KeySize))

    public fun publicKey(privateKey: Secret): ByteArray {
        require(privateKey.size == KeySize) { "private key is ${privateKey.size} bytes; X25519 needs $KeySize" }
        return privateKey.reveal { scalarMultiply(it, BasePoint) }
    }

    /**
     * Null if the result is all zero, which a small-order public key produces: such a peer gets no
     * session. The caller erases the result.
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

    /** RFC 7748 §5: clamps [scalar] and ignores the high bit of [u]. Public for the test vectors. */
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

    private const val Limbs = 16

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

    /** The top limb's overflow wraps to the bottom as 38 = 2 · 19. */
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

    /** a^(p − 2): bits 2 and 4 are the exponent's only zeros. */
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
