package com.passmanager.crypto.kdf

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.Blake2b
import com.passmanager.crypto.wipe

/** Stored in every vault, so that one stays openable after the defaults rise. */
public data class Argon2Parameters(
    /** In KiB. Rounded down internally to a multiple of `4 * parallelism`. */
    public val memoryKib: Int,
    /** Passes over the memory. */
    public val iterations: Int,
    /** Lanes. They run one after another here, so more lanes only help an attacker with threads. */
    public val parallelism: Int,
) {
    init {
        require(parallelism in 1..MaxParallelism) {
            "parallelism $parallelism is outside 1..$MaxParallelism"
        }
        require(iterations >= 1) { "iterations $iterations must be at least 1" }
        require(memoryKib >= 8 * parallelism) {
            "memory $memoryKib KiB is below the 8 * parallelism = ${8 * parallelism} KiB floor"
        }
    }

    public companion object {
        private const val MaxParallelism = (1 shl 24) - 1

        /**
         * RFC 9106 §4's second option, but with one lane instead of four. 64 MiB has to fit on the
         * smallest supported phone during unlock.
         */
        public val Default: Argon2Parameters = Argon2Parameters(memoryKib = 64 * 1024, iterations = 3, parallelism = 1)

        /** Costlier than [Default]: an exported file may lie for years where anyone can copy it. */
        public val Export: Argon2Parameters = Argon2Parameters(memoryKib = 128 * 1024, iterations = 4, parallelism = 1)
    }
}

/**
 * Argon2id version 1.3 (RFC 9106), written here because no platform offers it.
 *
 * @param password borrowed; the caller erases it.
 * @param salt at least 8 bytes, unique per vault, not secret.
 * @param pepper RFC 9106's secret value K, kept apart from the vault file so that a stolen file
 *   alone cannot be guessed at.
 * @return the derived key, which the caller erases.
 */
public fun argon2id(
    password: Secret,
    salt: ByteArray,
    parameters: Argon2Parameters,
    tagLength: Int = 32,
    pepper: Secret? = null,
    associatedData: ByteArray = EmptyBytes,
): Secret {
    require(salt.size >= MinSaltSize) {
        "salt is ${salt.size} bytes; Argon2 requires at least $MinSaltSize"
    }
    require(tagLength >= MinTagSize) {
        "tag length $tagLength is below the $MinTagSize byte minimum"
    }
    val argon2 = Argon2(parameters, tagLength)
    return try {
        password.reveal { passwordBytes ->
            val derive = { pepperBytes: ByteArray ->
                Secret.adopt(argon2.derive(passwordBytes, salt, pepperBytes, associatedData))
            }
            if (pepper == null) derive(EmptyBytes) else pepper.reveal(derive)
        }
    } finally {
        argon2.erase()
    }
}

private const val MinSaltSize = 8
private const val MinTagSize = 4
private val EmptyBytes = ByteArray(0)

/** 1 KiB as 64-bit words. */
private const val WordsPerBlock = 128

/** Segments per lane. */
private const val SyncPoints = 4

private const val AddressesPerBlock = 128

private const val TypeArgon2id = 2L

private const val Version13 = 0x13

private class Argon2(
    private val parameters: Argon2Parameters,
    private val tagLength: Int,
) {
    private val lanes = parameters.parallelism

    /** RFC 9106's m': the requested memory rounded down to whole segments. */
    private val blocks = (parameters.memoryKib / (SyncPoints * lanes)) * (SyncPoints * lanes)
    private val segmentLength = blocks / (SyncPoints * lanes)
    private val laneLength = segmentLength * SyncPoints

    private val memory: LongArray

    init {
        // Checked here because the allocation would fail without naming the parameter.
        val words = blocks.toLong() * WordsPerBlock
        require(words <= Int.MAX_VALUE) {
            "memory ${parameters.memoryKib} KiB exceeds the largest array this can address"
        }
        memory = LongArray(words.toInt())
    }

    private val r = LongArray(WordsPerBlock)
    private val z = LongArray(WordsPerBlock)

    /** For data-independent addressing. `zero` must stay zero. */
    private val zero = LongArray(WordsPerBlock)
    private val addressInput = LongArray(WordsPerBlock)
    private val addresses = LongArray(WordsPerBlock)

    /** Everything here held password-derived material. */
    fun erase() {
        memory.fill(0)
        r.fill(0)
        z.fill(0)
        addresses.fill(0)
        addressInput.fill(0)
    }

    fun derive(
        password: ByteArray,
        salt: ByteArray,
        secret: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        val h0 = initialHash(password, salt, secret, associatedData)
        seedFirstBlocks(h0)
        h0.wipe()

        for (pass in 0 until parameters.iterations) {
            for (slice in 0 until SyncPoints) {
                for (lane in 0 until lanes) {
                    fillSegment(pass, slice, lane)
                }
            }
        }

        val last = LongArray(WordsPerBlock)
        memory.copyInto(last, 0, (laneLength - 1) * WordsPerBlock, laneLength * WordsPerBlock)
        for (lane in 1 until lanes) {
            val offset = (lane * laneLength + laneLength - 1) * WordsPerBlock
            for (i in 0 until WordsPerBlock) last[i] = last[i] xor memory[offset + i]
        }

        val bytes = ByteArray(WordsPerBlock * 8)
        for (i in 0 until WordsPerBlock) writeLongLe(bytes, i * 8, last[i])
        last.fill(0)
        val tag = variableLengthHash(tagLength, bytes)
        bytes.wipe()
        return tag
    }

    /** H0 (§3.2). It takes the memory that was asked for, not the rounded-down [blocks]. */
    private fun initialHash(
        password: ByteArray,
        salt: ByteArray,
        secret: ByteArray,
        associatedData: ByteArray,
    ): ByteArray = Blake2b(64)
        .updateLe32(lanes)
        .updateLe32(tagLength)
        .updateLe32(parameters.memoryKib)
        .updateLe32(parameters.iterations)
        .updateLe32(Version13)
        .updateLe32(TypeArgon2id.toInt())
        .updateLengthPrefixed(password)
        .updateLengthPrefixed(salt)
        .updateLengthPrefixed(secret)
        .updateLengthPrefixed(associatedData)
        .digest()

    private fun seedFirstBlocks(h0: ByteArray) {
        val input = ByteArray(h0.size + 8)
        h0.copyInto(input)
        for (lane in 0 until lanes) {
            for (index in 0 until 2) {
                writeIntLe(input, h0.size, index)
                writeIntLe(input, h0.size + 4, lane)
                val block = variableLengthHash(WordsPerBlock * 8, input)
                readBlock(block, (lane * laneLength + index) * WordsPerBlock)
                block.wipe()
            }
        }
        input.wipe()
    }

    private fun readBlock(bytes: ByteArray, destination: Int) {
        for (i in 0 until WordsPerBlock) {
            memory[destination + i] = readLongLe(bytes, i * 8)
        }
    }

    private fun fillSegment(pass: Int, slice: Int, lane: Int) {
        // Argon2id: data-independent addressing for the first half of the first pass, then data-dependent.
        val dataIndependent = pass == 0 && slice < SyncPoints / 2
        if (dataIndependent) {
            addressInput.fill(0)
            addresses.fill(0)
            addressInput[0] = pass.toLong()
            addressInput[1] = lane.toLong()
            addressInput[2] = slice.toLong()
            addressInput[3] = blocks.toLong()
            addressInput[4] = parameters.iterations.toLong()
            addressInput[5] = TypeArgon2id
        }

        // The first two blocks of each lane were seeded.
        val start = if (pass == 0 && slice == 0) 2 else 0
        if (start == 2 && dataIndependent) nextAddresses()

        var current = lane * laneLength + slice * segmentLength + start
        var previous = if (current % laneLength == 0) current + laneLength - 1 else current - 1

        for (index in start until segmentLength) {
            // After a lane's first block the predecessor is that block, not the lane's last one.
            if (current % laneLength == 1) previous = current - 1

            val pseudoRandom = if (dataIndependent) {
                if (index % AddressesPerBlock == 0) nextAddresses()
                addresses[index % AddressesPerBlock]
            } else {
                memory[previous * WordsPerBlock]
            }

            // Nothing in another lane is finished during the first segment.
            val referenceLane = if (pass == 0 && slice == 0) {
                lane
            } else {
                ((pseudoRandom ushr 32) % lanes.toLong()).toInt()
            }
            val referenceIndex =
                referenceIndex(pass, slice, index, pseudoRandom, referenceLane == lane)

            compress(
                destination = current * WordsPerBlock,
                x = previous * WordsPerBlock,
                y = (referenceLane * laneLength + referenceIndex) * WordsPerBlock,
                // Version 1.3 mixes later passes in; version 1.0 overwrote.
                xorIntoDestination = pass != 0,
            )
            current++
            previous++
        }
    }

    /** The next 128 pseudo-random values (§3.3). */
    private fun nextAddresses() {
        addressInput[6]++
        compressArrays(addresses, zero, addressInput)
        compressArrays(addresses, zero, addresses)
    }

    /** The reference implementation's `index_alpha`: a finished block, more often a recent one. */
    private fun referenceIndex(
        pass: Int,
        slice: Int,
        index: Int,
        pseudoRandom: Long,
        sameLane: Boolean,
    ): Int {
        val areaSize: Int = if (pass == 0) {
            when {
                slice == 0 -> index - 1
                sameLane -> slice * segmentLength + index - 1
                // Another lane may not have written its newest block yet.
                else -> slice * segmentLength + if (index == 0) -1 else 0
            }
        } else {
            val finished = laneLength - segmentLength
            if (sameLane) finished + index - 1 else finished + if (index == 0) -1 else 0
        }

        var relative = pseudoRandom and 0xffff_ffffL
        relative = (relative * relative) ushr 32
        relative = areaSize - 1L - ((areaSize.toLong() * relative) ushr 32)

        val startPosition = if (pass == 0 || slice == SyncPoints - 1) {
            0L
        } else {
            ((slice + 1) * segmentLength).toLong()
        }
        return ((startPosition + relative) % laneLength).toInt()
    }

    private fun compress(destination: Int, x: Int, y: Int, xorIntoDestination: Boolean) {
        for (i in 0 until WordsPerBlock) r[i] = memory[x + i] xor memory[y + i]
        permute()
        if (xorIntoDestination) {
            for (i in 0 until WordsPerBlock) {
                memory[destination + i] = memory[destination + i] xor r[i] xor z[i]
            }
        } else {
            for (i in 0 until WordsPerBlock) memory[destination + i] = r[i] xor z[i]
        }
    }

    /** [compress] over standalone blocks. `destination` may alias `y`: both are read first. */
    private fun compressArrays(destination: LongArray, x: LongArray, y: LongArray) {
        for (i in 0 until WordsPerBlock) r[i] = x[i] xor y[i]
        permute()
        for (i in 0 until WordsPerBlock) destination[i] = r[i] xor z[i]
    }

    /** Reads `r`, leaves the result in `z`. */
    private fun permute() {
        r.copyInto(z)
        // Rows of sixteen words, then columns of eight word pairs.
        for (i in 0 until 8) round(16 * i, stride = 2)
        for (i in 0 until 8) round(2 * i, stride = 16)
    }

    private fun round(base: Int, stride: Int) {
        val i0 = base
        val i1 = base + 1
        val i2 = base + stride
        val i3 = i2 + 1
        val i4 = base + 2 * stride
        val i5 = i4 + 1
        val i6 = base + 3 * stride
        val i7 = i6 + 1
        val i8 = base + 4 * stride
        val i9 = i8 + 1
        val i10 = base + 5 * stride
        val i11 = i10 + 1
        val i12 = base + 6 * stride
        val i13 = i12 + 1
        val i14 = base + 7 * stride
        val i15 = i14 + 1

        mix(i0, i4, i8, i12)
        mix(i1, i5, i9, i13)
        mix(i2, i6, i10, i14)
        mix(i3, i7, i11, i15)
        mix(i0, i5, i10, i15)
        mix(i1, i6, i11, i12)
        mix(i2, i7, i8, i13)
        mix(i3, i4, i9, i14)
    }

    /** BLAKE2b's mixing function plus Argon2's `2 * low32(a) * low32(b)`. */
    private fun mix(a: Int, b: Int, c: Int, d: Int) {
        var va = z[a]
        var vb = z[b]
        var vc = z[c]
        var vd = z[d]

        va += vb + 2L * (va and 0xffff_ffffL) * (vb and 0xffff_ffffL)
        vd = (vd xor va).rotateRight(32)
        vc += vd + 2L * (vc and 0xffff_ffffL) * (vd and 0xffff_ffffL)
        vb = (vb xor vc).rotateRight(24)
        va += vb + 2L * (va and 0xffff_ffffL) * (vb and 0xffff_ffffL)
        vd = (vd xor va).rotateRight(16)
        vc += vd + 2L * (vc and 0xffff_ffffL) * (vd and 0xffff_ffffL)
        vb = (vb xor vc).rotateRight(63)

        z[a] = va
        z[b] = vb
        z[c] = vc
        z[d] = vd
    }
}

/** H' (§3.3): BLAKE2b past its 64-byte limit, by chaining digests and keeping half of each. */
private fun variableLengthHash(outputLength: Int, input: ByteArray): ByteArray {
    if (outputLength <= Blake2b.MaxDigestSize) {
        return Blake2b(outputLength).updateLe32(outputLength).update(input).digest()
    }
    val out = ByteArray(outputLength)
    var v = Blake2b(Blake2b.MaxDigestSize).updateLe32(outputLength).update(input).digest()
    v.copyInto(out, 0, 0, 32)
    var written = 32
    while (outputLength - written > Blake2b.MaxDigestSize) {
        v = Blake2b(Blake2b.MaxDigestSize).update(v).digest()
        v.copyInto(out, written, 0, 32)
        written += 32
    }
    Blake2b(outputLength - written).update(v).digest().copyInto(out, written)
    v.wipe()
    return out
}

private fun Blake2b.updateLe32(value: Int): Blake2b {
    val bytes = ByteArray(4)
    writeIntLe(bytes, 0, value)
    return update(bytes)
}

private fun Blake2b.updateLengthPrefixed(value: ByteArray): Blake2b =
    updateLe32(value.size).update(value)

private fun writeIntLe(target: ByteArray, offset: Int, value: Int) {
    for (i in 0 until 4) target[offset + i] = (value ushr (8 * i)).toByte()
}

private fun writeLongLe(target: ByteArray, offset: Int, value: Long) {
    for (i in 0 until 8) target[offset + i] = (value ushr (8 * i)).toByte()
}

private fun readLongLe(source: ByteArray, offset: Int): Long {
    var value = 0L
    for (i in 7 downTo 0) value = (value shl 8) or (source[offset + i].toLong() and 0xff)
    return value
}
