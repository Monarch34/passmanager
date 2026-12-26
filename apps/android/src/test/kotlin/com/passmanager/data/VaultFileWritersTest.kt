package com.passmanager.data

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.passmanager.tools.ScreenRenderer

/** The phone's vault store under two writers; the desktop's has the same test (ADR-0006 P2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class VaultFileWritersTest {

    @Test
    fun `R-VAULT-08 vault file is always one whole version when two writers save at once`() {
        val context = RuntimeEnvironment.getApplication()
        // Two stores on one directory. Neither takes the lock: unique temporary names must
        // hold even when a lock is bypassed.
        val first = AndroidVaultFileStore(context)
        val second = AndroidVaultFileStore(context)
        val a = ByteArray(PayloadSize) { 1 }
        val b = ByteArray(PayloadSize / 2) { 2 }
        first.write(a)

        val failures = Collections.synchronizedList(mutableListOf<String>())
        val start = CountDownLatch(1)
        val writing = AtomicBoolean(true)
        val writers = listOf(first to a, second to b).map { (store, bytes) ->
            thread {
                start.await()
                repeat(Rounds) {
                    try {
                        store.write(bytes)
                    } catch (e: java.io.IOException) {
                        failures += "write failed: $e"
                    } catch (e: IllegalStateException) {
                        failures += "write failed: $e"
                    }
                }
            }
        }
        val reader = thread {
            start.await()
            while (writing.get()) {
                val seen = try {
                    first.read()
                } catch (e: java.io.IOException) {
                    failures += "read failed: $e"
                    continue
                }
                if (!seen.contentEquals(a) && !seen.contentEquals(b)) {
                    failures += "a torn file of ${seen.size} bytes"
                }
            }
        }
        start.countDown()
        writers.forEach { it.join() }
        writing.set(false)
        reader.join()

        assertEquals(emptyList(), failures.take(3), "${failures.size} failures")
    }

    private companion object {
        const val Rounds = 300
        const val PayloadSize = 256 * 1024
    }
}
