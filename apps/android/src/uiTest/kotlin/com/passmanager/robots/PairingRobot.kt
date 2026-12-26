package com.passmanager.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

private const val TransitionTimeoutMs = 5_000L
private const val CameraRefusedPrefix =
    "Without the camera there is no way to read the computer's code"

@OptIn(ExperimentalTestApi::class)
class PairingRobot(private val rule: ComposeContentTestRule) {

    fun openFromList() {
        rule.onNode(buttonNamed("Connect a computer")).performClick()
        rule.waitUntilExactlyOneExists(
            hasText("Scan the code on your computer"),
            timeoutMillis = TransitionTimeoutMs,
        )
    }

    fun continueToPermissions() {
        rule.onNode(buttonNamed("Continue")).performScrollTo().performClick()
    }

    fun showsCameraRefused() {
        val explanation = hasText(CameraRefusedPrefix, substring = true)
        rule.waitUntilExactlyOneExists(explanation, timeoutMillis = TransitionTimeoutMs)
        rule.onNode(explanation).assertIsDisplayed()
        rule.onNode(buttonNamed("Open settings")).performScrollTo().assertIsDisplayed()
    }

    fun askAgain() {
        rule.onNode(buttonNamed("Ask again")).performScrollTo().performClick()
    }

    fun cannotAskAgain() {
        rule.waitUntilDoesNotExist(buttonNamed("Ask again"), timeoutMillis = TransitionTimeoutMs)
    }

    fun cancel() {
        rule.onNode(buttonNamed("Cancel")).performClick()
        rule.waitUntilExactlyOneExists(
            buttonNamed("Add an entry"),
            timeoutMillis = TransitionTimeoutMs,
        )
    }
}
