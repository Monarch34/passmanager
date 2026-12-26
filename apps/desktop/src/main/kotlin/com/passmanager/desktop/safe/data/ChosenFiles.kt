package com.passmanager.desktop.safe.data

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Files written where the owner chose: a backup, a copy of an attachment. Each is there whole or
 * not at all, because half a backup looks like one until the day it is needed.
 */
class ChosenFiles(
    private val replace: (temporary: File, destination: File, content: (OutputStream) -> Unit) -> Unit = ::writeAtomically,
) {

    /** Shared by all that is being written, so none waits for another; [close] waits for them all. */
    private val writing = ReentrantReadWriteLock()
    private var closed = false

    fun write(destination: File, bytes: ByteArray): Unit = write(destination) { it.write(bytes) }

    fun write(destination: File, content: (OutputStream) -> Unit): Unit = seenThrough {
        // Through a link to the file it stands for, which a rename would leave as it was.
        val target = destination.canonicalFile
        val folder = target.parentFile
        // A name nothing else has, so nothing of the owner's is written over on the way.
        val temporary = Files.createTempFile(folder.toPath(), "passmanager", ".writing").toFile()
        try {
            replace(temporary, target, content)
            syncDirectory(folder)
        } finally {
            temporary.delete()
        }
    }

    /** Runs [work] to its end before the process does, or not at all. */
    fun <T> seenThrough(work: () -> T): T = writing.read {
        if (closed) throw IOException("the application is closing")
        work()
    }

    /** Waits for what is [seenThrough], and begins no other: the process is about to end. */
    fun close(): Unit = writing.write { closed = true }
}
