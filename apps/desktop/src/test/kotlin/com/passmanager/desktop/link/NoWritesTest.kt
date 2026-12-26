package com.passmanager.desktop.link

import com.passmanager.crypto.Secret
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.domain.item.SecretText
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import java.net.InetAddress
import java.nio.file.Files
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Invariant I1 of ADR-0001, observed rather than asserted: a whole session — pairing, the
 * list, a password onto the clipboard, a whole entry on its page, lock — runs through the
 * same [LinkSessionModel] the window uses, with a data directory and a preferences node
 * watched throughout. Neither gains a byte.
 *
 * The property holds by construction (nothing on the agent path has a file or a preferences
 * API), and this test is what turns "by construction" into something CI checks after every
 * change: a future cache, log line or "remember the last phone" feature fails here.
 */
class NoWritesTest {

    @Test
    fun `R-DESKTOP-01 a full session writes nothing to disk or preferences`() {
        val dataDirectory = Files.createTempDirectory("passmanager-agent").toFile()
        val node = Preferences.userRoot().node("com.passmanager.desktop.no-writes-" + System.nanoTime())
        val prefs = DesktopPreferences(node)
        System.setProperty("passmanager.data", dataDirectory.path)

        val clipboard = SecureClipboard(CoroutineScope(Dispatchers.Unconfined)) { prefs.clipboardClearSeconds }
        val model = LinkSessionModel(
            clipboard = clipboard,
            linkSettings = { LinkSettings() },
            displayName = "test-pc",
            addresses = { listOf(InetAddress.getLoopbackAddress()) },
            main = Dispatchers.Unconfined,
        )
        val items = listOf(Item("id-1", "GitHub", "ayse", "https://github.com", "login"))

        try {
            model.start()
            val pair = awaitScreen<LinkSessionModel.Screen.Pair>(model) { it.qrText.isNotEmpty() }
            val phone = SocketPhone(pair.qrText, LinkSettings(passwordCooldownMs = 0))
            phone.connect(InetAddress.getLoopbackAddress(), pair.port)

            awaitScreen<LinkSessionModel.Screen.EnterCode>(model)
            val code = phone.await<PhoneLink.Output.ShowCode>().code
            model.enterCode(code)
            awaitScreen<LinkSessionModel.Screen.ConfirmSas>(model)
            phone.await<PhoneLink.Output.ConfirmSas>()
            phone.act { link, now -> link.confirmSas(now) }
            awaitScreen<LinkSessionModel.Screen.Browsing>(model)
            phone.await<PhoneLink.Output.ListRequested>()
            phone.act { link, now -> link.provideItems(items, now) }
            awaitUntil { model.items == items }

            model.copyPassword("id-1")
            val approval = phone.await<PhoneLink.Output.ApprovalRequested>()
            phone.act { link, now -> link.approve(approval.req, Secret.of("hunter2".encodeToByteArray()), now) }
            awaitUntil { model.awaiting == null && model.status?.startsWith("Password copied") == true }

            model.open("id-1")
            model.showAll("id-1")
            val whole = phone.await<PhoneLink.Output.ApprovalRequested>()
            val fields = listOf(EntryFields.Value(EntryField.Password, SecretText.of("hunter2")))
            phone.act { link, now -> link.approveEntry(whole.req, EntryFields(fields, 0, 0), now) }
            awaitUntil { model.fetched != null }

            model.stop()
            awaitScreen<LinkSessionModel.Screen.Ended>(model)
        } finally {
            model.close()
            System.clearProperty("passmanager.data")
        }

        assertTrue(model.items.isEmpty(), "the list is gone after lock")
        assertEquals(emptyList(), dataDirectory.list()!!.toList(), "nothing was written under the data directory")
        assertEquals(emptyList(), node.keys().toList(), "nothing was written to preferences")
        node.removeNode()
    }

    private inline fun <reified T : LinkSessionModel.Screen> awaitScreen(model: LinkSessionModel, crossinline accept: (T) -> Boolean = { true }): T {
        awaitUntil { (model.screen as? T)?.let(accept) == true }
        return model.screen as T
    }

    private fun awaitUntil(seconds: Long = 10, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > deadline) throw AssertionError("condition not met within $seconds s")
            Thread.sleep(20)
        }
    }
}
