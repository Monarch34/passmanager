package com.passmanager.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

private const val TransitionTimeoutMs = 5_000L
private const val BiometricEnableTimeoutMs = 15_000L

@OptIn(ExperimentalTestApi::class)
class SettingsRobot(private val rule: ComposeTestRule) {

    fun openFromList() {
        rule.onNode(buttonNamed("Open the menu")).performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Settings"), timeoutMillis = TransitionTimeoutMs)
        rule.onNode(buttonNamed("Settings")).performClick()
        rule.waitUntilExactlyOneExists(hasText("Security"), timeoutMillis = TransitionTimeoutMs)
    }

    /** Toggles biometric unlock on; caller must supply host touches for the Keystore prompt. */
    fun turnOnBiometricUnlock() {
        val toggle = switchNamed("Biometric unlock")
        rule.onNode(toggle).performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(toggle and isOn(), timeoutMillis = BiometricEnableTimeoutMs)
    }

    fun back() {
        rule.onNode(buttonNamed("Back")).performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Add an entry"), timeoutMillis = TransitionTimeoutMs)
    }
}
