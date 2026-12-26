package com.passmanager.desktop.safe.data

import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What is written where the owner chose, when it can't be finished or the window closes on it. */
class ChosenFilesTest {

    private val folder = Files.createTempDirectory("chosen").toFile()
    private val destination = folder.resolve("PassManager.pmvault")

    @Test
    fun `R-DESKTOP-32 an older backup is left as it was when the disk fills up`() {
        destination.writeText("older")
        val full = ChosenFiles { temporary, _, _ ->
            temporary.writeBytes(ByteArray(1))
            throw IOException("No space left on device")
        }
        assertFailsWith<IOException> { full.write(destination, ByteArray(9)) }
        assertEquals("older", destination.readText())
        assertEquals(listOf(destination.name), folder.list()?.toList())
    }

    @Test
    fun `R-DESKTOP-32 closing waits for a backup when one is being written`() {
        val begun = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val files = ChosenFiles { temporary, destination, content ->
            begun.countDown()
            goOn.await()
            writeAtomically(temporary, destination, content)
        }
        val writing = CompletableFuture.runAsync { files.write(destination, ByteArray(9)) }
        begun.await()
        val closing = CompletableFuture.supplyAsync { files.close(); destination.length() }
        assertFalse(runCatching { closing.get(100, TimeUnit.MILLISECONDS) }.isSuccess, "it closed over the write")
        goOn.countDown()
        assertEquals(9, closing.get(10, TimeUnit.SECONDS))
        writing.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun `R-DESKTOP-32 no backup is begun when the window has closed`() {
        val files = ChosenFiles().also { it.close() }
        assertFailsWith<IOException> { files.write(destination, ByteArray(9)) }
        assertEquals(emptyList(), folder.list()?.toList())
    }

    @Test
    fun `R-DESKTOP-32 a backup saved over a link reaches the file it stands for`() {
        val elsewhere = Files.createTempDirectory("elsewhere").resolve("backup.pmvault")
        Files.writeString(elsewhere, "older")
        Files.createSymbolicLink(destination.toPath(), elsewhere)
        ChosenFiles().write(destination, "newer".toByteArray())
        assertEquals("newer", Files.readString(elsewhere))
        assertTrue(Files.isSymbolicLink(destination.toPath()))
    }

    @Test
    fun `R-DESKTOP-32 a backup is saved when its name is as long as a name can be`() {
        val long = folder.resolve("b".repeat(247) + ".pmvault")
        ChosenFiles().write(long, ByteArray(9))
        assertEquals(9, long.length())
    }
}
