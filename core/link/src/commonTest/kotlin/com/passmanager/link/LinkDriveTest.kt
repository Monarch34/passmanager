package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.link.noise.NkHandshake
import com.passmanager.link.noise.TransportKeys
import com.passmanager.link.qr.Base64Url
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.Capability
import com.passmanager.link.wire.Decoded
import com.passmanager.link.wire.DeniedCode
import com.passmanager.link.wire.ErrorCode
import com.passmanager.link.wire.FrameReader
import com.passmanager.link.wire.Framing
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.LinkMsg
import com.passmanager.link.wire.Payload
import com.passmanager.link.wire.PayloadCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LinkDriveTest {

    private val items = listOf(
        Item("id-github", "GitHub", "ayse", "https://github.com", "login"),
        Item("id-visa", "Personal Visa", "", "", "card"),
        Item("id-bank", "Demo Bank", "", "", "bank"),
    )

    @Test
    fun `pairing runs the sequence diagram`() {
        val h = LinkHarness()
        h.connect()

        assertEquals(1, h.desktopSaid<DesktopLink.Output.EnterCode>().size)
        val shown = h.phoneSaid<PhoneLink.Output.ShowCode>().single()
        assertEquals(6, shown.code.length)
        assertEquals(DesktopLink.Phase.AwaitingCode, h.desktop.phase)

        // A wrong code costs an attempt; the right one gives the same SAS on both screens.
        h.desktop(h.desktop.enterCode(if (shown.code == "000000") "000001" else "000000", h.now))
        assertEquals(2, h.desktopSaid<DesktopLink.Output.VerifyFailed>().single().attemptsLeft)
        h.desktop(h.desktop.enterCode(shown.code, h.now))
        val desktopSas = h.desktopSaid<DesktopLink.Output.ShowSas>().single().sas
        val phoneSas = h.phoneSaid<PhoneLink.Output.ConfirmSas>().single()
        assertEquals(desktopSas, phoneSas.sas)
        assertEquals("home-pc", phoneSas.desktopName)
        assertIs<DesktopLink.Phase.AwaitingConfirm>(h.desktop.phase)

        h.phone(h.phone.confirmSas(h.now))
        assertEquals(1, h.desktopSaid<DesktopLink.Output.SessionReady>().size)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.SessionReady>().size)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.ListRequested>().size)
        h.phone(h.phone.provideItems(items, h.now))
        assertEquals(items, h.desktopSaid<DesktopLink.Output.Items>().single().items)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        assertEquals(PhoneLink.Phase.Ready, h.phone.phase)
    }

    @Test
    fun `a password is approved on the phone and arrives as a secret`() {
        val h = LinkHarness().pair(items)
        h.clear()

        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val approval = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        assertEquals("id-github", approval.itemId)
        assertEquals("home-pc", approval.desktopName)
        assertEquals(6, approval.sas.length)

        // Refused locally; the phone never hears of it.
        assertEquals("busy", assertIs<DesktopLink.Output.Refused>(h.desktop.requestPassword("id-visa", h.now).single()).reason)

        h.phone(h.phone.approve(approval.req, Secret.of("hunter2".encodeToByteArray()), h.now))
        val password = h.desktopSaid<DesktopLink.Output.Password>().single()
        assertEquals(approval.req, password.req)
        assertEquals("id-github", password.itemId)
        assertEquals("hunter2", password.password.toByteArray().decodeToString())
    }

    @Test
    fun `a denied or timed-out request is denied and scope is enforced on both ends`() {
        val h = LinkHarness().pair(items)
        h.clear()

        h.desktop(h.desktop.requestPassword("id-visa", h.now))
        val first = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        h.phone(h.phone.deny(first.req, h.now))
        assertEquals(DeniedCode.User, h.desktopSaid<DesktopLink.Output.Denied>().single().code)

        // Refused by the desktop, before the phone is asked.
        assertEquals("not_listed", assertIs<DesktopLink.Output.Refused>(h.desktop.requestPassword("id-nope", h.now).single()).reason)

        // The cooldown is the phone's rule.
        h.clear()
        h.tick(h.settings.passwordCooldownMs + 1)
        h.desktop(h.desktop.requestPassword("id-bank", h.now))
        val second = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        h.phone(h.phone.approve(second.req, Secret.of("x".encodeToByteArray()), h.now))
        h.clear()
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        assertEquals(DeniedCode.RateLimited, h.desktopSaid<DesktopLink.Output.Denied>().single().code)
        assertTrue(h.phoneSaid<PhoneLink.Output.ApprovalRequested>().isEmpty())

        h.clear()
        h.tick(h.settings.passwordCooldownMs + 1)
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val unanswered = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        h.tick(h.settings.approvalTimeoutMs + 1)
        assertEquals(DeniedCode.Timeout, h.desktopSaid<DesktopLink.Output.Denied>().single().code)
        // The approval sheet comes down, once.
        assertEquals(unanswered.req, h.phoneSaid<PhoneLink.Output.ApprovalWithdrawn>().single().req)
        assertTrue(h.phone.approve(unanswered.req, Secret.of("late".encodeToByteArray()), h.now).isEmpty())
    }

    @Test
    fun `a request in flight is withdrawn when the connection or the session goes away`() {
        val h = LinkHarness().pair(items)
        h.clear()
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val asked = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        h.cut()
        assertEquals(asked.req, h.phoneSaid<PhoneLink.Output.ApprovalWithdrawn>().single().req)

        val second = LinkHarness().pair(items)
        second.clear()
        second.desktop(second.desktop.requestPassword("id-github", second.now))
        val pending = second.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        second.phone(second.phone.locked(second.now))
        assertEquals(pending.req, second.phoneSaid<PhoneLink.Output.ApprovalWithdrawn>().single().req)
    }

    @Test
    fun `heartbeats keep the session and a silent phone suspends it`() {
        val h = LinkHarness().pair(items)
        h.clear()
        repeat(6) {
            h.tick(h.settings.heartbeatMs)
            assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        }

        // Only the phone's side goes quiet: Android cuts a sleeping phone's network before it can say it locked.
        val quiet = LinkHarness().pair(items)
        quiet.clear()
        val wentSilent = quiet.now
        fun desktopAt(at: Long) {
            quiet.now = at
            quiet.desktopOut += quiet.desktop.tick(at)
        }
        desktopAt(wentSilent + quiet.settings.heartbeatMs)
        desktopAt(wentSilent + quiet.settings.heartbeatMs + quiet.settings.pongTimeoutMs - 1)
        assertEquals(DesktopLink.Phase.Ready, quiet.desktop.phase, "a ping is given its full time to be answered")
        desktopAt(wentSilent + quiet.settings.heartbeatMs + quiet.settings.pongTimeoutMs)
        assertEquals(DesktopLink.Phase.Suspended, quiet.desktop.phase)
        assertEquals(1, quiet.desktopSaid<DesktopLink.Output.Suspended>().size)
    }

    @Test
    fun `R-DESKTOP-05 the desktop forgets a silent phone's list within fifteen seconds`() {
        val quiet = LinkHarness().pair(items)
        quiet.clear()
        val wentSilent = quiet.now
        var at = wentSilent
        while (quiet.desktop.phase == DesktopLink.Phase.Ready && at - wentSilent <= 60_000) {
            at += 1_000
            quiet.desktopOut += quiet.desktop.tick(at)
        }
        assertEquals(DesktopLink.Phase.Suspended, quiet.desktop.phase)
        assertTrue(at - wentSilent <= 15_000, "the list was still held ${at - wentSilent} ms after the phone went silent")
    }

    /** The phone at `Ready` with a desktop that said [heartbeatSec], then nothing for [silentMs]. */
    private fun afterSilence(heartbeatSec: Int, silentMs: Long): PhoneLink.Phase {
        val desktop = HandDesktop()
        desktop.reachReady(heartbeatSec = heartbeatSec)
        desktop.phone.tick(desktop.now + silentMs)
        return desktop.phone.phase
    }

    @Test
    fun `R-LINK-22 the phone gives up a silent connection after five of the pings the desktop said it sends`() {
        assertEquals(PhoneLink.Phase.Ready, afterSilence(heartbeatSec = 10, silentMs = 50_000))
        assertEquals(PhoneLink.Phase.Suspended, afterSilence(heartbeatSec = 10, silentMs = 50_001))
        // A slower desktop keeps its session.
        assertEquals(PhoneLink.Phase.Ready, afterSilence(heartbeatSec = 60, silentMs = 300_000))
        assertEquals(PhoneLink.Phase.Suspended, afterSilence(heartbeatSec = 60, silentMs = 300_001))
    }

    @Test
    fun `R-LINK-22 what the desktop says about its pings is taken only within bounds`() {
        for (hasty in listOf(Int.MIN_VALUE, 0, 1)) {
            assertEquals(PhoneLink.Phase.Ready, afterSilence(hasty, silentMs = 50_000), "$hasty")
        }
        assertEquals(PhoneLink.Phase.Suspended, afterSilence(Int.MAX_VALUE, silentMs = 600_001))
    }

    @Test
    fun `R-LINK-22 a silent connection is closed and its question withdrawn while the session can be resumed`() {
        val h = LinkHarness().pair(items)
        h.tick(1_000)
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        h.clear()
        val silent = h.phone.tick(h.now + 50_001)
        assertEquals(
            listOf(PhoneLink.Output.Close, PhoneLink.Output.Suspended),
            silent.filter { it !is PhoneLink.Output.ApprovalWithdrawn },
        )
        assertEquals(1, silent.count { it is PhoneLink.Output.ApprovalWithdrawn })

        h.phone(silent)
        h.now += 50_001
        h.connect()
        assertEquals(1, h.phoneSaid<PhoneLink.Output.Resumed>().size)
    }

    @Test
    fun `R-LINK-22 a computer that has not noticed the loss yet takes back the phone and nobody else`() {
        val h = LinkHarness().pair(items)
        h.clear()
        // As when the computer slept: it is at Ready, with the old connection.
        h.phone.tick(h.now + 50_001)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        val stranger = Peer(h.desktop, h.parsed, id = 88, now = h.now)
        val reply = stranger.send(LinkMsg.Hello(resume = Base64Url.encode(ByteArray(32))))
        assertEquals(listOf<LinkMsg>(LinkMsg.Bye("busy")), stranger.opened(reply))
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)

        val old = h.connectionId
        h.connect()

        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.Resumed>().size)
        assertTrue(h.desktopSaid<DesktopLink.Output.Close>().any { it.connectionId == old })
        h.phone(h.phone.provideItems(items, h.now))
        assertEquals(items, h.desktopSaid<DesktopLink.Output.Items>().single().items)
    }

    @Test
    fun `R-LINK-22 a computer that slept past its own limits does not take the phone back`() {
        for (cut in listOf(false, true)) {
            val h = LinkHarness(LinkSettings(idleMs = 60_000)).pair(items)
            h.clear()
            if (cut) h.cut() else h.phone.tick(h.now + 50_001)
            h.now += 60_000
            h.connect()
            assertEquals(DesktopLink.EndReason.Idle, h.desktopSaid<DesktopLink.Output.Ended>().single().reason)
            assertEquals(PhoneLink.EndReason.DesktopEnded, h.phoneSaid<PhoneLink.Output.Ended>().single().reason)
            assertTrue(h.phoneSaid<PhoneLink.Output.ListRequested>().isEmpty())
        }
    }

    @Test
    fun `R-LINK-22 a redial that the computer does not answer is tried again until the time for it is over`() {
        for (unanswered in listOf(true, false)) {
            val h = LinkHarness().pair(items)
            h.clear()
            h.cut()
            h.phone.reconnect(h.now)
            h.now += 7_001
            val failed = if (unanswered) h.phone.tick(h.now) else h.phone.disconnected(h.now)
            assertEquals(PhoneLink.Phase.Suspended, h.phone.phase)
            assertTrue(PhoneLink.Output.Suspended in failed, "this is what dials again")
            assertEquals(unanswered, PhoneLink.Output.Close in failed)

            h.connect()
            assertEquals(1, h.phoneSaid<PhoneLink.Output.Resumed>().size)
        }

        val h = LinkHarness().pair(items)
        h.cut()
        h.phone.reconnect(h.now + 59_000)
        h.phone.tick(h.now + 59_000 + 7_001)
        val end = h.phone.tick(h.now + 59_000 + 7_002)
        assertEquals(PhoneLink.EndReason.Lost, end.filterIsInstance<PhoneLink.Output.Ended>().single().reason)
    }

    @Test
    fun `a dropped connection resumes without the code and re-lists`() {
        val h = LinkHarness().pair(items)
        h.clear()
        h.cut()
        assertEquals(DesktopLink.Phase.Suspended, h.desktop.phase)
        assertEquals(PhoneLink.Phase.Suspended, h.phone.phase)

        h.tick(1_000)
        h.connect()
        assertTrue(h.phoneSaid<PhoneLink.Output.ShowCode>().isEmpty(), "no code on resume")
        assertEquals(1, h.desktopSaid<DesktopLink.Output.Resumed>().size)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.Resumed>().size)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.ListRequested>().size)
        h.phone(h.phone.provideItems(items, h.now))
        assertEquals(items, h.desktopSaid<DesktopLink.Output.Items>().single().items)

        h.clear()
        h.cut()
        h.tick(h.settings.resumeWindowMs + 1)
        assertIs<DesktopLink.Phase.Ended>(h.desktop.phase)
        assertIs<PhoneLink.Phase.Ended>(h.phone.phase)
    }

    @Test
    fun `idle and absolute timeouts end the session and tell the phone`() {
        val h = LinkHarness().pair(items)
        h.clear()
        h.tick(h.settings.idleMs)
        assertEquals(DesktopLink.EndReason.Idle, assertIs<DesktopLink.Phase.Ended>(h.desktop.phase).reason)
        assertEquals(PhoneLink.EndReason.DesktopEnded, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `locking the phone clears the desktop`() {
        val h = LinkHarness().pair(items)
        h.clear()
        h.phone(h.phone.locked(h.now))
        assertEquals(DesktopLink.EndReason.Locked, assertIs<DesktopLink.Phase.Ended>(h.desktop.phase).reason)
        assertEquals("not_ready", assertIs<DesktopLink.Output.Refused>(h.desktop.requestPassword("id-github", h.now).single()).reason)
    }

    @Test
    fun `rejecting the SAS ends the session`() {
        val h = LinkHarness()
        h.connect()
        val code = h.phoneSaid<PhoneLink.Output.ShowCode>().single().code
        h.desktop(h.desktop.enterCode(code, h.now))
        h.phone(h.phone.rejectSas(h.now))
        assertEquals(DesktopLink.EndReason.PhoneEnded, assertIs<DesktopLink.Phase.Ended>(h.desktop.phase).reason)
        assertEquals(PhoneLink.EndReason.SasMismatch, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `three wrong codes end the session`() {
        val h = LinkHarness()
        h.connect()
        val code = h.phoneSaid<PhoneLink.Output.ShowCode>().single().code
        val wrong = if (code == "111111") "222222" else "111111"
        repeat(3) { h.desktop(h.desktop.enterCode(wrong, h.now)) }
        assertEquals(listOf(2, 1, 0), h.desktopSaid<DesktopLink.Output.VerifyFailed>().map { it.attemptsLeft })
        assertIs<DesktopLink.Phase.Ended>(h.desktop.phase)
        assertEquals(PhoneLink.EndReason.VerifyFailed, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `an expired code is refused by the phone`() {
        val h = LinkHarness()
        h.connect()
        val code = h.phoneSaid<PhoneLink.Output.ShowCode>().single().code
        h.tick(h.settings.codeValidityMs + 1)
        assertEquals(PhoneLink.EndReason.CodeExpired, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
        assertTrue(h.desktop.enterCode(code, h.now).single() is DesktopLink.Output.Refused)
    }

    @Test
    fun `a second phone during a live session is turned away without disturbing it`() {
        val h = LinkHarness().pair(items)
        h.clear()
        val intruder = PhoneLink(h.parsed.qr, h.parsed.text, h.settings, h.now)
        val id = 99
        var desktopOut = h.desktop.accept(id, h.now)
        var phoneOut = intruder.start(h.now)
        repeat(6) {
            val toDesktop = phoneOut.filterIsInstance<PhoneLink.Output.Send>()
            desktopOut = toDesktop.flatMap { h.desktop.receive(id, it.bytes, h.now) }
            val toPhone = desktopOut.filterIsInstance<DesktopLink.Output.Send>().filter { it.connectionId == id }
            phoneOut = toPhone.flatMap { intruder.receive(it.bytes, h.now) }
        }
        assertIs<PhoneLink.Phase.Ended>(intruder.phase)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        assertEquals(PhoneLink.Phase.Ready, h.phone.phase)
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        assertEquals(1, h.phoneSaid<PhoneLink.Output.ApprovalRequested>().size)
    }

    @Test
    fun `a replayed first message and garbage frames are dropped`() {
        val h = LinkHarness()
        val probe = PhoneLink(h.parsed.qr, h.parsed.text, h.settings, h.now)
        val message1 = (probe.start(h.now).single() as PhoneLink.Output.Send).bytes

        h.desktop(h.desktop.accept(7, h.now))
        h.desktop(h.desktop.receive(7, message1, h.now))
        // A replay on another connection is answered (fresh ephemeral), but nothing authenticates.
        h.desktop(h.desktop.accept(8, h.now))
        h.desktop(h.desktop.receive(8, message1, h.now))
        assertEquals(DesktopLink.Phase.ShowingQr, h.desktop.phase)

        h.desktop(h.desktop.accept(9, h.now))
        h.desktop(h.desktop.receive(9, byteArrayOf(0, 1, 2), h.now))
        assertTrue(h.desktopSaid<DesktopLink.Output.Close>().any { it.connectionId == 9 })
        assertEquals(DesktopLink.Phase.ShowingQr, h.desktop.phase)

        h.clear()
        h.pair(items)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
    }

    @Test
    fun `an altered transport frame ends the session on the receiving side`() {
        val h = LinkHarness().pair(items)
        h.clear()
        val frame = (h.desktop.requestList(h.now).single() as DesktopLink.Output.Send).bytes
        frame[frame.size - 1] = (frame[frame.size - 1].toInt() xor 1).toByte()
        h.phone(h.phone.receive(frame, h.now))
        assertEquals(PhoneLink.EndReason.Protocol, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `R-LINK-07 a frame the desktop cannot open suspends the session and the phone resumes it`() {
        val h = LinkHarness().pair(items)
        h.clear()
        // Not sealed under the session's keys.
        h.desktop(h.desktop.receive(h.connectionId, Framing.encode(ByteArray(40)), h.now))
        assertEquals(DesktopLink.Phase.Suspended, h.desktop.phase)
        assertEquals(1, h.desktopSaid<DesktopLink.Output.Suspended>().size)
        assertEquals(PhoneLink.Phase.Suspended, h.phone.phase)

        h.tick(1_000)
        h.connect()
        assertEquals(1, h.desktopSaid<DesktopLink.Output.Resumed>().size)
        assertEquals(1, h.phoneSaid<PhoneLink.Output.Resumed>().size)
    }

    @Test
    fun `R-LINK-05 a paired phone's malformed message is answered and ends the session`() {
        val phone = HandPhone()
        phone.pair()
        assertEquals(DesktopLink.Phase.Ready, phone.desktop.phase)

        // Sealed under the session's keys, so it is the phone's. A resume would bring the same message back.
        val answer = phone.send(byteArrayOf(1) + "{".encodeToByteArray())
        assertEquals(listOf<LinkMsg>(LinkMsg.Error(ErrorCode.Malformed)), phone.opened)
        assertEquals(DesktopLink.EndReason.Protocol, assertIs<DesktopLink.Phase.Ended>(phone.desktop.phase).reason)
        assertTrue(answer.none { it is DesktopLink.Output.Suspended })
    }

    @Test
    fun `R-LINK-05 a second Hello from the paired phone is answered and ends the session`() {
        val phone = HandPhone()
        phone.pair()
        // The phone ends on the error, so the desktop must not wait for a resume.
        val answer = phone.send(LinkMsg.Hello())
        assertEquals(listOf<LinkMsg>(LinkMsg.Error(ErrorCode.Unexpected)), phone.opened)
        assertEquals(DesktopLink.EndReason.Protocol, assertIs<DesktopLink.Phase.Ended>(phone.desktop.phase).reason)
        assertTrue(answer.none { it is DesktopLink.Output.Suspended })
    }

    @Test
    fun `R-LINK-05 a desktop's malformed message is answered and ends the session`() {
        val desktop = HandDesktop()
        desktop.send(byteArrayOf(1) + "{".encodeToByteArray())
        assertEquals(listOf<LinkMsg>(LinkMsg.Error(ErrorCode.Malformed)), desktop.opened)
        assertEquals(PhoneLink.EndReason.Protocol, assertIs<PhoneLink.Phase.Ended>(desktop.phone.phase).reason)
    }

    @Test
    fun `R-LINK-19 a phone that never said it sends whole entries is not asked for one`() {
        val phone = HandPhone()
        phone.pair()
        val answer = phone.send(LinkMsg.ItemPage(seq = 0, last = true, items = items))
        assertTrue(!answer.filterIsInstance<DesktopLink.Output.Items>().single().wholeEntries)
        val refused = phone.desktop.requestEntry("id-github", phone.now).single()
        assertEquals("not_supported", assertIs<DesktopLink.Output.Refused>(refused).reason)
    }

    @Test
    fun `R-LINK-19 a desktop that never said it takes whole entries is sent only the ones with a password`() {
        val desktop = HandDesktop()
        desktop.reachReady(pageBytes = 32_768)
        val listed = desktop.listed(items + Item("id-note", "Wi-Fi", category = "note", hasPassword = false))
        assertEquals(items, listed.flatMap { it.second.items })
    }

    @Test
    fun `R-LINK-05 a phone that sends an entry nobody asked for or not as announced ends the session`() {
        val part = PayloadCodec.encodeEntryPart(1, ByteArray(8), 0, 8)
        val cases = listOf<Pair<Boolean, List<ByteArray>>>(
            false to listOf(PayloadCodec.encode(LinkMsg.EntryComing(1, bytes = 8))),
            true to listOf(part),
            true to listOf(PayloadCodec.encode(LinkMsg.EntryComing(1, bytes = PayloadCodec.MaxEntryBytes + 1))),
            true to listOf(PayloadCodec.encode(LinkMsg.EntryComing(1, bytes = -1))),
            true to listOf(PayloadCodec.encode(LinkMsg.EntryComing(1, bytes = 7)), part),
            // As long as announced, but eight zero bytes are no fields.
            true to listOf(PayloadCodec.encode(LinkMsg.EntryComing(1, bytes = 8)), part),
        )
        cases.forEachIndexed { n, (asked, frames) ->
            val phone = HandPhone()
            phone.pair(caps = listOf(Capability.WholeEntry))
            phone.send(LinkMsg.ItemPage(seq = 0, last = true, items = items))
            if (asked) phone.ask { requestEntry("id-github", phone.now) }
            frames.forEach { phone.send(it) }
            assertEquals(DesktopLink.Phase.Ended(DesktopLink.EndReason.Protocol), phone.desktop.phase, "case $n")
        }
    }

    @Test
    fun `R-DESKTOP-07 the desktop shows the name the phone sends when it is fit to show`() {
        val h = LinkHarness(phoneName = "Galaxy A57").connect()
        assertEquals(listOf("Galaxy A57"), h.desktopSaid<DesktopLink.Output.PhoneNamed>().map { it.name })
    }

    @Test
    fun `R-DESKTOP-07 pairing goes on without a name when the phone's name is unfit to show`() {
        // A right-to-left override, invisible tag characters, a private-use one, too long, blank, a selector alone.
        val unfit = listOf(
            "Galaxy\u202E75A",
            "Galaxy\uDB40\uDC41\uDB40\uDC42 A57",
            "Galaxy\uE000",
            "x".repeat(DesktopLink.MaxPhoneNameLength + 1),
            "  ",
            "\uFE0F",
        )
        val shown = unfit.filter { name ->
            val h = LinkHarness(phoneName = name).connect()
            h.desktopSaid<DesktopLink.Output.PhoneNamed>().isNotEmpty() || h.desktop.phase != DesktopLink.Phase.AwaitingCode
        }
        assertEquals(emptyList(), shown)
    }

    @Test
    fun `R-DESKTOP-07 a phone name is not shown when a character in it is drawn as nothing`() {
        val blank = listOf('\u034F', '\u115F', '\u1160', '\u2800', '\u3164', '\uFFA0')
        assertEquals(emptyList(), blank.mapNotNull { DesktopLink.phoneName("Galaxy$it A57") })
    }

    @Test
    fun `R-DESKTOP-07 a phone name is shown when it is ordinary Korean`() {
        assertEquals("서재 폰", DesktopLink.phoneName("서재 폰"))
    }

    @Test
    fun `R-DESKTOP-07 a phone name is shown without the spaces around it when it has them`() {
        assertEquals("Ada's phone", DesktopLink.phoneName("  Ada's phone "))
    }

    @Test
    fun `R-LINK-08 a list of long entries reaches the desktop in pages it accepts`() {
        val longUrl = "https://example.com/" + "a".repeat(500)
        // Each control character is six bytes as JSON.
        val escaped = "\u0001".repeat(Item.MaxUrlLength)
        val lists = listOf(
            List(250) { Item("id-$it", "Entry $it", "user$it", longUrl, "login") },
            List(100) { Item("id-$it", "Entry $it", "", escaped, "login") },
        )
        for (entries in lists) {
            val h = LinkHarness().pair(entries)
            assertEquals(entries, h.desktopSaid<DesktopLink.Output.Items>().single().items)
            assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
            val largest = h.phoneSaid<PhoneLink.Output.Send>().maxOf { it.bytes.size }
            // Header, kind byte, page, AEAD tag.
            assertTrue(largest <= Framing.HeaderSize + 1 + LinkMsg.HelloAck(verify = true).pageBytes + 16, "a frame of $largest bytes")
        }
    }

    /** A phone run by hand: sends any plaintext under the session's keys. The desktop's messages are in [opened]. */
    private class HandPhone(var now: Long = 1_800_000_000_000L) {
        val desktop = DesktopLink("home-pc", listOf("192.168.1.20"), 48792, now = now)
        val opened = ArrayList<LinkMsg>()
        private val keys: TransportKeys

        init {
            val qr = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(desktop.qrText, now / 1000))
            val initiator = NkHandshake.initiator(qr.qr.staticKey(), ("pmlink/2" + qr.text).encodeToByteArray())
            desktop.accept(1, now)
            val reply = desktop.receive(1, Framing.encode(assertNotNull(initiator.writeMessage(ByteArray(0)))), now)
            val frame = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(reply.filterIsInstance<DesktopLink.Output.Send>().single().bytes))
            assertNotNull(initiator.readMessage(frame.frames.single())).destroy()
            keys = initiator.split()
            initiator.destroy()
        }

        fun pair(caps: List<String> = emptyList()) {
            send(LinkMsg.Hello(caps = caps))
            observe(desktop.enterCode("123456", now))
            send(LinkMsg.VerifyResult(ok = true, attemptsLeft = 2))
            send(LinkMsg.Confirmed)
            opened.clear()
        }

        fun ask(action: DesktopLink.() -> List<DesktopLink.Output>) = observe(desktop.action())

        fun send(message: LinkMsg): List<DesktopLink.Output> = send(PayloadCodec.encode(message))

        fun send(plaintext: ByteArray): List<DesktopLink.Output> =
            observe(desktop.receive(1, Framing.encode(keys.encrypt(plaintext)), now))

        private fun observe(outputs: List<DesktopLink.Output>): List<DesktopLink.Output> {
            for (send in outputs.filterIsInstance<DesktopLink.Output.Send>()) {
                val frames = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(send.bytes)).frames
                for (frame in frames) {
                    val decoded = assertNotNull(keys.decrypt(frame)).use { PayloadCodec.decode(it) }
                    opened += assertIs<Payload.Message>(assertIs<Decoded.Ok>(decoded).payload).message
                }
            }
            return outputs
        }
    }

    /** A desktop run by hand against the real phone: sends any plaintext under the session's keys. The phone's messages are in [opened]. */
    private class HandDesktop(val now: Long = 1_800_000_000_000L) {
        val phone: PhoneLink
        val opened = ArrayList<LinkMsg>()
        private val keys: TransportKeys

        init {
            val static = X25519.generatePrivateKey()
            val qrText = LinkQr(
                ips = listOf("192.168.1.20"),
                port = 48792,
                spk = Base64Url.encode(X25519.publicKey(static)),
                name = "home-pc",
                exp = now / 1000 + 300,
            ).encode()
            val qr = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(qrText, now / 1000))
            phone = PhoneLink(qr.qr, qr.text, LinkSettings(), now)
            val responder = NkHandshake.responder(static, ("pmlink/2" + qr.text).encodeToByteArray())
            val first = phone.start(now).filterIsInstance<PhoneLink.Output.Send>().single().bytes
            val frame = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(first)).frames.single()
            assertNotNull(responder.readMessage(frame)).destroy()
            val reply = Framing.encode(assertNotNull(responder.writeMessage(ByteArray(0))))
            keys = responder.split()
            responder.destroy()
            static.destroy()
            observe(phone.receive(reply, now))
            opened.clear()
        }

        fun send(plaintext: ByteArray): List<PhoneLink.Output> =
            observe(phone.receive(Framing.encode(keys.encrypt(plaintext)), now))

        /** Takes the phone to [PhoneLink.Phase.Ready] with these in the HelloAck. */
        fun reachReady(pageBytes: Int = 32_768, heartbeatSec: Int = 10) {
            val shown = send(PayloadCodec.encode(LinkMsg.HelloAck(verify = true, heartbeatSec, pageBytes)))
            val code = shown.filterIsInstance<PhoneLink.Output.ShowCode>().single().code
            send(PayloadCodec.encode(LinkMsg.Verify(code)))
            // Opened too, so that this side's receive counter keeps step with the phone's.
            observe(phone.confirmSas(now))
            send(PayloadCodec.encode(LinkMsg.SessionReady(resume = "resume-token-xyz", idleSec = 600)))
            opened.clear()
        }

        /** The pages for [items], each as the size of its JSON body and its message. */
        fun listed(items: List<Item>): List<Pair<Int, LinkMsg.ItemPage>> =
            phone.provideItems(items, now).filterIsInstance<PhoneLink.Output.Send>().map { send ->
                val frame = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(send.bytes)).frames.single()
                val plaintext = assertNotNull(keys.decrypt(frame))
                val body = plaintext.size - 1
                val decoded = PayloadCodec.decode(plaintext)
                plaintext.destroy()
                body to assertIs<LinkMsg.ItemPage>(assertIs<Payload.Message>(assertIs<Decoded.Ok>(decoded).payload).message)
            }

        private fun observe(outputs: List<PhoneLink.Output>): List<PhoneLink.Output> {
            for (send in outputs.filterIsInstance<PhoneLink.Output.Send>()) {
                val frames = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(send.bytes)).frames
                for (frame in frames) {
                    val decoded = assertNotNull(keys.decrypt(frame)).use { PayloadCodec.decode(it) }
                    opened += assertIs<Payload.Message>(assertIs<Decoded.Ok>(decoded).payload).message
                }
            }
            return outputs
        }
    }

    /** True when the desktop answered a phone's first message on connection [id]: the handshake completed. */
    private fun completeHandshake(h: LinkHarness, id: Int): Boolean {
        val probe = PhoneLink(h.parsed.qr, h.parsed.text, h.settings, h.now)
        val message1 = (probe.start(h.now).single() as PhoneLink.Output.Send).bytes
        h.desktop(h.desktop.accept(id, h.now))
        val answer = h.desktop.receive(id, message1, h.now)
        h.desktop(answer)
        h.desktop(h.desktop.disconnected(id, h.now))
        return answer.any { it is DesktopLink.Output.Send && it.connectionId == id }
    }

    @Test
    fun `R-LINK-21 the QR names the time of day although the session counts on another clock`() {
        var timeOfDay = 1_700_000_000_000
        val settings = LinkSettings()
        val desktop = DesktopLink("home-pc", listOf("192.168.1.20"), 48792, settings, now = 5_000) { timeOfDay }
        fun expiry() = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(desktop.qrText, timeOfDay / 1000)).qr.exp
        assertEquals((timeOfDay + settings.qrLifetimeMs) / 1000, expiry())

        // An hour off either way, the phone would refuse the code on the screen.
        for (correction in listOf(-60 * 60_000, 60 * 60_000)) {
            timeOfDay += correction
            assertIs<DesktopLink.Output.ShowQr>(desktop.tick(6_000).single())
            assertEquals((timeOfDay + settings.qrLifetimeMs) / 1000, expiry())
        }
        // The small steps a clock is kept right with change nothing.
        timeOfDay += 2_000
        assertTrue(desktop.tick(7_000).isEmpty())
    }

    @Test
    fun `R-LINK-06 the QR rotates on expiry and after too many completed handshakes`() {
        val h = LinkHarness()
        val first = h.desktop.qrText
        // Begun under the old QR, whose key the rotation destroys: closed with it.
        h.tick(h.settings.qrLifetimeMs - 1_000)
        h.desktop(h.desktop.accept(99, h.now))
        h.tick(1_000)
        assertTrue(1_000 < h.settings.handshakeDeadlineMs, "99 is still within its own deadline")
        assertNotEquals(first, h.desktop.qrText)
        assertEquals(1, h.desktopSaid<DesktopLink.Output.ShowQr>().size)
        assertTrue(h.desktopSaid<DesktopLink.Output.Close>().any { it.connectionId == 99 })

        // A fresh harness: the probes scan the QR parsed at the start, which the first one has rotated away.
        val g = LinkHarness()
        val second = g.desktop.qrText
        repeat(g.settings.maxHandshakesPerQr - 1) { assertTrue(completeHandshake(g, 100 + it), "handshake $it") }
        assertEquals(second, g.desktop.qrText, "one completed handshake short of the budget")
        assertTrue(completeHandshake(g, 200))
        assertNotEquals(second, g.desktop.qrText, "the budget's last completed handshake rotates the QR")
        assertEquals(1, g.desktopSaid<DesktopLink.Output.ShowQr>().size)
    }

    @Test
    fun `R-LINK-06 connections that never complete a handshake do not change the QR`() {
        val h = LinkHarness()
        val qr = h.desktop.qrText
        var next = 100
        // Four times the budget, failing as a stranger can: silence, garbage, a first message for another key.
        val stranger = LinkHarness()
        val wrongKey = (PhoneLink(stranger.parsed.qr, stranger.parsed.text, stranger.settings, stranger.now)
            .start(stranger.now).single() as PhoneLink.Output.Send).bytes
        repeat(h.settings.maxHandshakesPerQr * 4) { round ->
            val id = next++
            h.desktop(h.desktop.accept(id, h.now))
            when (round % 3) {
                0 -> Unit
                1 -> h.desktop(h.desktop.receive(id, byteArrayOf(0, 1, 2, 3), h.now))
                else -> h.desktop(h.desktop.receive(id, wrongKey, h.now))
            }
            h.desktop(h.desktop.disconnected(id, h.now))
        }
        assertEquals(qr, h.desktop.qrText)
        assertTrue(h.desktopSaid<DesktopLink.Output.ShowQr>().isEmpty())

        h.clear()
        h.pair(items)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
    }

    @Test
    fun `pending connections are bounded and expire`() {
        val h = LinkHarness()
        val opened = (1..h.settings.maxPendingConnections).map { h.desktop.accept(it, h.now) }
        assertTrue(opened.all { it.isEmpty() })
        assertIs<DesktopLink.Output.Close>(h.desktop.accept(50, h.now).single())
        h.tick(h.settings.handshakeDeadlineMs + 1)
        assertEquals(h.settings.maxPendingConnections, h.desktopSaid<DesktopLink.Output.Close>().size)
    }

    @Test
    fun `frames are sized as the ADR promises`() {
        val h = LinkHarness()
        h.desktop(h.desktop.accept(1, h.now))
        val message1 = (h.phone.start(h.now).single() as PhoneLink.Output.Send).bytes
        assertEquals(Framing.HeaderSize + 48, message1.size)
        assertTrue(h.desktop.qrText.length < 200, "QR is ${h.desktop.qrText.length} chars")
    }

    @Test
    fun `R-DESKTOP-07 pairing goes on without a name when the name holds a control or line or format or unassigned or non-BMP character`() {
        // A control character, a line break, a line separator, a zero-width space, an unassigned code point, an emoji.
        val unfit = listOf(
            "Galaxy\u0007A57",
            "Galaxy\nA57",
            "Galaxy\u2028A57",
            "Galaxy\u200BA57",
            "Galaxy\u0378A57",
            "Galaxy \uD83D\uDE00",
        )
        val shown = unfit.filter { name ->
            val h = LinkHarness(phoneName = name).connect()
            h.desktopSaid<DesktopLink.Output.PhoneNamed>().isNotEmpty() || h.desktop.phase != DesktopLink.Phase.AwaitingCode
        }
        assertEquals(emptyList(), shown)
    }

    @Test
    fun `R-DESKTOP-07 the desktop shows a name of exactly the maximum length`() {
        val name = "x".repeat(DesktopLink.MaxPhoneNameLength)
        val h = LinkHarness(phoneName = name).connect()
        assertEquals(listOf(name), h.desktopSaid<DesktopLink.Output.PhoneNamed>().map { it.name })
    }

    @Test
    fun `R-DESKTOP-06 the right code is refused once three wrong ones have ended the session`() {
        val h = LinkHarness()
        h.connect()
        val code = h.phoneSaid<PhoneLink.Output.ShowCode>().single().code
        val wrong = if (code == "111111") "222222" else "111111"
        repeat(3) { h.desktop(h.desktop.enterCode(wrong, h.now)) }
        assertIs<DesktopLink.Output.Refused>(h.desktop.enterCode(code, h.now).single())
    }

    @Test
    fun `R-LINK-02 an out-of-order page ends the session`() {
        val phone = HandPhone()
        phone.pair()
        phone.send(LinkMsg.ItemPage(seq = 5, last = true, items = listOf(Item("id-x", "X", "", "", "login"))))
        assertEquals(DesktopLink.EndReason.Protocol, assertIs<DesktopLink.Phase.Ended>(phone.desktop.phase).reason)
    }

    @Test
    fun `R-LINK-05 a page with more entries than the per-page cap ends the session`() {
        val phone = HandPhone()
        phone.pair()
        val tooMany = List(101) { Item("id-$it", "T", "", "", "login") }
        phone.send(LinkMsg.ItemPage(seq = 0, last = true, items = tooMany))
        assertEquals(DesktopLink.EndReason.Protocol, assertIs<DesktopLink.Phase.Ended>(phone.desktop.phase).reason)
    }

    @Test
    fun `R-LINK-08 the phone caps an oversized pageBytes so every page fits what the desktop accepts`() {
        val desktop = HandDesktop()
        desktop.reachReady(pageBytes = 10 * PayloadCodec.MaxJsonBytes)
        val longUrl = "https://example.com/" + "a".repeat(500)
        val entries = List(250) { Item("id-$it", "Entry $it", "user$it", longUrl, "login") }
        assertTrue(desktop.listed(entries).all { it.first <= PayloadCodec.MaxJsonBytes }, "a page body overran MaxJsonBytes")
    }

    @Test
    fun `R-LINK-08 the phone sends every entry when the desktop asks for zero pageBytes`() {
        val desktop = HandDesktop()
        desktop.reachReady(pageBytes = 0)
        val entries = List(5) { Item("id-$it", "Entry $it", "", "", "login") }
        assertEquals(5, desktop.listed(entries).sumOf { it.second.items.size })
    }

    @Test
    fun `R-LINK-02 a replayed transport frame ends the session on the receiving side`() {
        val h = LinkHarness().pair(items)
        h.clear()
        val frame = (h.desktop.requestPassword("id-github", h.now).single() as DesktopLink.Output.Send).bytes
        h.phone(h.phone.receive(frame, h.now))
        // The nonce counter has moved on, so the same bytes no longer open.
        h.phone(h.phone.receive(frame, h.now))
        assertEquals(PhoneLink.EndReason.Protocol, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `R-LINK-06 an onlooker who saw the QR takes the code step and the real phone is turned away`() {
        val h = LinkHarness()
        // A known limit of the design: the first to say Hello consumes the QR. The owner notices because their phone is refused.
        val onlooker = Peer(h.desktop, h.parsed, id = 50, now = h.now)
        onlooker.send(LinkMsg.Hello())
        h.connect()
        assertEquals(PhoneLink.EndReason.DesktopEnded, assertIs<PhoneLink.Phase.Ended>(h.phone.phase).reason)
    }

    @Test
    fun `R-LINK-07 a wrong resume token on a suspended session is turned away`() {
        val h = LinkHarness().pair(items)
        h.clear()
        h.cut()
        val attacker = Peer(h.desktop, h.parsed, id = 88, now = h.now)
        val reply = attacker.send(LinkMsg.Hello(resume = Base64Url.encode(ByteArray(32))))
        assertEquals(listOf<LinkMsg>(LinkMsg.Bye("busy")), attacker.opened(reply))
    }

    @Test
    fun `R-LINK-07 the real phone still resumes after a wrong resume token was turned away`() {
        val h = LinkHarness().pair(items)
        h.cut()
        val attacker = Peer(h.desktop, h.parsed, id = 88, now = h.now)
        attacker.send(LinkMsg.Hello(resume = Base64Url.encode(ByteArray(32))))
        h.clear()
        h.tick(1_000)
        h.connect()
        h.phone(h.phone.provideItems(items, h.now))
        assertEquals(items, h.desktopSaid<DesktopLink.Output.Items>().single().items)
    }

    /** The desktop loses the connection first, so the password the phone then seals is lost and must stay lost. */
    @Test
    fun `R-LINK-02 a password the phone approved as the connection dropped is never sent again on resume`() {
        val h = LinkHarness().pair(items)
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val approval = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        h.desktop(h.desktop.disconnected(h.connectionId, h.now))
        h.clear()

        h.phone(h.phone.approve(approval.req, Secret.of("hunter2".encodeToByteArray()), h.now))
        assertEquals(PhoneLink.Phase.Suspended, h.phone.phase)
        h.tick(1_000)
        h.connect()
        h.phone(h.phone.provideItems(items, h.now))

        assertEquals(1, h.desktopSaid<DesktopLink.Output.Resumed>().size)
        assertTrue(h.desktopSaid<DesktopLink.Output.Password>().isEmpty())
        // A secret sent again would find no request in flight.
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        assertEquals(PhoneLink.Phase.Ready, h.phone.phase)
    }

    /** Someone who saw the QR: completes the handshake on its own connection but never confirms a code. */
    private class Peer(
        private val desktop: DesktopLink,
        parsed: LinkQr.Parsed.Valid,
        private val id: Int,
        private val now: Long,
    ) {
        private val keys: TransportKeys

        init {
            val initiator = NkHandshake.initiator(parsed.qr.staticKey(), ("pmlink/2" + parsed.text).encodeToByteArray())
            desktop.accept(id, now)
            val reply = desktop.receive(id, Framing.encode(assertNotNull(initiator.writeMessage(ByteArray(0)))), now)
            val frame = assertIs<FrameReader.Outcome.Frames>(
                FrameReader().feed(reply.filterIsInstance<DesktopLink.Output.Send>().single { it.connectionId == id }.bytes),
            ).frames.single()
            assertNotNull(initiator.readMessage(frame)).destroy()
            keys = initiator.split()
            initiator.destroy()
        }

        fun send(message: LinkMsg): List<DesktopLink.Output> =
            desktop.receive(id, Framing.encode(keys.encrypt(PayloadCodec.encode(message))), now)

        fun opened(outputs: List<DesktopLink.Output>): List<LinkMsg> =
            outputs.filterIsInstance<DesktopLink.Output.Send>().filter { it.connectionId == id }
                .flatMap { assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(it.bytes)).frames }
                .map {
                    val plaintext = assertNotNull(keys.decrypt(it))
                    val decoded = PayloadCodec.decode(plaintext)
                    plaintext.destroy()
                    assertIs<Payload.Message>(assertIs<Decoded.Ok>(decoded).payload).message
                }
    }
}
