package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.SecretText
import com.passmanager.link.wire.DeniedCode
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.PayloadCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A whole entry asked for, approved and received, between the two real machines. */
class EntryDriveTest {

    private val items = listOf(
        Item("id-github", "GitHub", "ayse", "https://github.com", "login"),
        Item("id-visa", "Personal Visa", category = "card", hasPassword = false),
    )

    private fun fields(vararg values: Pair<EntryField, String>, previousPasswords: Int = 0, attachments: Int = 0) =
        EntryFields(values.map { (field, text) -> EntryFields.Value(field, SecretText.of(text)) }, previousPasswords, attachments)

    private fun LinkHarness.ask(id: String): PhoneLink.Output.ApprovalRequested {
        clear()
        desktop(desktop.requestEntry(id, now))
        return phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
    }

    private fun DesktopLink.Output.Entry.read() = entry.values.map { it.field to it.text.revealed() }

    @Test
    fun `R-LINK-18 one approval brings every field of the entry and what stayed on the phone`() {
        val h = LinkHarness().pair(items)
        val asked = h.ask("id-github")
        assertTrue(asked.whole)
        assertEquals("id-github", asked.itemId)

        val sent = arrayOf(EntryField.Username to "ayse", EntryField.Password to "hunter2", EntryField.Notes to "kurtarma kodları ✓")
        h.phone(h.phone.approveEntry(asked.req, fields(*sent, previousPasswords = 1, attachments = 2), h.now))

        val got = h.desktopSaid<DesktopLink.Output.Entry>().single()
        assertEquals("id-github", got.itemId)
        assertEquals(sent.toList(), got.read())
        assertEquals(1, got.entry.previousPasswords)
        assertEquals(2, got.entry.attachments)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
        assertEquals(PhoneLink.Phase.Ready, h.phone.phase)
    }

    @Test
    fun `R-LINK-18 an entry longer than a frame arrives whole and one too long is refused`() {
        val h = LinkHarness().pair(items)
        val long = "ş".repeat(100_000)
        h.phone(h.phone.approveEntry(h.ask("id-visa").req, fields(EntryField.Notes to long), h.now))
        assertEquals(listOf(EntryField.Notes to long), h.desktopSaid<DesktopLink.Output.Entry>().single().read())

        h.tick(h.settings.passwordCooldownMs + 1)
        val tooLong = fields(EntryField.Notes to "x".repeat(PayloadCodec.MaxEntryBytes))
        h.phone(h.phone.approveEntry(h.ask("id-visa").req, tooLong, h.now))
        assertEquals(DeniedCode.TooLarge, h.desktopSaid<DesktopLink.Output.Denied>().single().code)
        assertEquals(DesktopLink.Phase.Ready, h.desktop.phase)
    }

    @Test
    fun `R-LINK-18 an entry with nothing but its title is answered too`() {
        val h = LinkHarness().pair(items)
        h.phone(h.phone.approveEntry(h.ask("id-visa").req, fields(), h.now))
        assertEquals(emptyList(), h.desktopSaid<DesktopLink.Output.Entry>().single().read())
    }

    @Test
    fun `R-LINK-20 whole entries and passwords share one limit`() {
        val h = LinkHarness(LinkSettings(maxPasswordsPerSession = 2)).pair(items)
        h.phone(h.phone.approveEntry(h.ask("id-github").req, fields(EntryField.Username to "ayse"), h.now))

        h.clear()
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        assertEquals(DeniedCode.RateLimited, h.desktopSaid<DesktopLink.Output.Denied>().single().code)

        h.tick(h.settings.passwordCooldownMs + 1)
        h.clear()
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val password = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        assertTrue(!password.whole)
        h.phone(h.phone.approve(password.req, Secret.of("hunter2".encodeToByteArray()), h.now))

        h.tick(h.settings.passwordCooldownMs + 1)
        h.clear()
        h.desktop(h.desktop.requestEntry("id-github", h.now))
        assertEquals(DeniedCode.RateLimited, h.desktopSaid<DesktopLink.Output.Denied>().single().code)
    }

    @Test
    fun `R-LINK-18 a request is answered only by what it asked for`() {
        val h = LinkHarness().pair(items)
        val whole = h.ask("id-github")
        assertEquals("busy", assertIs<DesktopLink.Output.Refused>(h.desktop.requestPassword("id-github", h.now).single()).reason)
        assertTrue(h.phone.approve(whole.req, Secret.of("hunter2".encodeToByteArray()), h.now).isEmpty())
        h.phone(h.phone.deny(whole.req, h.now))
        assertEquals(DeniedCode.User, h.desktopSaid<DesktopLink.Output.Denied>().single().code)

        h.clear()
        h.desktop(h.desktop.requestPassword("id-github", h.now))
        val password = h.phoneSaid<PhoneLink.Output.ApprovalRequested>().single()
        assertTrue(h.phone.approveEntry(password.req, fields(EntryField.Password to "hunter2"), h.now).isEmpty())
    }

    @Test
    fun `R-LINK-18 a password is not asked of an entry that has none`() {
        val h = LinkHarness().pair(items)
        assertEquals("no_password", assertIs<DesktopLink.Output.Refused>(h.desktop.requestPassword("id-visa", h.now).single()).reason)
        assertEquals("not_listed", assertIs<DesktopLink.Output.Refused>(h.desktop.requestEntry("id-nope", h.now).single()).reason)
    }

    @Test
    fun `R-LINK-19 both ends of this version list every entry and offer whole ones`() {
        val h = LinkHarness().pair(items)
        val listed = h.desktopSaid<DesktopLink.Output.Items>().single()
        assertEquals(items, listed.items)
        assertTrue(listed.wholeEntries)

        // Said again on every connection, so a resumed session still offers them.
        h.cut()
        h.clear()
        h.connect()
        h.phone(h.phone.provideItems(items, h.now))
        val again = h.desktopSaid<DesktopLink.Output.Items>().single()
        assertEquals(items, again.items)
        assertTrue(again.wholeEntries)
    }
}
