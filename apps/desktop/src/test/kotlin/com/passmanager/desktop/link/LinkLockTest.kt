package com.passmanager.desktop.link

import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.link.LinkSessionModel.LockCause
import com.passmanager.link.LinkSettings
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.net.InetAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** What a lock leaves behind: on the clipboard, and on the screen. */
class LinkLockTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val system = Clipboard("test")
    private val clipboard = SecureClipboard(scope, { system }) { 30 }
    private val model = LinkSessionModel(
        clipboard = clipboard,
        linkSettings = { LinkSettings() },
        displayName = "test-pc",
        addresses = { listOf(InetAddress.getLoopbackAddress()) },
        main = Dispatchers.Unconfined,
    )

    @AfterTest
    fun tearDown() {
        model.close()
        scope.cancel()
    }

    private inline fun <reified S : LinkSessionModel.Screen> await(ready: (S) -> Boolean = { true }): S {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            (model.screen as? S)?.takeIf(ready)?.let { return it }
            Thread.sleep(20)
        }
        fail("the screen never became ${S::class.simpleName}; it is ${model.screen}")
    }

    /** A phone scans the code on the screen and the window asks for its number. */
    private fun scan() {
        val code = await<LinkSessionModel.Screen.Pair> { it.qrText.isNotEmpty() }
        SocketPhone(code.qrText).connect(InetAddress.getLoopbackAddress(), code.port)
        await<LinkSessionModel.Screen.EnterCode>()
    }

    /** The screen a lock leaves, on a window that had a phone and had just copied a password. */
    private fun lockedBy(cause: LockCause): LinkSessionModel.Screen.Ended {
        model.start()
        scan()
        clipboard.copy("hunter2", sensitive = true)
        model.lock(cause)
        return await()
    }

    private fun copied(): Any = system.getData(DataFlavor.stringFlavor)

    @Test
    fun `R-CLIPBOARD-04 a copied password stays when minimising locks`() {
        lockedBy(LockCause.Minimised)
        assertEquals("hunter2", copied())
    }

    @Test
    fun `R-CLIPBOARD-04 a copied password stays when the owner pairs again after minimising`() {
        lockedBy(LockCause.Minimised)
        model.start()
        assertEquals("hunter2", copied())
    }

    @Test
    fun `R-CLIPBOARD-04 a copied password is gone when idling locks`() {
        lockedBy(LockCause.Idle)
        assertEquals("", copied())
    }

    @Test
    fun `R-CLIPBOARD-04 a password copied from the local safe is gone when idling locks and no phone was paired`() {
        model.start()
        clipboard.copy("hunter2", sensitive = true)
        model.lock(LockCause.Idle)
        assertEquals("", copied())
    }

    @Test
    fun `R-CLIPBOARD-02 a copied password is gone when the Lock button is pressed`() {
        lockedBy(LockCause.ByHand)
        assertEquals("", copied())
    }

    @Test
    fun `R-DESKTOP-14 the window knows what locked it when the session ends`() {
        assertEquals(LockCause.Minimised, lockedBy(LockCause.Minimised).lockedBy)
    }

    @Test
    fun `R-DESKTOP-14 a code nobody has scanned can still be scanned after the window locks`() {
        model.start()
        model.lock(LockCause.Idle)
        scan()
    }
}
