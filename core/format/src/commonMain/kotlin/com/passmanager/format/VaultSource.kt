package com.passmanager.format

/**
 * A vault file read a piece at a time: a backup can be larger than the memory there is for it.
 *
 * An `Int` for the size on purpose: two gibibytes is more than a backup may hold.
 */
public interface VaultSource {
    public val size: Int

    /** Exactly [count] bytes from [offset], in an array of their own. */
    public fun read(offset: Int, count: Int): ByteArray
}

/** A file already in memory. */
internal class BytesSource(private val bytes: ByteArray) : VaultSource {
    override val size: Int get() = bytes.size
    override fun read(offset: Int, count: Int): ByteArray = bytes.copyOfRange(offset, offset + count)
}

/** [ByteArray.has], for a source. */
internal fun VaultSource.has(offset: Int, count: Int): Boolean =
    offset >= 0 && count >= 0 && offset.toLong() + count <= size.toLong()

/** An attachment as a backup carries it: a whole `.pmb` file, still sealed, read when it is asked for. */
public class CarriedAttachment internal constructor(
    private val file: VaultSource,
    private val offset: Int,
    private val size: Int,
) {
    public fun read(): ByteArray = file.read(offset, size)

    /** Its first [PmBlob.PrefixSize] bytes, or all of a shorter one. */
    public fun readPrefix(): ByteArray = file.read(offset, minOf(size, PmBlob.PrefixSize))
}
