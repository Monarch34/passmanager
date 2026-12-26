package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.SecretText
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.PayloadCodec
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What a link session leaves behind when it ends: no [Secret] that either machine ever held.
 *
 * The machines keep their keys in private fields and do not show them, so the fields are read by
 * reflection, which is why this test is the JVM's and not common. They are read after every call
 * into either machine, not only at the end: a key that was replaced or dropped on the way, a
 * handshake's or a lost connection's, must be destroyed too, and by the end nothing points at it.
 */
class SessionSecretsTest {

    private val items = listOf(Item("id-github", "GitHub", "ayse", "https://github.com", "login"))

    /** The pair of machines, and every secret either has held so far, by the field it was first seen in. */
    private class Watched(settings: LinkSettings = LinkSettings()) {
        val h = LinkHarness(settings)
        private val seen = IdentityHashMap<Secret, String>()

        init {
            h.afterCall = ::look
            look()
        }

        private fun look() {
            collect(h.desktop, "desktop")
            collect(h.phone, "phone")
        }

        /** By entry and not by `filterKeys`, whose map would merge two equal keys: each end's copy counts. */
        fun alive(): List<String> = seen.entries.filter { !it.key.isDestroyed }.map { it.value }.sorted()

        /** Both machines are over, and [alive] is empty although the session did hold secrets. */
        fun assertNothingSurvives() {
            look()
            assertIs<DesktopLink.Phase.Ended>(h.desktop.phase)
            assertIs<PhoneLink.Phase.Ended>(h.phone.phase)
            val held = seen.values.map { it.substringBefore('.') }.toSet()
            assertEquals(setOf("desktop", "phone"), held, "the test did not see each side's secrets")
            assertEquals(emptyList(), alive(), "still readable after the session")
        }

        private fun collect(root: Any, name: String) {
            val visited = IdentityHashMap<Any, Unit>()
            fun visit(value: Any?, path: String) {
                when {
                    value == null || visited.put(value, Unit) != null -> Unit
                    value is Secret -> seen.putIfAbsent(value, path)
                    value is Map<*, *> -> value.values.forEach { visit(it, path) }
                    value is Iterable<*> -> value.forEach { visit(it, path) }
                    value is Pair<*, *> -> value.toList().forEach { visit(it, path) }
                    ours(value.javaClass) ->
                        generateSequence<Class<*>>(value.javaClass) { type -> type.superclass?.takeIf(::ours) }
                            .flatMap { it.declaredFields.asSequence() }
                            .filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }
                            .forEach { field ->
                                field.isAccessible = true
                                visit(field.get(value), "$path.${field.name}")
                            }
                }
            }
            visit(root, name)
        }

        private fun ours(type: Class<*>): Boolean = type.name.startsWith("com.passmanager.")
    }

    private fun live(settings: LinkSettings = LinkSettings()): Watched = Watched(settings).also { it.h.pair(items) }

    /** Paired up to the code: the phone shows it and nobody has typed it yet. */
    private fun atTheCode(): Pair<Watched, String> {
        val watched = Watched()
        watched.h.connect()
        return watched to watched.h.phoneSaid<PhoneLink.Output.ShowCode>().single().code
    }

    @Test
    fun `R-LINK-12 a session holds its keys when it is live`() {
        // The other tests mean something only if the keys are seen while they are in use.
        assertEquals(
            listOf(
                "desktop.connections.keys.receive.key",
                "desktop.connections.keys.send.key",
                "desktop.static",
                "phone.keys.receive.key",
                "phone.keys.send.key",
            ),
            live().alive(),
        )
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the computer closes it`() {
        val session = live()
        session.h.desktop(session.h.desktop.end(session.h.now))
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the phone closes it`() {
        val session = live()
        session.h.phone(session.h.phone.end(session.h.now))
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the phone locks`() {
        val session = live()
        session.h.phone(session.h.phone.locked(session.h.now))
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when it sits idle too long`() {
        val session = live()
        session.h.tick(session.h.settings.idleMs)
        assertEquals(DesktopLink.Phase.Ended(DesktopLink.EndReason.Idle), session.h.desktop.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when it reaches its absolute limit`() {
        val session = live(LinkSettings(absoluteMs = 60_000))
        session.h.tick(session.h.settings.absoluteMs)
        assertEquals(DesktopLink.Phase.Ended(DesktopLink.EndReason.Absolute), session.h.desktop.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the owner says the numbers differ`() {
        val (session, code) = atTheCode()
        session.h.desktop(session.h.desktop.enterCode(code, session.h.now))
        session.h.phone(session.h.phone.rejectSas(session.h.now))
        assertEquals(PhoneLink.Phase.Ended(PhoneLink.EndReason.SasMismatch), session.h.phone.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the code is wrong three times`() {
        val (session, code) = atTheCode()
        val wrong = if (code == "111111") "222222" else "111111"
        repeat(3) { session.h.desktop(session.h.desktop.enterCode(wrong, session.h.now)) }
        assertEquals(PhoneLink.Phase.Ended(PhoneLink.EndReason.VerifyFailed), session.h.phone.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the code is never typed`() {
        val (session, _) = atTheCode()
        session.h.tick(session.h.settings.codeValidityMs + 1)
        assertEquals(PhoneLink.Phase.Ended(PhoneLink.EndReason.CodeExpired), session.h.phone.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 no secret of the session survives when the connection is lost for good`() {
        val session = live()
        // Lost once and resumed, then lost for good: two connections' keys, not one.
        session.h.cut()
        session.h.tick(1_000)
        session.h.connect()
        assertEquals(DesktopLink.Phase.Ready, session.h.desktop.phase)
        session.h.cut()
        session.h.tick(session.h.settings.resumeWindowMs + 1)
        assertEquals(DesktopLink.Phase.Ended(DesktopLink.EndReason.Lost), session.h.desktop.phase)
        session.assertNothingSurvives()
    }

    @Test
    fun `R-LINK-12 an approved password is destroyed when it has been sent`() {
        val (session, req) = asked()
        val password = Secret.of("hunter2".encodeToByteArray())
        session.h.phone(session.h.phone.approve(req, password, session.h.now))
        assertTrue(password.isDestroyed)
    }

    @Test
    fun `R-LINK-12 an approved password is destroyed when the session has already ended`() {
        val (session, req) = asked()
        session.h.desktop(session.h.desktop.end(session.h.now))
        val password = Secret.of("hunter2".encodeToByteArray())
        session.h.phone(session.h.phone.approve(req, password, session.h.now))
        assertTrue(password.isDestroyed)
    }

    @Test
    fun `R-LINK-12 an approved password is destroyed when it is too long to send`() {
        val (session, req) = asked()
        val password = Secret.of(ByteArray(PayloadCodec.MaxPasswordBytes + 1) { 'x'.code.toByte() })
        // The application's link thread fails closed on this (LinkClient); the bytes must be gone by then.
        assertFailsWith<IllegalArgumentException> { session.h.phone.approve(req, password, session.h.now) }
        assertTrue(password.isDestroyed)
    }

    @Test
    fun `R-LINK-12 an approved entry is destroyed when it has been sent and when it comes too late`() {
        for (ended in listOf(false, true)) {
            val session = live()
            session.h.desktop(session.h.desktop.requestEntry("id-github", session.h.now))
            val req = session.h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single().req
            if (ended) session.h.desktop(session.h.desktop.end(session.h.now))
            val text = SecretText.of("hunter2")
            val entry = EntryFields(listOf(EntryFields.Value(EntryField.Password, text)), previousPasswords = 0, attachments = 0)
            session.h.phone(session.h.phone.approveEntry(req, entry, session.h.now))
            assertTrue(text.isDestroyed, "ended = $ended")
        }
    }

    @Test
    fun `R-LINK-12 half an entry is destroyed when the connection drops under it`() {
        val session = live()
        session.h.desktop(session.h.desktop.requestEntry("id-github", session.h.now))
        val req = session.h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single().req
        val notes = EntryFields.Value(EntryField.Notes, SecretText.of("x".repeat(PayloadCodec.MaxEntryPartBytes * 2)))
        val frames = session.h.phone.approveEntry(req, EntryFields(listOf(notes), 0, 0), session.h.now)
        // The announcement and the first part arrive; the rest is lost with the connection.
        session.h.phone(frames.take(2))
        assertTrue(session.alive().any { "arriving" in it }, "the test did not see the half entry: ${session.alive()}")
        session.h.cut()
        assertEquals(emptyList(), session.alive().filter { "arriving" in it })
    }

    /** A live session whose desktop has asked for a password, and the number of that request. */
    private fun asked(): Pair<Watched, Int> {
        val session = live()
        session.h.desktop(session.h.desktop.requestPassword("id-github", session.h.now))
        return session to session.h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single().req
    }
}
