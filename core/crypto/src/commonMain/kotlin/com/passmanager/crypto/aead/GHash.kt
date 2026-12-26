package com.passmanager.crypto.aead

/**
 * GCM's authenticator: multiplication in GF(2^128) (NIST SP 800-38D). Only Apple's
 * [GcmConstruction] uses it; it is common code so that the JVM can test it (ADR-0015).
 *
 * Branch-free, and without the usual lookup table: an index derived from the subkey leaks through
 * cache timing.
 */
internal class GHash(subkey: ByteArray) {

    private val hHi = readLongBe(subkey, 0)
    private val hLo = readLongBe(subkey, 8)

    private var accumulatorHi = 0L
    private var accumulatorLo = 0L

    /** Zero-pads at the end of each call: GCM pads the associated data and the ciphertext separately. */
    fun update(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        var consumed = 0
        while (consumed + BlockSize <= length) {
            absorb(
                readLongBe(data, offset + consumed),
                readLongBe(data, offset + consumed + 8),
            )
            consumed += BlockSize
        }
        if (consumed < length) {
            var hi = 0L
            var lo = 0L
            for (i in 0 until 8) {
                hi = (hi shl 8) or byteAt(data, offset, consumed + i, length)
            }
            for (i in 8 until BlockSize) {
                lo = (lo shl 8) or byteAt(data, offset, consumed + i, length)
            }
            absorb(hi, lo)
        }
    }

    /** The final block, both lengths in bits: it stops bytes moving between the two parts unnoticed. */
    fun updateLengths(associatedDataBytes: Int, ciphertextBytes: Int) {
        absorb(associatedDataBytes.toLong() * 8, ciphertextBytes.toLong() * 8)
    }

    fun digest(): ByteArray {
        val out = ByteArray(BlockSize)
        writeLongBe(out, 0, accumulatorHi)
        writeLongBe(out, 8, accumulatorLo)
        return out
    }

    /** Y = (Y xor block) * H, by shift-and-add. */
    private fun absorb(blockHi: Long, blockLo: Long) {
        var xHi = accumulatorHi xor blockHi
        var xLo = accumulatorLo xor blockLo
        var productHi = 0L
        var productLo = 0L
        var multipleHi = hHi
        var multipleLo = hLo

        repeat(64) {
            // All ones when the leading bit is set, zero otherwise: a mask in place of a branch.
            val selected = xHi shr 63
            productHi = productHi xor (multipleHi and selected)
            productLo = productLo xor (multipleLo and selected)

            val overflow = -(multipleLo and 1L)
            multipleLo = (multipleLo ushr 1) or (multipleHi shl 63)
            multipleHi = (multipleHi ushr 1) xor (ReductionPolynomial and overflow)

            xHi = xHi shl 1
        }
        repeat(64) {
            val selected = xLo shr 63
            productHi = productHi xor (multipleHi and selected)
            productLo = productLo xor (multipleLo and selected)

            val overflow = -(multipleLo and 1L)
            multipleLo = (multipleLo ushr 1) or (multipleHi shl 63)
            multipleHi = (multipleHi ushr 1) xor (ReductionPolynomial and overflow)

            xLo = xLo shl 1
        }

        accumulatorHi = productHi
        accumulatorLo = productLo
    }

    private companion object {
        const val BlockSize = 16

        /** x^128 + x^7 + x^2 + x + 1 in GCM's bit order. */
        val ReductionPolynomial = 0xe100000000000000uL.toLong()
    }
}

private fun byteAt(data: ByteArray, offset: Int, index: Int, length: Int): Long =
    if (index < length) data[offset + index].toLong() and 0xff else 0L

private fun readLongBe(source: ByteArray, offset: Int): Long {
    var value = 0L
    for (i in 0 until 8) value = (value shl 8) or (source[offset + i].toLong() and 0xff)
    return value
}

private fun writeLongBe(target: ByteArray, offset: Int, value: Long) {
    for (i in 0 until 8) target[offset + i] = (value ushr (8 * (7 - i))).toByte()
}
