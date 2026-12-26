package com.passmanager.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement

private const val DerivationTimeoutMs = 30_000L
private const val WrongPassphraseMessage = "That passphrase doesn't open this vault."

@OptIn(ExperimentalTestApi::class)
class UnlockRobot(private val rule: ComposeTestRule) {

    fun create(passphrase: String) {
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().performTextReplacement(passphrase)
        rule.onNode(textFieldNamed("Confirm passphrase")).performScrollTo().performTextReplacement(passphrase)
        rule.onNode(buttonNamed("Create vault")).performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Add an entry"), timeoutMillis = DerivationTimeoutMs)
    }

    /** Returns once the list is showing; a refusal fails here rather than in a later check. */
    fun unlock(passphrase: String) {
        submit(passphrase)
        rule.waitUntilExactlyOneExists(buttonNamed("Add an entry"), timeoutMillis = DerivationTimeoutMs)
    }

    /** Returns once the refusal is showing. */
    fun unlockFails(passphrase: String) {
        submit(passphrase)
        rule.waitUntilExactlyOneExists(hasText(WrongPassphraseMessage), timeoutMillis = DerivationTimeoutMs)
    }

    private fun submit(passphrase: String) {
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().performTextReplacement(passphrase)
        rule.onNode(buttonNamed("Unlock")).performScrollTo().performClick()
    }

    fun unlockWithBiometrics() {
        rule.onNode(buttonNamed("Unlock with biometrics")).performScrollTo().performClick()
    }

    fun showsLocked() {
        rule.onNode(hasText("Vault locked")).assertIsDisplayed()
    }

    fun showsPassphraseScreen() {
        showsLocked()
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().assertIsDisplayed()
        rule.onNode(buttonNamed("Unlock")).performScrollTo().assertIsDisplayed()
        rule.onNode(buttonNamed("Unlock with biometrics")).performScrollTo().assertIsDisplayed()
        rule.onNode(buttonNamed("Add an entry")).assertDoesNotExist()
    }

    fun saysWrongPassphrase() {
        showsLocked()
        rule.onNode(hasText(WrongPassphraseMessage)).assertIsDisplayed()
    }
}
