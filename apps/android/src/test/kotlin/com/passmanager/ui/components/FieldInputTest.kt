package com.passmanager.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** A password on a keyboard that learns looks like any other, so nothing else would show a mistake here. */
class FieldInputTest {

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
        // On plain text the reference keyboard keeps suggesting, and so learning, even with autocorrect off.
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
