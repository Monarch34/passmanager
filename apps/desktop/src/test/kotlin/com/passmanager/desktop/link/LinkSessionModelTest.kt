package com.passmanager.desktop.link

import com.passmanager.crypto.Secret
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.link.ui.LinkShell
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.domain.item.SecretText
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The window's side of a link session, over a real socket on loopback (ADR-0010 §1).
 *
 * Outputs are applied on an immediate dispatcher here rather than the AWT thread, so the
 * model's screen changes on the link thread and the test polls for it.
 */
class LinkSessionModelTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val loopback = InetAddress.getLoopbackAddress()
    /** Every server the model opened, oldest first. */
    private val servers = CopyOnWriteArrayList<LinkServer>()

    /** Everything the servers said, each output added once the model has seen it. */
    private val applied = CopyOnWriteArrayList<DesktopLink.Output>()
    private val model = LinkSessionModel(
        clipboard = SecureClipboard(scope) { 30 },
        linkSettings = { LinkSettings() },
        displayName = "test-pc",
        addresses = { listOf(loopback) },
        open = { name, address, settings, onOutputs ->
            LinkServer.open(name, address, settings) { outputs ->
                onOutputs(outputs)
                applied += outputs
            }.also { servers += it }
        },
        main = Dispatchers.Unconfined,
    )

    @AfterTest
    fun tearDown() {
        model.close()
        scope.cancel()
    }

    private inline fun awaitScreen(what: String, seconds: Long = 10, predicate: (LinkSessionModel.Screen) -> Boolean): LinkSessionModel.Screen {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < deadline) {
            val screen = model.screen
            if (predicate(screen)) return screen
            Thread.sleep(20)
        }
        fail("the screen never became $what; it is ${model.screen}")
    }

    private inline fun awaitTrue(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!condition()) if (System.nanoTime() < deadline) Thread.sleep(20) else fail("$what never came")
    }

    private fun accepts(port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(loopback, port), 2_000) }
        true
    } catch (_: IOException) {
        false
    }

    private fun qr(): LinkSessionModel.Screen.Pair =
        awaitScreen("a QR") { it is LinkSessionModel.Screen.Pair && it.qrText.isNotEmpty() } as LinkSessionModel.Screen.Pair

    private fun newQrAfter(old: LinkSessionModel.Screen.Pair): LinkSessionModel.Screen.Pair =
        awaitScreen("a new QR") { it is LinkSessionModel.Screen.Pair && it.qrText.isNotEmpty() && it.qrText != old.qrText }
            as LinkSessionModel.Screen.Pair

    /** A phone that has scanned [pair] and reached the code prompt on both sides. */
    private fun phoneAtCode(pair: LinkSessionModel.Screen.Pair, settings: LinkSettings = LinkSettings()): Pair<SocketPhone, String> {
        val phone = SocketPhone(pair.qrText, settings)
        phone.connect(loopback, pair.port)
        val code = phone.await<PhoneLink.Output.ShowCode>().code
        awaitScreen("the code prompt") { it is LinkSessionModel.Screen.EnterCode }
        return phone to code
    }

    @Test
    fun `R-DESKTOP-04 the desktop stops listening when a paired session ends, and Pair again listens anew`() {
        model.start()
        val pair = qr()
        val (phone, code) = phoneAtCode(pair)
        model.enterCode(code)
        phone.await<PhoneLink.Output.ConfirmSas>()
        phone.act { link, now -> link.confirmSas(now) }
        awaitScreen("the list") { it is LinkSessionModel.Screen.Browsing }

        phone.act { link, now -> link.end(now) }
        awaitScreen("ended") { it is LinkSessionModel.Screen.Ended }
        if (accepts(pair.port)) fail("port ${pair.port} still accepts connections after the session ended")

        model.start()
        val again = newQrAfter(pair)
        if (!accepts(again.port)) fail("Pair again does not listen on port ${again.port}")
    }

    @Test
    fun `R-DESKTOP-04 the phone hears that the session ended when the owner presses Lock`() {
        val (_, phone) = browsing()
        model.lock(LinkSessionModel.LockCause.ByHand)
        assertEquals(PhoneLink.EndReason.DesktopEnded, phone.await<PhoneLink.Output.Ended>().reason)
    }

    @Test
    fun `R-DESKTOP-04 the desktop stops listening when the owner presses Lock`() {
        val (pair, _) = browsing()
        model.lock(LinkSessionModel.LockCause.ByHand)
        awaitScreen("ended") { it is LinkSessionModel.Screen.Ended }
        if (accepts(pair.port)) fail("port ${pair.port} still accepts connections after Lock")
    }

    /** What the phone hears once the owner has pressed [button] here, with nothing left listening on [pair]'s port. */
    private fun pressed(button: String, pair: LinkSessionModel.Screen.Pair, phone: SocketPhone): PhoneLink.EndReason {
        PressedScreen(720, 640) { LinkShell(model) }.use { it.click(button) }
        awaitScreen("ended") { it is LinkSessionModel.Screen.Ended }
        if (accepts(pair.port)) fail("port ${pair.port} still accepts connections after “$button”")
        return phone.await<PhoneLink.Output.Ended>().reason
    }

    @Test
    fun `R-DESKTOP-17 pairing ends on both sides when the owner says here that the numbers don't match`() {
        model.start()
        val pair = qr()
        val (phone, code) = phoneAtCode(pair)
        model.enterCode(code)
        awaitScreen("the check numbers") { it is LinkSessionModel.Screen.ConfirmSas }
        assertEquals(PhoneLink.EndReason.DesktopEnded, pressed("They don't match", pair, phone))
    }

    @Test
    fun `R-DESKTOP-17 pairing ends on both sides when the owner cancels at the code`() {
        model.start()
        val pair = qr()
        val (phone, _) = phoneAtCode(pair)
        assertEquals(PhoneLink.EndReason.DesktopEnded, pressed("Cancel", pair, phone))
    }

    /** A paired session with the list on show, and the phone it is paired with. */
    private fun browsing(settings: LinkSettings = LinkSettings()): Pair<LinkSessionModel.Screen.Pair, SocketPhone> {
        model.start()
        val pair = qr()
        val (phone, code) = phoneAtCode(pair, settings)
        model.enterCode(code)
        phone.await<PhoneLink.Output.ConfirmSas>()
        phone.act { link, now -> link.confirmSas(now) }
        awaitScreen("the list") { it is LinkSessionModel.Screen.Browsing }
        return pair to phone
    }

    /**
     * What the window showed right after [late] came out of a frame that was already queued on
     * the link thread when [leave] ran. The server finishes its queue before it ends the
     * session, so [late] always comes before `Ended`.
     */
    private fun shownAfter(late: DesktopLink.Output, leave: () -> Unit): Pair<String?, List<Item>> {
        val gate = CountDownLatch(1)
        val shown = CompletableFuture<Pair<String?, List<Item>>>()
        servers.last().submit { _, _ ->
            gate.await(10, TimeUnit.SECONDS)
            listOf(late)
        }
        servers.last().submit { _, _ ->
            shown.complete(model.status to model.items)
            emptyList()
        }
        leave()
        gate.countDown()
        return shown.get(10, TimeUnit.SECONDS)
    }

    private fun password() = DesktopLink.Output.Password(1, "id-1", Secret.ofUtf8("hunter2"))

    @Test
    fun `R-DESKTOP-08 a password is not copied when it arrives after the owner locked`() {
        browsing()
        assertEquals(null, shownAfter(password(), model::stop).first)
    }

    @Test
    fun `R-DESKTOP-08 the list stays forgotten when it arrives after the owner locked`() {
        browsing()
        val late = DesktopLink.Output.Items(listOf(Item("id-1", "Work", "ayse", "https://github.com/login", "login")), wholeEntries = true)
        assertEquals(emptyList(), shownAfter(late, model::stop).second)
    }

    @Test
    fun `R-DESKTOP-08 a password is erased when it arrives after the owner locked`() {
        browsing()
        val late = password()
        shownAfter(late, model::stop)
        assertTrue(late.password.isDestroyed)
    }

    @Test
    fun `R-DESKTOP-08 a password is erased when it arrives after the owner closed the window`() {
        browsing()
        val late = password()
        shownAfter(late, model::close)
        assertTrue(late.password.isDestroyed)
    }

    @Test
    fun `R-DESKTOP-04 the window says the session is over when the owner locked`() {
        browsing()
        model.stop()
        awaitScreen("ended") { it is LinkSessionModel.Screen.Ended }
    }

    @Test
    fun `R-DESKTOP-06 a new QR keeps listening when the session before it reports its end late`() {
        model.start()
        val gate = CountDownLatch(1)
        servers.last().submit { _, _ ->
            gate.await(10, TimeUnit.SECONDS)
            emptyList()
        }
        model.start()
        val pair = qr()
        gate.countDown()
        awaitScreen("told of the older session's end") { applied.any { it is DesktopLink.Output.Ended } }
        assertEquals(pair, model.screen)
        if (!accepts(pair.port)) fail("port ${pair.port} stopped listening when the older session ended")
    }

    @Test
    fun `R-DESKTOP-13 the list counts as awaited when the phone has not sent it`() {
        browsing()
        assertEquals(false, model.listed)
    }

    @Test
    fun `R-DESKTOP-13 the list counts as arrived when the phone sent an empty one`() {
        val (_, phone) = browsing()
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(emptyList(), now) }
        awaitTrue("the list") { model.listed }
    }

    /** What the window says once the phone has sent the password of an entry called [title]. */
    private fun saidAfterCopying(title: String, phone: SocketPhone): String? {
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(listOf(Item("id-1", title, "", "", "login")), now) }
        awaitTrue("the list") { model.listed }
        model.copyPassword("id-1")
        val request = phone.await<PhoneLink.Output.ApprovalRequested>()
        phone.act { link, now -> link.approve(request.req, Secret.ofUtf8("hunter2"), now) }
        awaitTrue("an answer") { model.status != null }
        return model.status
    }

    @Test
    fun `R-DESKTOP-26 the window says how long a password can be pasted when the entry's name is long`() {
        val said = saidAfterCopying("W".repeat(200), browsing().second)
        assertEquals("Password copied. Paste it within 30 seconds.", said)
    }

    @Test
    fun `R-DESKTOP-26 the window says how often it can ask when the phone refuses a second password at once`() {
        val (_, phone) = browsing()
        saidAfterCopying("GitHub", phone)
        model.copyPassword("id-1")
        awaitTrue("a refusal") { model.refused }
        assertEquals("Too many requests. The phone takes one every 10 seconds, 20 in a session.", model.status)
    }

    // ── An entry's page ──

    private val github = Item("id-1", "GitHub", "ayse", "https://github.com", "login")
    private val visa = Item("id-2", "Personal Visa", "", "", "card", hasPassword = false)

    /** A session whose list is [github] and [visa], with a phone that may be asked for the list again at once. */
    private fun listed(): SocketPhone {
        val (_, phone) = browsing(LinkSettings(listCooldownMs = 0))
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(listOf(github, visa), now) }
        awaitTrue("the list") { model.listed }
        return phone
    }

    private fun githubFields() = EntryFields(
        listOf(
            EntryFields.Value(EntryField.Username, SecretText.of("ayse")),
            EntryFields.Value(EntryField.Password, SecretText.of("hunter2")),
        ),
        previousPasswords = 0,
        attachments = 2,
    )

    /** The page of [github], with every field on it. */
    private fun fetched(phone: SocketPhone): EntryFields {
        model.open("id-1")
        model.showAll("id-1")
        val request = phone.await<PhoneLink.Output.ApprovalRequested>()
        assertTrue(request.whole)
        phone.act { link, now -> link.approveEntry(request.req, githubFields(), now) }
        awaitTrue("the fields") { model.fetched != null }
        return model.fetched!!.entry
    }

    @Test
    fun `R-DESKTOP-34 the phone is asked nothing when an entry's page is opened`() {
        val phone = listed()
        model.open("id-1")
        // The next thing the phone hears is what is asked after it.
        model.copyPassword("id-1")
        assertEquals(false, phone.await<PhoneLink.Output.ApprovalRequested>().whole)
        assertEquals(Asked("id-1", whole = false), model.awaiting)
    }

    @Test
    fun `R-DESKTOP-35 one yes on the phone brings every field`() {
        val entry = fetched(listed())
        assertEquals(listOf("ayse", "hunter2"), entry.values.map { it.text.reveal { text -> text } })
        assertEquals(2, entry.attachments)
        assertEquals(null, model.awaiting)
    }

    @Test
    fun `R-DESKTOP-35 the password is copied without asking the phone again when its page has it`() {
        val phone = listed()
        fetched(phone)
        model.copyPassword("id-1")
        assertEquals("Password copied. Paste it within 30 seconds.", model.status)
        assertEquals(null, model.awaiting)
    }

    private fun assertForgotten(leave: (SocketPhone) -> Unit) {
        val phone = listed()
        val entry = fetched(phone)
        leave(phone)
        awaitTrue("the fields' end") { model.fetched == null }
        assertTrue(entry.values.all { it.text.isDestroyed })
    }

    @Test
    fun `R-DESKTOP-35 the fields are erased when the owner opens another entry`() = assertForgotten { model.open("id-2") }

    @Test
    fun `R-DESKTOP-35 the fields are erased when the owner leaves the page`() = assertForgotten { model.open(null) }

    @Test
    fun `R-DESKTOP-35 the fields are erased when the window locks`() =
        assertForgotten { model.lock(LinkSessionModel.LockCause.Idle) }

    @Test
    fun `R-DESKTOP-35 the fields are erased when the phone drops off`() = assertForgotten { it.cut() }

    @Test
    fun `R-DESKTOP-35 the fields stay when the list is refreshed`() {
        val phone = listed()
        val entry = fetched(phone)
        model.refresh()
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(listOf(github), now) }
        awaitTrue("the new list") { model.items == listOf(github) }
        assertEquals(entry, model.fetched?.entry)
    }

    private fun entry() = DesktopLink.Output.Entry(1, "id-1", githubFields())

    @Test
    fun `R-DESKTOP-35 fields that arrive after the owner left the page are erased and the window says so`() {
        val phone = listed()
        model.open("id-1")
        model.showAll("id-1")
        val request = phone.await<PhoneLink.Output.ApprovalRequested>()
        model.open("id-2")
        phone.act { link, now -> link.approveEntry(request.req, githubFields(), now) }
        awaitTrue("an answer") { model.awaiting == null }
        assertEquals(null, model.fetched)
        assertEquals("The fields came after you left the entry, so they were forgotten.", model.status)
        awaitTrue("the answer's end") { applied.any { it is DesktopLink.Output.Entry } }
        assertTrue(applied.filterIsInstance<DesktopLink.Output.Entry>().single().entry.values.all { it.text.isDestroyed })
    }

    @Test
    fun `R-DESKTOP-35 fields are erased when they arrive after the owner locked or closed the window`() {
        for (leave in listOf(model::stop, model::close)) {
            browsing()
            model.open("id-1")
            val late = entry()
            shownAfter(late, leave)
            assertTrue(late.entry.values.all { it.text.isDestroyed })
        }
    }

    @Test
    fun `R-DESKTOP-15 the window counts down to the end when the phone drops off`() {
        val (_, phone) = browsing()
        phone.cut()
        val screen = awaitScreen("on hold") { it is LinkSessionModel.Screen.Suspended } as LinkSessionModel.Screen.Suspended
        assertEquals(59, -screen.endsAt.elapsedNow().inWholeSeconds)
    }

    @Test
    fun `R-DESKTOP-06 pairing that stops before the check numbers shows a new QR and says why`() {
        model.start()
        val pair = qr()
        val (phone, _) = phoneAtCode(pair)
        // The phone gives up at the code, as it does when its minute runs out.
        phone.act { link, now -> link.end(now) }

        val again = newQrAfter(pair)
        assertEquals("Your phone stopped pairing. Scan this new code to start again.", model.status)
        if (accepts(pair.port)) fail("the old port ${pair.port} still accepts connections")
        if (!accepts(again.port)) fail("the new QR's port ${again.port} does not listen")
    }

    @Test
    fun `R-DESKTOP-06 pairing that stops at the check numbers does not start again on its own`() {
        model.start()
        val pair = qr()
        val (phone, code) = phoneAtCode(pair)
        model.enterCode(code)
        phone.await<PhoneLink.Output.ConfirmSas>()
        awaitScreen("the check numbers") { it is LinkSessionModel.Screen.ConfirmSas }
        // "They don't match": someone may be in between, so the owner decides what comes next.
        phone.act { link, now -> link.rejectSas(now) }

        awaitScreen("ended") { it is LinkSessionModel.Screen.Ended }
        if (accepts(pair.port)) fail("port ${pair.port} still accepts connections after the session ended")
    }

    @Test
    fun `R-LINK-10 a phone accepts the desktop's QR when the host name holds characters that hide or reorder text`() {
        val hostNames = listOf(
            "home\u202Epc.local",
            "home\u200B\u2066pc",
            "home-pc\uDB40\uDC41",
            "\u202E\u200B",
            "\u00A0",
            "",
            "x".repeat(LinkQr.MaxNameLength - 1) + "\uD83D\uDE80",
        )
        val now = System.currentTimeMillis()
        val refused = hostNames.filter { hostName ->
            val desktop = DesktopLink(LinkSessionModel.machineName(hostName), listOf("192.168.1.20"), port = 48792, now = now)
            LinkQr.parse(desktop.qrText, now / 1000) !is LinkQr.Parsed.Valid
        }
        assertEquals(emptyList(), refused)
    }

    @Test
    fun `R-LINK-10 the desktop calls itself by its host name when every character in it can be shown`() {
        assertEquals("Büro-pc", LinkSessionModel.machineName("Büro-pc.home.arpa"))
    }

    @Test
    fun `R-LINK-10 the desktop calls itself Desktop when no character of its host name can be shown`() {
        assertEquals("Desktop", LinkSessionModel.machineName("\uD83D\uDDA5\uFE0F"))
    }
}
