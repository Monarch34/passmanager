package com.passmanager.robots

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement

class EditRobot(private val rule: ComposeContentTestRule) {

    /** Picks the kind of a new entry: "Login", "Card", "Note", "Identity" or "Bank". */
    fun kind(label: String) {
        rule.onNode(buttonNamed(label)).performScrollTo().performClick()
        rule.onNode(buttonNamed(label)).assertIsSelected()
    }

    fun title(value: String) {
        rule.onNode(textFieldNamed("Title")).performScrollTo().performTextReplacement(value)
    }

    fun username(value: String) {
        rule.onNode(textFieldNamed("Username")).performScrollTo().performTextReplacement(value)
    }

    fun password(value: String) {
        rule.onNode(textFieldNamed("Password")).performScrollTo().performTextReplacement(value)
    }

    fun cardholder(value: String) {
        rule.onNode(textFieldNamed("Cardholder")).performScrollTo().performTextReplacement(value)
    }

    fun cardNumber(value: String) {
        rule.onNode(textFieldNamed("Number")).performScrollTo().performTextReplacement(value)
    }

    /** Four digits, month then year, as they are typed: "1229". */
    fun cardExpiry(value: String) {
        rule.onNode(textFieldNamed("Expiry")).performScrollTo().performTextReplacement(value)
    }

    /** The text of a note, on the note's own page. */
    fun note(value: String) {
        rule.onNode(textFieldNamed("Note")).performScrollTo().performTextReplacement(value)
    }

    /** An identity's title, which its form calls the entry's name. */
    fun entryName(value: String) {
        rule.onNode(textFieldNamed("Entry name")).performScrollTo().performTextReplacement(value)
    }

    fun firstName(value: String) {
        rule.onNode(textFieldNamed("First name")).performScrollTo().performTextReplacement(value)
    }

    fun lastName(value: String) {
        rule.onNode(textFieldNamed("Last name")).performScrollTo().performTextReplacement(value)
    }

    fun account(value: String) {
        rule.onNode(textFieldNamed("Account")).performScrollTo().performTextReplacement(value)
    }

    /** [position] counts from 1, as the screen reader says it. */
    fun cardColour(position: Int) {
        rule.onNode(cardColourNamed(position)).performScrollTo().performClick()
    }

    fun linkApp(name: String) {
        rule.onNode(textFieldNamed("Add an app or site")).performScrollTo().performTextReplacement(name)
        rule.onNode(buttonNamed("Add this app")).performScrollTo().performClick()
        rule.waitForIdle()
    }

    fun showsCardholder(value: String) {
        rule.onNode(textFieldNamed("Cardholder")).performScrollTo().assert(hasText(value))
    }

    fun showsCardColour(position: Int) {
        rule.onNode(cardColourNamed(position)).performScrollTo().assertIsSelected()
    }

    fun showsLinkedApp(name: String) {
        rule.onNode(buttonNamed("Remove $name")).performScrollTo().assertIsDisplayed()
    }

    private fun cardColourNamed(position: Int) = hasContentDescription("Card colour $position", substring = true)

    fun notes(value: String) {
        rule.onNode(textFieldNamed("Notes")).performScrollTo().performTextReplacement(value)
    }

    fun save() {
        rule.onNode(buttonNamed("Save")).performClick()
        rule.waitForIdle()
    }
}
