package com.passmanager.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

private const val TransitionTimeoutMs = 5_000L

@OptIn(ExperimentalTestApi::class)
class DetailRobot(private val rule: ComposeContentTestRule) {

    fun edit() {
        rule.onNode(buttonNamed("Edit entry")).performClick()
        rule.waitUntilExactlyOneExists(textFieldNamed("Title"), timeoutMillis = TransitionTimeoutMs)
    }

    /** The copy icon beside the field, found by the name a screen reader reads for it. */
    fun copy(field: String) {
        val label = "Copy ${field.lowercase()}"
        rule.onNode(buttonNamed(label)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    fun delete() {
        rule.onNode(buttonNamed("Delete entry")).performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Delete"), timeoutMillis = TransitionTimeoutMs)
        rule.onNode(buttonNamed("Delete")).performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Add an entry"), timeoutMillis = TransitionTimeoutMs)
    }

    fun back() {
        rule.onNode(buttonNamed("Back")).performClick()
        rule.waitForIdle()
    }

    fun showsTitle(title: String) {
        rule.onNode(hasText(title)).assertIsDisplayed()
    }
}
