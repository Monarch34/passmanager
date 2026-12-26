package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IbanTest {

    @Test
    fun `R-BANK-05 an iban is grouped in fours and another account number is left alone`() {
        assertEquals("TR33 0006 1005 1978 6457 8413 26", Iban.spaced("TR330006100519786457841326"))
        assertEquals("TR33 00", Iban.spaced("TR3300"))
        for (other in listOf("", "TR", "1234567890", "TR33 0006", "12-345-678")) assertEquals(other, Iban.spaced(other))
    }

    @Test
    fun `R-BANK-05 only an iban with a wrong or missing character is called mistyped`() {
        for (good in listOf("TR330006100519786457841326", "TR33 0006 1005 1978 6457 8413 26", "gb82west12345698765432", "1234567890123456")) {
            assertFalse(Iban.isMistyped(good), good)
        }
        for (bad in listOf("TR330006100519786457841362", "TR33000610051978645784132", "GB82WEST12345698765431")) {
            assertTrue(Iban.isMistyped(bad), bad)
        }
    }
}
