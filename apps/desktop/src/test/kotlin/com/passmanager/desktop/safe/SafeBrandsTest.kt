package com.passmanager.desktop.safe

import com.passmanager.desktop.tools.Fixtures
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The local safe's logos, through the real holder and the bundle the desktop carries: the
 * matching itself is proven in core/design, what is proven here is which field of an entry the
 * safe offers it and what a lock leaves behind.
 */
class SafeBrandsTest {

    /** Both dispatchers are unconfined: the matching is done before the next line. */
    private fun open(payload: ItemPayload): Pair<SafeModel, String> {
        val item = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)
        return Fixtures.openVault(listOf(item)) to item.id.value
    }

    private val github = ItemPayload.Login("Work", address = "https://github.com/login", password = SecretText.of("hunter2"))

    @Test
    fun `R-ICON-07 the desktop safe finds a logo in the bundle it ships when a login's address names a brand`() {
        val (vault, id) = open(github)
        assertNotNull(vault.entries.brands.of(id))
    }

    @Test
    fun `R-ICON-08 the desktop safe holds no logo once it locks`() {
        val (vault, id) = open(github)
        assertNotNull(vault.entries.brands.of(id), "the entry had a logo while the safe was open")
        vault.lock()
        assertNull(vault.entries.brands.of(id))
    }

    @Test
    fun `R-ICON-05 the desktop safe matches a bank by its bank name when the bank has one`() {
        val (vault, id) = open(ItemPayload.Bank("Salary account", bankName = "HSBC"))
        assertNotNull(vault.entries.brands.of(id))
    }

    @Test
    fun `R-ICON-05 the desktop safe does not read an identity's postal address as a web address`() {
        val (vault, id) = open(ItemPayload.Identity("Home", address = "github.com"))
        assertNull(vault.entries.brands.of(id))
    }

    @Test
    fun `R-ICON-10 the desktop safe gives a brand without a logo its colour and nothing to draw`() {
        val (vault, id) = open(ItemPayload.Bank("Salary account", bankName = "Akbank"))
        val mark = assertNotNull(vault.entries.brands.of(id))
        assertNull(mark.vector)
    }
}
