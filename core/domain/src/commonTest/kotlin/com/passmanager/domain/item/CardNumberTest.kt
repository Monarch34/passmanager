package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A card number is checked against the plastic in somebody's hand, so it has to be grouped the
 * way the plastic is. These are the cases that differ.
 */
class CardNumberTest {

    @Test
    fun `sixteen digits are four fours`() {
        assertEquals(listOf("4111", "1111", "1111", "1111"), CardNumber.groups("4111111111111111"))
    }

    @Test
    fun `an amex is four then six then five - from its first digit and not only its length`() {
        assertEquals(listOf("3742", "454554", "00126"), CardNumber.groups("374245455400126"))
        // Half-typed, so the length says nothing yet: the leading 3 has to be enough.
        assertEquals(listOf("3742", "4545"), CardNumber.groups("37424545"))
    }

    @Test
    fun `a number being typed is grouped as far as it goes`() {
        assertEquals("4111 11", CardNumber.spaced("411111"))
        assertEquals("", CardNumber.spaced(""))
    }

    @Test
    fun `masking keeps the last four and the number's own shape`() {
        assertEquals(listOf("••••", "••••", "••••", "1111"), CardNumber.masked("4111111111111111"))
        assertEquals(listOf("••••", "••••••", "•0126"), CardNumber.masked("374245455400126"))
    }

    @Test
    fun `the brand comes from the first digit and is honest when it does not know`() {
        assertEquals("VISA", CardNumber.brand("4111111111111111"))
        assertEquals("MASTERCARD", CardNumber.brand("5299831742093017"))
        assertEquals("AMEX", CardNumber.brand("374245455400126"))
        assertEquals("CARD", CardNumber.brand("0000000000000000"))
        assertEquals("CARD", CardNumber.brand(""))
        assertEquals("MC", CardNumber.shortBrand("5299831742093017"))
    }

    @Test
    fun `R-CARD-09 network is named when the number settles it`() {
        val named = mapOf("4111111111111111" to "VISA", "5555555555554444" to "MASTERCARD", "378282246310005" to "AMEX", "9792000000000001" to "TROY")
        assertEquals(named, named.mapValues { (digits, _) -> CardNumber.network(digits) })
    }

    @Test
    fun `R-CARD-09 network is unknown when several networks start as the number does`() {
        // Discover, Maestro and Troy; a JCB, longer than any Amex; a Diners, shorter; a number not begun.
        assertEquals(List(4) { null }, listOf("6304000000000000", "3530111333300000", "36227206271667", "").map(CardNumber::network))
    }

    @Test
    fun `everything that is not a digit is dropped and the length has a ceiling`() {
        assertEquals("4111111111111111", CardNumber.digitsOf("4111-1111 1111/1111"))
        assertEquals(CardNumber.MAX_DIGITS, CardNumber.digitsOf("1".repeat(40)).length)
    }

    @Test
    fun `an expiry is drawn as it is printed`() {
        assertEquals("04/28", CardNumber.expiry("0428"))
        assertEquals("04", CardNumber.expiry("04"))
        assertEquals("", CardNumber.expiry(""))
    }

    @Test
    fun `R-CARD-02 an expiry keeps a month and two digits of the year however it was typed`() {
        val typed = mapOf(
            "1228" to "1228",
            "12/28" to "1228",
            "12/2028" to "1228",
            "12 / 2028" to "1228",
            "4/28" to "0428",
            "4/2028" to "0428",
            "1220" to "1220",
        )
        for ((value, kept) in typed) assertEquals(kept, CardNumber.expiryDigits(value), value)
    }

    @Test
    fun `R-CARD-02 an expiry typed one key at a time ends as it would be pasted`() {
        fun type(keys: String) = keys.fold("") { field, key -> CardNumber.expiryDigits(field + key) }

        assertEquals("1228", type("122028"))
        assertEquals("1228", type("12/2028"))
        assertEquals("0428", type("4/28"))
        assertEquals("0428", type("428"))
        assertEquals("0428", type("0428"))
        assertEquals("1228", type("12289"))
    }

    @Test
    fun `R-CARD-03 a stored number loses its separators and nothing else`() {
        assertEquals("4111111111111111", CardNumber.withoutSeparators("4111 1111-1111 1111"))
        assertEquals("4111 1111 ek kart", CardNumber.withoutSeparators("4111 1111 ek kart"))
        assertEquals("12345678901234567890", CardNumber.withoutSeparators("1234 5678 9012 3456 7890"))
    }

    @Test
    fun `R-CARD-03 only a number as long as its card's with a wrong check digit is called mistyped`() {
        for (good in listOf("4111111111111111", "378282246310005", "6304000000000000000", "411111111111", "")) {
            assertFalse(CardNumber.isMistyped(good), good)
        }
        for (bad in listOf("4111111111111112", "378282246310006")) assertTrue(CardNumber.isMistyped(bad), bad)
    }

    @Test
    fun `R-CARD-02 an expiry stored with a whole year is drawn with its last two digits`() {
        assertEquals("12/28", CardNumber.expiry("12/2028"))
    }
}
