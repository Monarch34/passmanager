package com.passmanager.ui.theme

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The line under an identity's title in the list says who it is — unless the title already does,
 * which is what an identity saved without a name of its own is called (R-FLOW-08, R-FLOW-13).
 */
class ListSubtitleTest {

    private fun identity(title: String, first: String = "", last: String = "", email: String = "") =
        VaultItem(
            id = ItemId.random(),
            createdAt = 0,
            updatedAt = 0,
            payload = ItemPayload.Identity(title = title, firstName = first, lastName = last, email = email),
        ).listSubtitle()

    @Test
    fun `R-FLOW-13 an identity named something else is shown with the person's name under it`() {
        assertEquals("Ada Lovelace", identity("Passport", "Ada", "Lovelace"))
    }

    @Test
    fun `R-FLOW-13 an identity named after its person does not say the name twice`() {
        assertEquals("Identity", identity("Grace Hopper", "Grace", "Hopper"), "the name was said twice")
        assertEquals(
            "grace@example.com",
            identity("grace hopper", "Grace", "Hopper", email = "grace@example.com"),
            "the line under the name should say how to reach her",
        )
    }

    @Test
    fun `R-FLOW-13 an identity with no name is shown with its email`() {
        assertEquals("ada@example.com", identity("Work", email = "ada@example.com"))
    }

    private fun bank(title: String, bankName: String) =
        VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, ItemPayload.Bank(title, bankName = bankName)).listSubtitle()

    @Test
    fun `R-FLOW-13 a bank account named something else is shown with its bank under it`() {
        assertEquals("Garanti BBVA", bank("Salary", bankName = "Garanti BBVA"))
    }

    @Test
    fun `R-FLOW-13 a bank account named after its bank does not say the bank twice`() {
        assertEquals("Bank", bank("Garanti BBVA", bankName = "garanti bbva "))
    }

    @Test
    fun `R-FLOW-13 an entry with nothing else to say is named by its kind, the word its page uses`() {
        listOf(ItemPayload.Login("Router"), ItemPayload.Card("Old card"), ItemPayload.Note("Wi-Fi")).forEach { payload ->
            val entry = VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, payload)
            assertEquals(entry.category.label, entry.listSubtitle())
        }
    }
}
