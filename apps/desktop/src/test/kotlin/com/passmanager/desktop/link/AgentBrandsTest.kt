package com.passmanager.desktop.link

import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.wire.Item
import java.net.InetAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The agent's logos, over a real session on loopback: the list the phone sends is matched
 * against the bundle the desktop carries, and what the session ends leaves nothing behind.
 */
class AgentBrandsTest {

    private val loopback = InetAddress.getLoopbackAddress()
    private val model = LinkSessionModel(
        clipboard = SecureClipboard(CoroutineScope(Dispatchers.Unconfined)) { 0 },
        linkSettings = { LinkSettings() },
        displayName = "test-pc",
        addresses = { listOf(loopback) },
        main = Dispatchers.Unconfined,
    )

    @AfterTest
    fun tearDown() = model.close()

    /** Pairs a phone and lets it send [items]; returns the phone, still connected. */
    private fun browse(items: List<Item>): SocketPhone {
        model.start()
        awaitUntil { (model.screen as? LinkSessionModel.Screen.Pair)?.qrText?.isNotEmpty() == true }
        val phone = SocketPhone((model.screen as LinkSessionModel.Screen.Pair).qrText)
        phone.connect(loopback, (model.screen as LinkSessionModel.Screen.Pair).port)
        awaitUntil { model.screen is LinkSessionModel.Screen.EnterCode }
        model.enterCode(phone.await<PhoneLink.Output.ShowCode>().code)
        phone.await<PhoneLink.Output.ConfirmSas>()
        phone.act { link, now -> link.confirmSas(now) }
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(items, now) }
        awaitUntil { model.items == items }
        return phone
    }

    private val github = Item("id-1", "Work", "ayse", "https://github.com/login", "login")

    @Test
    fun `R-ICON-07 the agent finds a logo in the bundle it ships for an entry the phone lists`() {
        browse(listOf(github))
        awaitUntil { model.brands.of("id-1") != null }
    }

    @Test
    fun `R-ICON-08 the agent holds no logo once the session ends`() {
        browse(listOf(github))
        awaitUntil { model.brands.of("id-1") != null }
        model.stop()
        assertNull(model.brands.of("id-1"))
    }

    @Test
    fun `R-ICON-08 the agent holds no logo while the phone is away`() {
        val phone = browse(listOf(github))
        awaitUntil { model.brands.of("id-1") != null }
        phone.cut()
        awaitUntil { model.screen is LinkSessionModel.Screen.Suspended }
        assertNull(model.brands.of("id-1"))
    }

    private fun awaitUntil(seconds: Long = 10, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > deadline) throw AssertionError("condition not met within $seconds s")
            Thread.sleep(20)
        }
    }
}
