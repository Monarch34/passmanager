package com.passmanager.data

import android.content.Context
import com.passmanager.vault.BlobFileStore
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Attachments, one file each, named by a random identifier; everything else about one is inside its seal.
 * Written as the vault is: temporary name, sync, rename, directory sync.
 */
class AndroidBlobFileStore(context: Context) : BlobFileStore {

    private val directory = File(context.filesDir, "blobs").apply { mkdirs() }

    override fun list(): List<String> =
        directory.listFiles()?.filter { it.isFile && isIdentifier(it.name) }?.map { it.name }
            ?: emptyList()

    override fun read(id: String): ByteArray = file(id).readBytes()

    /** Takes no more off the disk than that: a list of attachments is drawn from their prefixes. */
    override fun readPrefix(id: String, maxBytes: Int): ByteArray {
        RandomAccessFile(file(id), "r").use { handle ->
            val length = minOf(maxBytes.toLong(), handle.length()).toInt()
            val buffer = ByteArray(length)
            handle.readFully(buffer)
            return buffer
        }
    }

    override fun write(id: String, bytes: ByteArray) {
        val temporary = File(directory, id + Writing)
        temporary.delete()
        FileOutputStream(temporary).use { stream ->
            stream.write(bytes)
            stream.fd.sync()
        }
        check(temporary.renameTo(file(id))) { "the attachment could not be saved" }
        syncDirectory(directory)
    }

    override fun delete(id: String) {
        file(id).delete()
    }

    override fun sweepUnfinished() {
        directory.listFiles { _, name -> name.endsWith(Writing) }?.forEach { it.delete() }
    }

    /** The identifier may come from a crafted container: `../x` must not leave this directory. */
    private fun file(id: String): File {
        require(isIdentifier(id)) { "an attachment identifier is lower-case hexadecimal" }
        return File(directory, id)
    }

    private fun isIdentifier(name: String) = name.isNotEmpty() && name.all { it in '0'..'9' || it in 'a'..'f' }

    private companion object {
        const val Writing = ".writing"
    }
}
