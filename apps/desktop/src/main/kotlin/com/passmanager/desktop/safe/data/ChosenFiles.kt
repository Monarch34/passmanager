package com.passmanager.desktop.safe.data

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Files written where the owner chose. Each is there whole or not at all: half a backup looks like a good one. */
class ChosenFiles(
    private val replace: (temporary: File, destination: File, content: (OutputStream) -> Unit) -> Unit = ::writeAtomically,
) {

    /** Writers share it, so none waits for another; [close] waits for them all. */
    private val writing = ReentrantReadWriteLock()
    private var closed = false

    fun write(destination: File, bytes: ByteArray): Unit = write(destination) { it.write(bytes) }

    fun write(destination: File, content: (OutputStream) -> Unit): Unit = seenThrough {
        // A rename would replace a link, not the file it points to.
        val target = behindLinks(destination)
        val folder = target.parentFile
        // A new name, so that nothing of the owner's is overwritten.
        val temporary = Files.createTempFile(folder.toPath(), "passmanager", ".writing").toFile()
        try {
            replace(temporary, target, content)
            syncDirectory(folder)
        } finally {
            temporary.delete()
        }
    }

    /** On Windows only toRealPath follows a link, and it needs the file to be there. */
    private fun behindLinks(file: File): File = try {
        file.toPath().toRealPath().toFile()
    } catch (_: IOException) {
        file.canonicalFile
    }

    /** Runs [work] to its end before the process does, or not at all. */
    fun <T> seenThrough(work: () -> T): T = writing.read {
        if (closed) throw IOException("the application is closing")
        work()
    }

    /** Waits for running [seenThrough] work and refuses new work. */
    fun close(): Unit = writing.write { closed = true }
}
