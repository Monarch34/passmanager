package com.passmanager.robots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement

private const val LockTimeoutMs = 5_000L
private const val SecondCopyMessage =
    "The vault's file was damaged, so its second copy was opened. Make a new backup to be safe."

@OptIn(ExperimentalTestApi::class)
class VaultListRobot(private val rule: ComposeTestRule) {

    fun add() {
        rule.onNode(buttonNamed("Add an entry")).performClick()
        rule.waitUntilExactlyOneExists(textFieldNamed("Title"), timeoutMillis = LockTimeoutMs)
    }

    fun open(title: String) {
        rule.onNode(buttonNamed(title)).performClick()
        rule.waitUntilExactlyOneExists(buttonNamed("Edit entry"), timeoutMillis = LockTimeoutMs)
    }

    fun search(query: String) {
        rule.onNode(textFieldNamed("Search the vault")).performTextReplacement(query)
        rule.waitForIdle()
    }

    fun lock() {
        rule.onNode(buttonNamed("Lock the vault")).performClick()
        rule.waitUntilExactlyOneExists(hasText("Vault locked"), timeoutMillis = LockTimeoutMs)
    }

    fun showsItem(title: String) {
        rule.onNode(buttonNamed(title)).assertIsDisplayed()
    }

    fun showsNoItem(title: String) {
        rule.onNode(buttonNamed(title)).assertDoesNotExist()
    }

    fun saysSecondCopyWasOpened() {
        rule.onNode(hasText(SecondCopyMessage)).assertIsDisplayed()
    }

    fun saysNothingOfTheSecondCopy() {
        rule.onNode(hasText(SecondCopyMessage)).assertDoesNotExist()
    }
}
