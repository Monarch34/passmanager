package com.passmanager.autofill

import android.os.Looper
import com.passmanager.domain.item.SecretText
import com.passmanager.tools.ScreenRenderer
import java.time.Duration
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

/** What becomes of a typed password that waits for the vault to be unlocked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class PendingSaveTest {

    private fun typed() = Typed("example.com", "ayse", SecretText.of("plum-orbit-candle"), old = SecretText.of("hunter2"))

    private fun Typed.erased() = listOf(password.isDestroyed, old.isDestroyed)

    private fun wait(time: Duration) = shadowOf(Looper.getMainLooper()).idleFor(time)

    @Test
    fun `R-AUTOFILL-10 what was typed can be taken once`() {
        val typed = typed()
        val token = PendingSave.hold(typed)

        assertSame(typed, PendingSave.take(token))
        assertNull(PendingSave.take(token))
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is not given for another token`() {
        val token = PendingSave.hold(typed())

        assertNull(PendingSave.take("$token "))
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is erased after two minutes`() {
        val typed = typed()
        val token = PendingSave.hold(typed)
        wait(Duration.ofSeconds(119))
        assertEquals(listOf(false, false), typed.erased())

        wait(Duration.ofSeconds(2))

        assertEquals(listOf(true, true), typed.erased())
        assertNull(PendingSave.take(token))
    }

    @Test
    fun `R-AUTOFILL-10 what was taken is the taker's when two minutes have passed`() {
        val typed = typed()
        PendingSave.take(PendingSave.hold(typed))

        wait(Duration.ofMinutes(3))

        assertEquals(listOf(false, false), typed.erased())
    }

    @Test
    fun `R-AUTOFILL-10 a newer password erases the one that was waiting`() {
        val first = typed()
        val second = typed()
        val old = PendingSave.hold(first)

        val token = PendingSave.hold(second)

        assertEquals(listOf(true, true), first.erased())
        assertNull(PendingSave.take(old))
        assertSame(second, PendingSave.take(token))
    }

    @Test
    fun `R-AUTOFILL-10 a newer password has two minutes of its own`() {
        PendingSave.hold(typed())
        wait(Duration.ofSeconds(90))
        val second = typed()
        PendingSave.hold(second)

        wait(Duration.ofSeconds(90))

        assertFalse(second.password.isDestroyed)
    }
}
