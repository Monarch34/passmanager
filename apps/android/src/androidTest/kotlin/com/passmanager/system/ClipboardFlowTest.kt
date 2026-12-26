package com.passmanager.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.passmanager.flows.AppHost
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TestPassphrase = "fixture-passphrase-1"
private const val TestPassword = "fixture-password-1"
private const val ReplacementText = "fixture-replacement-text"
private const val ProbeText = "fixture-probe-text"
private const val ClearMarginMs = 3_000L
private const val AfterClearMarginMs = 1_000L
private const val PollIntervalMs = 100L

@RunWith(AndroidJUnit4::class)
class ClipboardFlowTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun R_CLIPBOARD_01_a_copied_password_leaves_the_clipboard_when_the_time_is_up() {
        val app = AppHost(rule).apply { launch() }
        createLoginAndCopyPassword(app)

        assertEquals(TestPassword, readClipboardText())

        val clearAfterMs = app.model.clipboard.clearAfterMillis
        val cleared = waitUntil(timeoutMillis = clearAfterMs + ClearMarginMs) {
            readClipboardText().isNullOrEmpty()
        }
        assertTrue(
            cleared,
            // The test's own fake password; naming what stayed tells a missed clear from a foreign clip.
            "The clipboard still held '${readClipboardText()}' (label '${clipLabel()}') " +
                "${clearAfterMs + ClearMarginMs} ms after the copy",
        )
        // From API 29 an unfocused app reads null; prove the clipboard was readable all along.
        writeClipboardText(ProbeText)
        assertEquals(ProbeText, readClipboardText(), "The clipboard was not readable, so the clear is unproven")
    }

    @Test
    fun R_CLIPBOARD_01_something_copied_afterwards_is_left_alone() {
        val app = AppHost(rule).apply { launch() }
        createLoginAndCopyPassword(app)

        assertEquals(TestPassword, readClipboardText())

        writeClipboardText(ReplacementText)
        assertEquals(ReplacementText, readClipboardText())

        SystemClock.sleep(app.model.clipboard.clearAfterMillis + AfterClearMarginMs)
        assertEquals(ReplacementText, readClipboardText())
    }

    private fun createLoginAndCopyPassword(app: AppHost) {
        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("Example")
        app.edit.username("fixture-user")
        app.edit.password(TestPassword)
        app.edit.save()
        app.list.open("Example")
        app.detail.copy("password")
    }

    private fun clipboardManager(): ClipboardManager =
        ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ClipboardManager::class.java)

    private fun readClipboardText(): String? {
        var text: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val clip = clipboardManager().primaryClip
            text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        }
        return text
    }

    private fun clipLabel(): String? {
        var label: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            label = clipboardManager().primaryClipDescription?.label?.toString()
        }
        return label
    }

    private fun writeClipboardText(value: String) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // Same neutral label Chrome uses, so SecureClipboard hashes and compares the text.
            clipboardManager().setPrimaryClip(ClipData.newPlainText("text", value))
        }
    }

    private fun waitUntil(timeoutMillis: Long, predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return true
            SystemClock.sleep(PollIntervalMs)
        }
        return predicate()
    }
}
