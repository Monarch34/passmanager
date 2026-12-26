package com.passmanager.desktop.safe.data

import com.passmanager.vault.BlobFileStore
import java.io.File
import java.io.RandomAccessFile

/** Attachments, one file each, named by random id. Written as the vault is: whole to a temporary name, then renamed. */
class JvmBlobFileStore(dataDirectory: File) : BlobFileStore {

    private val directory = File(dataDirectory.absoluteFile, "blobs")

    override fun list(): List<String> =
        directory.listFiles()
            ?.filter { it.isFile && isIdentifier(it.name) }
            ?.map { it.name }
            ?: emptyList()

    override fun read(id: String): ByteArray = file(id).readBytes()

    /** Must not read the whole file: listing an entry's attachments calls this for each one. */
    override fun readPrefix(id: String, maxBytes: Int): ByteArray {
        RandomAccessFile(file(id), "r").use { handle ->
            val length = minOf(maxBytes.toLong(), handle.length()).toInt()
            val buffer = ByteArray(length)
            handle.readFully(buffer)
            return buffer
        }
    }

    override fun write(id: String, bytes: ByteArray) {
        val destination = file(id)
        directory.mkdirs()
        writeAtomically(File(directory, id + Writing), destination, bytes)
        syncDirectory(directory)
    }

    override fun delete(id: String) {
        file(id).delete()
    }

    override fun sweepUnfinished() {
        directory.listFiles { _, name -> name.endsWith(Writing) }?.forEach { it.delete() }
    }

    /** The id can come from a crafted file: `../vault.pmvault` would escape this directory. */
    private fun file(id: String): File {
        require(isIdentifier(id)) { "an attachment identifier is lower-case hexadecimal" }
        return File(directory, id)
    }

    private fun isIdentifier(name: String) = name.isNotEmpty() && name.all { it in '0'..'9' || it in 'a'..'f' }

    private companion object {
        const val Writing = ".writing"
    }
}
