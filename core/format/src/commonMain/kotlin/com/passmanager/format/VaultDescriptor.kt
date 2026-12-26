package com.passmanager.format

import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.key.VaultKeys

/**
 * The 31 bytes at the front of a vault, and verbatim the body's associated data:
 * `magic[4] || container u8 || schema u16 || minSchema u16 || iterations u8 || parallelism u8 ||
 * memoryKib u32 || salt[16]`, big-endian.
 *
 * Anyone can edit them and they are parsed before any tag is checked, so [parse] bounds the
 * derivation's cost: [Argon2Parameters] alone would let a file ask for gigabytes.
 */
public class VaultDescriptor internal constructor(
    /** The framing and crypto rules. A reader refuses one it does not know. */
    public val container: Int,
    /** What the body means. Only reported; [minSchema] is what decides. */
    public val schema: Int,
    /**
     * The lowest reader allowed to open this file. A field that older readers may ignore leaves it
     * alone; one they must not ignore raises it.
     */
    public val minSchema: Int,
    public val kdf: Argon2Parameters,
    public val salt: ByteArray,
) {

    /** This descriptor, declaring body schema [schema] at least. */
    internal fun writtenAtLeastAs(schema: Int): VaultDescriptor =
        if (this.schema >= schema) this
        else VaultDescriptor(container, schema, minSchema, kdf, salt)

    public fun encode(): ByteArray {
        val out = ByteArray(Size)
        Magic.copyInto(out)
        out.putU8(4, container)
        out.putU16(5, schema)
        out.putU16(7, minSchema)
        out.putU8(9, kdf.iterations)
        out.putU8(10, kdf.parallelism)
        out.putU32(11, kdf.memoryKib.toLong())
        salt.copyInto(out, 15)
        return out
    }

    public companion object {
        /** Never changes, in any version. */
        public val Magic: ByteArray = byteArrayOf('P'.code.toByte(), 'M'.code.toByte(), 'V'.code.toByte(), '2'.code.toByte())

        public const val Size: Int = 31

        public const val Container: Int = 1

        /** The schema this code writes, and the highest it understands. 2 added `generation`. */
        public const val Schema: Int = 2

        /** Still 1: a schema-1 reader keeps `generation` as an unknown member and re-saves it intact. */
        public const val MinSchema: Int = 1

        // The floor stops a file whose cost is a fiction; the ceiling, one that exhausts memory.
        public const val MinMemoryKib: Int = 8_192
        public const val MaxMemoryKib: Int = 262_144
        public const val MinIterations: Int = 1
        public const val MaxIterations: Int = 16
        public const val MinParallelism: Int = 1

        /** Headroom: every vault written here uses one lane. */
        public const val MaxParallelism: Int = 8

        /** Derives nothing: a key can only be derived from a descriptor that passed these bounds. */
        internal fun parse(bytes: ByteArray): DescriptorParse {
            // Magic before length: a short foreign file is not a damaged vault.
            if (!bytes.has(0, Magic.size)) return DescriptorParse.NotAVault
            for (i in Magic.indices) {
                if (bytes[i] != Magic[i]) return DescriptorParse.NotAVault
            }
            if (!bytes.has(0, Size)) {
                return DescriptorParse.Damaged("file is shorter than a descriptor", bytes.size)
            }

            val container = bytes.u8(4)
            val schema = bytes.u16(5)
            val minSchema = bytes.u16(7)
            // First: under an unknown container the other fields may mean something else.
            if (container != Container || minSchema > Schema) {
                return DescriptorParse.Unsupported(container, schema, minSchema)
            }

            val iterations = bytes.u8(9)
            val parallelism = bytes.u8(10)
            val memoryKib = bytes.u32(11)

            if (iterations !in MinIterations..MaxIterations) {
                return DescriptorParse.Damaged("iterations $iterations is outside $MinIterations..$MaxIterations", 9)
            }
            if (parallelism !in MinParallelism..MaxParallelism) {
                return DescriptorParse.Damaged("parallelism $parallelism is outside $MinParallelism..$MaxParallelism", 10)
            }
            if (memoryKib < MinMemoryKib || memoryKib > MaxMemoryKib) {
                return DescriptorParse.Damaged("memory $memoryKib KiB is outside $MinMemoryKib..$MaxMemoryKib", 11)
            }

            return DescriptorParse.Parsed(
                VaultDescriptor(
                    container = container,
                    schema = schema,
                    minSchema = minSchema,
                    kdf = Argon2Parameters(
                        memoryKib = memoryKib.toInt(),
                        iterations = iterations,
                        parallelism = parallelism,
                    ),
                    salt = bytes.copyOfRange(15, 15 + VaultKeys.SaltSize),
                )
            )
        }
    }
}

internal sealed interface DescriptorParse {
    data class Parsed(val descriptor: VaultDescriptor) : DescriptorParse
    data class Unsupported(val container: Int, val schema: Int, val minSchema: Int) : DescriptorParse
    data class Damaged(val what: String, val offset: Int) : DescriptorParse
    data object NotAVault : DescriptorParse
}
