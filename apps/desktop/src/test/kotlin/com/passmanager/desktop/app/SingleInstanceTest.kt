package com.passmanager.desktop.app

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The second launch is the real application, started as its own process on the same data
 * directory. It must leave before it opens a window or anything else: headless, so a window
 * would be an exception rather than a window on the developer's screen.
 */
class SingleInstanceTest {

    private val dir: File = Files.createTempDirectory("passmanager-instance").toFile()
    private val first = assertIs<InstanceClaim.First>(SingleInstance.claim(dir)).instance

    @AfterTest
    fun release() {
        first.close()
        dir.deleteRecursively()
    }

    @Test
    fun `R-DESKTOP-03 second launch exits at once and asks the first to show itself`() {
        assertEquals(0, launchApplication())
        assertTrue(File(dir, "req-show").exists())

        // The first still holds the lock: a third launch leaves the same way.
        assertEquals(0, launchApplication())
    }

    @Test
    fun `R-DESKTOP-03 running instance is asked to show its window by a second launch`() {
        val shown = CountDownLatch(1)
        first.watchShowRequests { shown.countDown() }.use {
            assertEquals(0, launchApplication())

            assertTrue(shown.await(TimeoutSeconds, TimeUnit.SECONDS))
        }
        assertFalse(File(dir, "req-show").exists())
    }

    /** Runs the desktop's own `main` in a fresh JVM and returns its exit code. */
    private fun launchApplication(): Int {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(
            java,
            "-Djava.awt.headless=true",
            "-Dpassmanager.data=${dir.path}",
            // Nothing the launch does may reach the developer's own settings.
            "-Djava.util.prefs.userRoot=${File(dir, "prefs").path}",
            "-cp", System.getProperty("java.class.path"),
            "com.passmanager.desktop.MainKt",
        ).redirectErrorStream(true).redirectOutput(File(dir, "launch.log")).start()
        if (!process.waitFor(TimeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("the second launch was still running after $TimeoutSeconds s: ${File(dir, "launch.log").readText()}")
        }
        return process.exitValue()
    }

    private companion object {
        const val TimeoutSeconds = 30L
    }
}
