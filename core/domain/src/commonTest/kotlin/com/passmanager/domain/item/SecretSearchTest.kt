package com.passmanager.domain.item

import com.passmanager.domain.text.foldForSearch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A secret field searched without becoming text (ADR-0013 §2), folded as the plain fields are. */
class SecretSearchTest {

    private fun SecretText.finds(query: String) = matchesFolded(query.foldForSearch())

    @Test
    fun `R-CRYPTO-05 a secret field is searched as the plain fields are folded`() {
        val field = SecretText.of("İstanbul Kadıköy ŞUBESİ")
        assertTrue(field.finds("istanbul"))
        assertTrue(field.finds("ISTANBUL"))
        assertTrue(field.finds("kadikoy"))
        assertTrue(field.finds("şubesi"))
        assertFalse(field.finds("ankara"))
    }

    @Test
    fun `R-CRYPTO-05 a secret field folds to what its text folds to`() {
        // The in-place fold and the String fold are two functions: they must agree on every
        // value the owner can type, or a field is found by one path and not the other.
        val values = listOf("pässwörd", "ÇĞİÖŞÜ çğıöşü", "Straße", "🔑 key", "MiXeD 123", "ǅ ǈ")
        for (value in values) {
            val folded = value.foldForSearch()
            assertTrue(SecretText.of(value).matchesFolded(folded), "\"$value\" does not find itself")
            for (cut in 1 until folded.length) {
                assertTrue(SecretText.of(value).matchesFolded(folded.substring(cut)), "\"$value\" from $cut")
            }
        }
    }

    @Test
    fun `R-CRYPTO-05 an empty needle matches and an empty field matches only it`() {
        assertTrue(SecretText.of("x").matchesFolded(""))
        assertTrue(SecretText.Empty.matchesFolded(""))
        assertFalse(SecretText.Empty.matchesFolded("x"))
    }

    @Test
    fun `R-CRYPTO-05 the secret fields are every secret a payload holds`() {
        val card = ItemPayload.Card("c", SecretText.of("n"), cardNumber = SecretText.of("4"), cardCvc = SecretText.of("1"))
        assertEquals(listOf("n", "4", "1"), card.secretFields().map { it.revealed() })
        assertEquals(listOf("n", "4"), card.searchableSecretFields().map { it.revealed() }, "no security code")
        val bank = ItemPayload.Bank(
            "b", SecretText.of("n"), accountNumber = SecretText.of("a"), password = SecretText.of("p"),
            previousPasswords = listOf(SecretText.of("o1"), SecretText.of("o2")),
        )
        assertEquals(listOf("n", "a", "p", "o1", "o2"), bank.secretFields().map { it.revealed() })
        val marked = bank.mapSecretFields { SecretText.of(it.revealed() + "!") } as ItemPayload.Bank
        assertEquals(listOf("n!", "a!", "p!", "o1!", "o2!"), marked.secretFields().map { it.revealed() })
        assertEquals(bank.cardIds, marked.cardIds)
        assertEquals(bank.bankName, marked.bankName)
    }
}
