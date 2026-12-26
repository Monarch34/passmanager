package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a closed card and a masked row are drawn from, without the secret as text (ADR-0013). */
class ClosedCardTest {

    private val numbers = listOf(
        "4111 1111 1111 1111",
        "5500-0000-0000-0004",
        "378282246310005",
        "6011000990139424",
        "9792 0000 0000 0001",
        "2223000048400011",
        "4111111111111111111999",
        "12345",
        "1234",
        "7",
        "",
        "no digits",
        "٤١١١ 1111 1111 1111",
        "2. kart: 4111 1111 1111 1111 (ek kart 2)",
    )

    @Test
    fun `R-CRYPTO-05 a closed card is drawn as the digits drew it`() {
        for (number in numbers) {
            val digits = CardNumber.digitsOf(number)
            val view = CardNumber.closedView(SecretText.of(number))
            assertEquals(CardNumber.brand(digits), CardNumber.brand(view), number)
            assertEquals(CardNumber.shortBrand(digits), CardNumber.shortBrand(view), number)
            assertEquals(CardNumber.network(digits), CardNumber.network(view), number)
            assertEquals(CardNumber.masked(digits), CardNumber.masked(view), number)
            assertEquals(CardNumber.groups(digits).map { it.length }, CardNumber.groups(view).map { it.length }, number)
            assertEquals(digits.takeLast(4), view.takeLast(4), number)
        }
    }

    @Test
    fun `R-CRYPTO-05 a closed card holds no more than the brand digit and the last four`() {
        val view = CardNumber.closedView(SecretText.of("4532 0151 1283 0366"))
        assertEquals("4•••••••••••0366", view)
        assertTrue(view.count { it.isDigit() } <= 5)
    }

    @Test
    fun `R-CARD-10 a card shows its own last four when a note with figures is written beside its number`() {
        val beside = listOf(
            "%s (ek kart 2)", "2. kart: %s", "Visa %s", "%s, 12/29", "%s ek 0123456789", "%s", "tel 905321234502, %s",
            "%s 12/2029", "%s\n12/29 123", "TR33 0006 1005 1978 6457 8413 26, %s",
            "%s TR33 0006 1005 1978 6457 8413 26", "%s AT61 1904 3002 3457 3201",
        )
        val numbers = listOf(
            "4111 1111 1111 1236", "3782-822463-11235", "4111111111111236",
            "4111 1111 1111 \u2013 1236", "4111_1111_1111_1236", "4111 1111 1111 \u200B1236",
        )
        for (number in numbers) {
            val alone = CardNumber.closedView(SecretText.of(number))
            for (note in beside) {
                val written = note.replace("%s", number)
                assertEquals(alone, CardNumber.closedView(SecretText.of(written)), written)
                assertEquals(CardNumber.digitsOf(number), CardNumber.digitsOf(written), written)
            }
        }
    }

    @Test
    fun `R-CARD-10 all the digits count when no part of what is written is a card's number`() {
        val all = mapOf(
            "4111 ek 1234" to "41111234", "4111 1111 1111 (1234)" to "4111111111111234", "4111 1111 1111 1112 ek 34" to "411111111111111234",
            // Nineteen digits in one run may be one number, though its beginning would pass for another.
            "3782 822463 11235 12/29" to "3782822463112351229",
            "6304 3782 8224 6313 009 12/29" to "6304378282246313009",
            "6304 0000 0000 0000 123 (4111 1111 1111 1111)" to "6304000000000000123",
            "6304 0000 0000 0000 123" to "6304000000000000123", "6304 3782 8224 6310 005" to "6304378282246310005",
        )
        for ((written, digits) in all) {
            assertEquals(digits, CardNumber.digitsOf(written))
            assertEquals(digits.take(1) + "•".repeat(digits.length - 5) + digits.takeLast(4), CardNumber.closedView(SecretText.of(written)))
        }
    }

    @Test
    fun `R-CRYPTO-05 a secret's length is its text's length`() {
        for (text in listOf("", "hunter2", "pässwörd", "İstanbul", "🔑 key", "鍵", "a\u0000b")) {
            assertEquals(text.length, SecretText.of(text).length, text)
        }
    }
}
