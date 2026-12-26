package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertEquals

class CommonUsernamesTest {

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload)

    private fun logins(vararg usernames: String) = usernames.map { item(ItemPayload.Login("Site", username = it)) }

    @Test
    fun `R-FLOW-22 the usernames used most are offered`() {
        val items = logins("b", "seldom", "a", "a", "c", "c", "b", "a", "b", "a")
        assertEquals(listOf("a", "b", "c"), items.commonUsernames(3))
    }

    @Test
    fun `R-FLOW-22 a space around a username does not make another of it`() {
        assertEquals(listOf("a", "b"), logins("b", "a", " a").commonUsernames(3))
    }

    @Test
    fun `R-FLOW-22 a login without a username offers none`() {
        assertEquals(emptyList(), logins("", " ").commonUsernames(3))
    }

    @Test
    fun `R-FLOW-22 only the usernames of logins are offered`() {
        val identity = item(ItemPayload.Identity("Me", firstName = "Ada", email = "ada@example.com"))
        assertEquals(listOf("a"), (logins("a") + identity).commonUsernames(3))
    }
}
