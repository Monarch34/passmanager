package com.passmanager.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * What each kind of field tells the keyboard.
 *
 * Nothing else would notice if this went wrong: a password typed on a keyboard that learns
 * looks exactly like one typed on a keyboard that does not. So the rule that matters, that a
 * secret is a password field whatever else is said about it, is pinned for every kind there
 * is, including the ones added after this was written.
 */
class FieldInputTest {

    /** Ordinary writing, which a keyboard may help with. */
    private val writing = setOf(FieldInput.Prose, FieldInput.Name)

    @Test
    fun `a secret field is a password field whatever it holds`() {
        for (input in FieldInput.entries) {
            val keyboard = keyboardFor(input, secret = true)
            val expected =
                if (input == FieldInput.Digits) KeyboardType.NumberPassword else KeyboardType.Password
            assertEquals(expected, keyboard.keyboardType, "$input")
            assertEquals(false, keyboard.autoCorrectEnabled, "$input")
            assertEquals(KeyboardCapitalization.None, keyboard.capitalization, "$input")
        }
    }

    @Test
    fun `prose that is not secret keeps the ordinary keyboard, with a capital where one belongs`() {
        assertEquals(
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            keyboardFor(FieldInput.Prose, secret = false),
        )
        assertEquals(
            KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            keyboardFor(FieldInput.Name, secret = false),
        )
    }

    @Test
    fun `nothing but prose and names is corrected or capitalised`() {
        for (input in FieldInput.entries - writing) {
            val keyboard = keyboardFor(input, secret = false)
            assertEquals(false, keyboard.autoCorrectEnabled, "$input")
            assertEquals(KeyboardCapitalization.None, keyboard.capitalization, "$input")
        }
    }

    @Test
    fun `an identifier is never typed as plain text`() {
        // Plain text is the one type on which the reference keyboard keeps suggesting, and
        // so keeps learning, with autocorrect off. See keyboardFor.
        for (input in FieldInput.entries - writing) {
            assertNotEquals(KeyboardType.Text, keyboardFor(input, secret = false).keyboardType, "$input")
        }
    }

    @Test
    fun `each kind asks for the keyboard made for it`() {
        val expected = mapOf(
            FieldInput.Search to KeyboardType.Filter,
            FieldInput.Email to KeyboardType.Email,
            FieldInput.WebAddress to KeyboardType.Uri,
            FieldInput.Phone to KeyboardType.Phone,
            FieldInput.Date to KeyboardType.Date,
            FieldInput.Digits to KeyboardType.Number,
        )
        for ((input, type) in expected) {
            assertEquals(type, keyboardFor(input, secret = false).keyboardType, "$input")
        }
    }
}
