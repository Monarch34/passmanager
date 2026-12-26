package com.passmanager.pairing

import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkCatalog
import com.passmanager.link.LinkSettings
import com.passmanager.link.noise.Sas
import com.passmanager.link.wire.EntryField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Against the real desktop machine, over loopback. */
class PairingModelTest {

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private val github = item(ItemPayload.Login("GitHub", username = "ayse", address = "https://github.com", password = SecretText.of("hunter2")))
    private val bank = item(ItemPayload.Bank("Demo Bank", password = SecretText.of("1234-abcd")))
    private val note = item(ItemPayload.Note("Wi-Fi", notes = SecretText.of("not for the desktop")))

    /** The entry whose attachments are counted only when a test calls [counted]. */
    private var slow: VaultItem? = null
    @Volatile
    private var counted: ((Int) -> Unit)? = null

    @Volatile
    private var uses = 0

    private val vault = ArrayList(listOf(github, note, bank))
    private var desktop = SocketDesktop()
    private var hurried = LinkSettings()
    private val model by lazy { PairingModel(
        vault = { vault.toList() },
        dialer = { desktop.dialler() },
        scope = CoroutineScope(Dispatchers.Unconfined),
        clock = ::elapsedMillis,
        countAttachments = { item, found -> if (item === slow) counted = found else found(if (item === note) 2 else 0) },
        onUse = { uses++ },
        settings = hurried,
    ) }

    @AfterTest
    fun releaseEverything() {
        model.disconnect()
        desktop.close()
    }

    private inline fun <reified T : PairingModel.Screen> awaitScreen(seconds: Long = 10): T {
        awaitUntil(seconds) { model.screen is T }
        return model.screen as T
    }

    private fun awaitUntil(seconds: Long = 10, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("condition not met within $seconds s; the screen is ${model.screen::class.simpleName}")
            Thread.sleep(20)
        }
    }

    private fun pair() {
        model.open()
        assertIs<PairingModel.Screen.Scanning>(model.screen)
        assertTrue(model.scanned(desktop.qrText), "a desktop's QR stops the scanner")
        assertTrue(model.isLive)

        val code = awaitScreen<PairingModel.Screen.ShowCode>().code
        desktop.await<DesktopLink.Output.EnterCode>()
        desktop.act { link, now -> link.enterCode(code, now) }

        val shown = desktop.await<DesktopLink.Output.ShowSas>().sas
        val asked = awaitScreen<PairingModel.Screen.ConfirmSas>()
        assertEquals(Sas.display(shown), asked.sas, "both screens show the same number, the same way")
        assertEquals("test-pc", asked.desktop)

        model.confirmSas()
        awaitScreen<PairingModel.Screen.Active>()
        desktop.await<DesktopLink.Output.SessionReady>()
    }

    @Test
    fun `a text that is not a desktop code leaves the scanner scanning and says why`() {
        model.open()
        assertFalse(model.scanned("https://example.com/"))
        assertNotNull(assertIs<PairingModel.Screen.Scanning>(model.screen).hint)
        assertFalse(model.isLive)
    }

    @Test
    fun `an expired code is explained rather than dialled`() {
        val late = PairingModel(
            vault = { vault.toList() },
            dialer = { fail("an expired code must not be dialled") },
            scope = CoroutineScope(Dispatchers.Unconfined),
            timeOfDay = { System.currentTimeMillis() + 3_600_000 },
        )
        late.open()
        assertFalse(late.scanned(desktop.qrText))
        assertTrue(assertIs<PairingModel.Screen.Scanning>(late.screen).hint!!.contains("expired"))
    }

    @Test
    fun `R-LINK-18 the desktop is shown the name of every entry`() {
        pair()
        val listed = desktop.await<DesktopLink.Output.Items>().items
        assertEquals(LinkCatalog.entries(vault), listed)
        assertEquals(listOf("GitHub", "Wi-Fi", "Demo Bank"), listed.map { it.title })
    }

    @Test
    fun `an approval names the entry from this vault and sends its password on a tap`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()

        desktop.act { link, now -> link.requestPassword(github.id.value, now) }
        awaitUntil { model.approval != null }
        val approval = model.approval!!
        assertEquals("GitHub", approval.title)
        assertEquals("ayse", approval.subtitle)
        assertEquals("test-pc", approval.desktop)
        assertEquals(assertIs<PairingModel.Screen.Active>(model.screen).sas, approval.sas)

        model.approve()
        assertNull(model.approval)
        val arrived = desktop.await<DesktopLink.Output.Password>()
        assertEquals("hunter2", arrived.password.toByteArray().decodeToString())
        assertEquals(1, model.sent)
        assertEquals("hunter2", github.payload.let { (it as ItemPayload.Login).password.reveal { text -> text } }, "the vault's own copy is untouched")
    }

    @Test
    fun `R-FLOW-44 the steps of pairing and a request are use, and a list the computer asks for is not`() {
        pair()
        assertEquals(2, uses, "the scan and the code typed at the computer")
        desktop.await<DesktopLink.Output.Items>()
        assertEquals(2, uses)

        model.sendWithoutAsking(true)
        desktop.act { link, now -> link.requestPassword(bank.id.value, now) }
        desktop.await<DesktopLink.Output.Password>()
        assertEquals(3, uses)
    }

    @Test
    fun `R-FLOW-44 a computer that goes on asking without an answer does not keep the phone in use`() {
        hurried = LinkSettings(approvalTimeoutMs = 100, passwordCooldownMs = 0)
        pair()
        desktop.await<DesktopLink.Output.Items>()
        fun ask() {
            desktop.act { link, now -> link.requestPassword(github.id.value, now) }
            awaitUntil { model.approval != null }
        }
        ask()
        assertEquals(3, uses)
        awaitUntil { model.approval == null }
        desktop.await<DesktopLink.Output.Denied>()

        ask()
        assertEquals(3, uses, "the one before was not answered")
        awaitUntil { model.approval == null }
        desktop.await<DesktopLink.Output.Denied>()
        model.sendWithoutAsking(true)
        desktop.act { link, now -> link.requestPassword(bank.id.value, now) }
        desktop.await<DesktopLink.Output.Password>()
        assertEquals(3, uses, "what is sent by itself is no answer of the owner's")
        model.sendWithoutAsking(false)
        ask()
        model.ownerIsHere()
        model.deny()
        desktop.await<DesktopLink.Output.Denied>()
        ask()
        assertEquals(4, uses)
    }

    @Test
    fun `R-FLOW-44 a request the phone refuses by itself is not use`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        vault.remove(github)
        desktop.act { link, now -> link.requestPassword(github.id.value, now) }
        desktop.await<DesktopLink.Output.Denied>()
        assertEquals(2, uses)
    }

    @Test
    fun `sending without asking skips the sheet for this session only`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        assertFalse(model.sendsWithoutAsking, "it is off when a session starts")

        model.sendWithoutAsking(true)
        desktop.act { link, now -> link.requestPassword(bank.id.value, now) }
        val arrived = desktop.await<DesktopLink.Output.Password>()
        assertEquals("1234-abcd", arrived.password.toByteArray().decodeToString())
        assertNull(model.approval, "nobody was asked")
        assertEquals(1, model.sent)
        assertEquals("Demo Bank", model.lastSent, "but what went is on the screen")

        model.disconnect()
        assertFalse(model.sendsWithoutAsking, "and it does not outlive the session")
        model.sendWithoutAsking(true)
        assertFalse(model.sendsWithoutAsking, "nor can it be armed with no session to arm it for")
    }

    @Test
    fun `R-LINK-18 a whole entry is asked about by name and field and one tap sends all of it`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()

        desktop.act { link, now -> link.requestEntry(github.id.value, now) }
        awaitUntil { model.approval != null }
        val whole = assertNotNull(model.approval!!.whole)
        assertEquals("GitHub", model.approval!!.title)
        assertEquals(ItemCategory.LOGIN, whole.category)
        assertEquals(listOf(EntryField.Username, EntryField.Password, EntryField.Address), whole.fields)

        model.approve()
        assertNull(model.approval)
        val arrived = desktop.await<DesktopLink.Output.Entry>().entry
        assertEquals(listOf("ayse", "hunter2", "https://github.com"), arrived.values.map { it.text.revealed() })
        assertEquals(1, model.sent)
        assertEquals("GitHub", model.lastSent)
        assertEquals("hunter2", (github.payload as ItemPayload.Login).password.revealed(), "the vault's own copy is untouched")
    }

    @Test
    fun `R-LINK-20 a whole entry is asked about while passwords are sent without asking`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        model.sendWithoutAsking(true)

        desktop.act { link, now -> link.requestEntry(note.id.value, now) }
        awaitUntil { model.approval != null }
        assertEquals(0, model.sent)
        model.approve()
        assertEquals(2, desktop.await<DesktopLink.Output.Entry>().entry.attachments, "what stays here is said")
    }

    @Test
    fun `R-LINK-18 the question waits until it is known how many attachments stay`() {
        slow = github
        pair()
        desktop.await<DesktopLink.Output.Items>()
        desktop.act { link, now -> link.requestEntry(github.id.value, now) }
        awaitUntil { counted != null }
        assertNull(model.approval)

        counted!!(3)
        model.approve()
        assertEquals(3, desktop.await<DesktopLink.Output.Entry>().entry.attachments)
    }

    @Test
    fun `R-LINK-18 a late count of attachments asks nothing in the next session`() {
        fun countFor(item: VaultItem): (Int) -> Unit {
            slow = item
            counted = null
            pair()
            desktop.await<DesktopLink.Output.Items>()
            desktop.act { link, now -> link.requestEntry(item.id.value, now) }
            awaitUntil { counted != null }
            return counted!!
        }
        val late = countFor(github)
        model.disconnect()
        late(3)
        assertNull(model.approval)

        desktop.close()
        desktop = SocketDesktop()
        // Its first request has the number of the one before.
        val current = countFor(bank)
        late(3)
        assertNull(model.approval)
        current(0)
        assertEquals("Demo Bank", model.approval!!.title)
    }

    @Test
    fun `R-LINK-18 an entry too large to send is refused without asking and is not counted as sent`() {
        val huge = item(ItemPayload.Note("Huge", notes = SecretText.of("x".repeat(1024 * 1024))))
        vault += huge
        pair()
        desktop.await<DesktopLink.Output.Items>()
        desktop.act { link, now -> link.requestEntry(huge.id.value, now) }
        assertEquals("too_large", desktop.await<DesktopLink.Output.Denied>().code)
        assertNull(model.approval)
        assertEquals(0, model.sent)
    }

    @Test
    fun `a denial reaches the desktop and nothing is counted as sent`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        desktop.act { link, now -> link.requestPassword(bank.id.value, now) }
        awaitUntil { model.approval != null }

        model.deny()
        assertEquals("user", desktop.await<DesktopLink.Output.Denied>().code)
        assertEquals(0, model.sent)
    }

    @Test
    fun `an entry deleted or without its password since it was listed is refused without asking anyone`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        vault.remove(github)
        vault[vault.indexOf(bank)] = bank.copy(payload = ItemPayload.Bank("Demo Bank"))

        for (gone in listOf(github, bank)) {
            desktop.act { link, now -> link.requestPassword(gone.id.value, now) }
            assertEquals("user", desktop.await<DesktopLink.Output.Denied>().code)
            assertNull(model.approval)
        }
    }

    @Test
    fun `locking tells the desktop to forget and leaves nothing on screen`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        desktop.act { link, now -> link.requestPassword(github.id.value, now) }
        awaitUntil { model.approval != null }

        model.vaultLocked()
        assertEquals(PairingModel.Screen.Off, model.screen)
        assertNull(model.approval, "a sheet must not survive the vault it would read from")
        assertFalse(model.isLive)

        val deadline = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = desktop.outputs.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (output is DesktopLink.Output.Ended) {
                assertEquals(DesktopLink.EndReason.Locked, output.reason)
                return
            }
        }
        fail("the desktop was never told")
    }

    @Test
    fun `R-LINK-17 leaving the application tells the desktop to forget before the vault locks`() {
        pair()
        desktop.await<DesktopLink.Output.Items>()
        model.leaving()
        assertEquals(DesktopLink.EndReason.Locked, desktop.await<DesktopLink.Output.Ended>().reason)
        assertFalse(model.isLive)
        assertEquals(PairingModel.LeftTheApp, assertIs<PairingModel.Screen.Ended>(model.screen).message)

        model.vaultLocked()
        assertIs<PairingModel.Screen.Off>(model.screen)
    }

    @Test
    fun `R-LINK-17 a permission question over the scanner leaves it scanning`() {
        model.open()
        model.leaving()
        assertIs<PairingModel.Screen.Scanning>(model.screen)
    }

    @Test
    fun `the desktop going away ends the session with a sentence`() {
        pair()
        desktop.close()
        val ended = awaitScreen<PairingModel.Screen.Ended>()
        assertTrue(ended.message.isNotEmpty())
        assertTrue(ended.connected)
        assertFalse(model.isLive)
    }

    @Test
    fun `an unreachable desktop is explained`() {
        desktop.refusing = true
        model.open()
        assertTrue(model.scanned(desktop.qrText))
        val ended = awaitScreen<PairingModel.Screen.Ended>()
        assertTrue(ended.message.contains("Wi-Fi"))
        assertFalse(ended.connected, "a session that never began is said to have ended")
        assertFalse(model.isLive)
    }

    @Test
    fun `R-LINK-09 the phone names the VPN when a VPN keeps pairing from connecting`() {
        assertEquals(
            "A VPN on this phone is blocking the connection to the computer. Turn the VPN off while you use " +
                "the computer, or exclude PassManager in the VPN's own app. Then scan again.",
            messageAfter(Dialled.Failed.Vpn),
        )
    }

    @Test
    fun `R-LINK-09 the phone names Android's setting when only the VPN's traffic may leave it`() {
        assertEquals(
            "Android is set to block every connection on this phone that doesn't go through the VPN. In Android's " +
                "VPN settings, turn off \"Block connections without VPN\" while you use the computer. Then scan again.",
            messageAfter(Dialled.Failed.OnlyThroughVpn),
        )
    }

    private fun messageAfter(failed: Dialled.Failed): String {
        val unreaching = PairingModel(
            vault = { vault.toList() },
            dialer = { { failed } },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        unreaching.open()
        assertTrue(unreaching.scanned(desktop.qrText))
        awaitUntil { unreaching.screen is PairingModel.Screen.Ended }
        return assertIs<PairingModel.Screen.Ended>(unreaching.screen).message
    }

    @Test
    fun `R-LINK-10 the phone says what to do when a computer's name is refused`() {
        model.open()
        val disguised = desktop.qrText.replace("test-pc", "test\\u202Epc")
        assertFalse(model.scanned(disguised))
        assertEquals(
            "That computer's name can't be shown safely. Update PassManager on the computer or rename the " +
                "computer, then scan its new code.",
            assertIs<PairingModel.Screen.Scanning>(model.screen).hint,
        )
    }

    @Test
    fun `saying the numbers differ drops the connection`() {
        model.open()
        assertTrue(model.scanned(desktop.qrText))
        val code = awaitScreen<PairingModel.Screen.ShowCode>().code
        desktop.await<DesktopLink.Output.EnterCode>()
        desktop.act { link, now -> link.enterCode(code, now) }
        awaitScreen<PairingModel.Screen.ConfirmSas>()

        model.rejectSas()
        awaitScreen<PairingModel.Screen.Ended>()
        assertFalse(model.isLive)
    }
}
