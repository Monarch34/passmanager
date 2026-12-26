package com.passmanager.format

/** A vault file read a piece at a time: a backup can be larger than memory. At most 2 GiB. */
public interface VaultSource {
    public val size: Int

    /** Exactly [count] bytes, in an array of their own. */
    public fun read(offset: Int, count: Int): ByteArray
}

internal class BytesSource(private val bytes: ByteArray) : VaultSource {
    override val size: Int get() = bytes.size
    override fun read(offset: Int, count: Int): ByteArray = bytes.copyOfRange(offset, offset + count)
}

internal fun VaultSource.has(offset: Int, count: Int): Boolean =
    offset >= 0 && count >= 0 && offset.toLong() + count <= size.toLong()

/** A whole `.pmb` file, still sealed, read only when asked for. */
public class CarriedAttachment internal constructor(
    private val file: VaultSource,
    private val offset: Int,
    private val size: Int,
) {
    public fun read(): ByteArray = file.read(offset, size)

    /** The first [PmBlob.PrefixSize] bytes, or all of a shorter one. */
    public fun readPrefix(): ByteArray = file.read(offset, minOf(size, PmBlob.PrefixSize))
}
