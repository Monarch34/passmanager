package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RequiredFieldTest {

    @Test
    fun `R-FLOW-08 each kind requires the one thing it is kept for and all but an identity a title`() {
        assertEquals(
            mapOf(
                ItemCategory.LOGIN to listOf(RequiredField.TITLE, RequiredField.PASSWORD),
                ItemCategory.CARD to listOf(RequiredField.TITLE, RequiredField.CARD_NUMBER, RequiredField.CARD_EXPIRY),
                ItemCategory.NOTE to listOf(RequiredField.TITLE, RequiredField.NOTE),
                ItemCategory.IDENTITY to listOf(RequiredField.FIRST_NAME),
                ItemCategory.BANK to listOf(RequiredField.TITLE, RequiredField.ACCOUNT_NUMBER),
            ),
            ItemCategory.entries.associateWith { RequiredField.of(it) },
        )
    }

    @Test
    fun `R-FLOW-08 an identity given no title takes the person's name`() {
        assertEquals("Ada Lovelace", ItemPayload.Identity.titleOr("", "Ada", "Lovelace"))
        assertEquals("Ada", ItemPayload.Identity.titleOr("  ", " Ada ", ""))
        assertEquals("Lovelace", ItemPayload.Identity.titleOr("", "", "Lovelace"))
        assertEquals("Passport", ItemPayload.Identity.titleOr("Passport", "Ada", "Lovelace"))
    }

    @Test
    fun `R-FLOW-08 blank is not filled`() {
        for (field in RequiredField.entries) {
            assertFalse(field.isFilledBy(""), "$field filled by nothing")
            assertFalse(field.isFilledBy("   "), "$field filled by spaces")
        }
        assertTrue(RequiredField.PASSWORD.isFilledBy("x"))
        assertTrue(RequiredField.NOTE.isFilledBy("🔑"))
    }

    @Test
    fun `R-FLOW-08 a card number is filled from 12 to 19 digits`() {
        assertFalse(RequiredField.CARD_NUMBER.isFilledBy("4111"))
        assertFalse(RequiredField.CARD_NUMBER.isFilledBy("41111111111"))
        assertTrue(RequiredField.CARD_NUMBER.isFilledBy("411111111111"))
        assertTrue(RequiredField.CARD_NUMBER.isFilledBy("4111 1111 1111 1111"))
        assertTrue(RequiredField.CARD_NUMBER.isFilledBy("4".repeat(19)))
        assertFalse(RequiredField.CARD_NUMBER.isFilledBy("4".repeat(20)))
    }

    @Test
    fun `R-FLOW-08 an expiry is filled only by a whole real month and year`() {
        assertTrue(RequiredField.CARD_EXPIRY.isFilledBy("1229"))
        assertTrue(RequiredField.CARD_EXPIRY.isFilledBy("01/30"))
        assertFalse(RequiredField.CARD_EXPIRY.isFilledBy("12"))
        assertFalse(RequiredField.CARD_EXPIRY.isFilledBy("122"))
        assertFalse(RequiredField.CARD_EXPIRY.isFilledBy("1327"))
        assertFalse(RequiredField.CARD_EXPIRY.isFilledBy("0027"))
    }
}
