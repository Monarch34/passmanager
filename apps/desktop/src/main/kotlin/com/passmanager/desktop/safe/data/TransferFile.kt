package com.passmanager.desktop.safe.data

import com.passmanager.format.VaultSource
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * A backup in between: made and not yet saved, or picked and not yet restored. On the disk,
 * because it can be larger than the heap, and as sealed there as it is anywhere else.
 *
 * It is deleted as it is opened, so it has no name in [folder] and lasts only until [close]: an
 * application that ends first leaves nothing of it behind.
 */
class TransferFile(folder: File) : VaultSource, Closeable {

    private val channel = FileChannel.open(
        File(folder, "${UUID.randomUUID()}.transfer").toPath(),
        StandardOpenOption.CREATE_NEW,
        StandardOpenOption.READ,
        StandardOpenOption.WRITE,
        StandardOpenOption.DELETE_ON_CLOSE,
    )

    override val size: Int get() = channel.size().toInt()

    override fun read(offset: Int, count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset.toLong() + buffer.position()) < 0) throw EOFException()
        }
        return buffer.array()
    }

    /** Adds the first [count] of [bytes] at the end. */
    fun write(bytes: ByteArray, count: Int = bytes.size) {
        val buffer = ByteBuffer.wrap(bytes, 0, count)
        try {
            while (buffer.hasRemaining()) channel.write(buffer)
        } catch (e: IOException) {
            throw NoRoom(e)
        }
    }

    fun copyTo(out: OutputStream) {
        var at = 0
        while (at < size) {
            val piece = read(at, minOf(PieceSize, size - at))
            out.write(piece)
            at += piece.size
        }
    }

    override fun close() = channel.close()

    /** The disk would not take the file: as good as always, it is full. */
    class NoRoom(cause: IOException) : IOException(cause)

    private companion object {
        const val PieceSize = 1024 * 1024
    }
}
