package com.passmanager.desktop.safe.data

import com.passmanager.format.VaultSource
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * A backup between being made and saved, or picked and restored. On the disk, because it can be larger than the heap; it
 * is still sealed. Deleted on [close], and nothing is left if the application dies first.
 */
class TransferFile(folder: File) : VaultSource, Closeable {

    private val path = File(folder, "${UUID.randomUUID()}.transfer").toPath()

    private val channel = FileChannel.open(
        path,
        StandardOpenOption.CREATE_NEW,
        StandardOpenOption.READ,
        StandardOpenOption.WRITE,
        StandardOpenOption.DELETE_ON_CLOSE,
    )

    init {
        // The name goes at once, as it does by itself on Linux.
        try {
            Files.deleteIfExists(path)
        } catch (_: IOException) {
            // Not every disk on Windows can do that; there it goes on [close].
        }
    }

    override val size: Int get() = channel.size().toInt()

    override fun read(offset: Int, count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset.toLong() + buffer.position()) < 0) throw EOFException()
        }
        return buffer.array()
    }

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

    /** The disk would not take the file; almost always it is full. */
    class NoRoom(cause: IOException) : IOException(cause)

    private companion object {
        const val PieceSize = 1024 * 1024
    }
}
