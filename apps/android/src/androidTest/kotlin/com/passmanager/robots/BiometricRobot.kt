package com.passmanager.robots

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.EditText
import androidx.biometric.BiometricManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern
import kotlin.test.assertTrue
import kotlin.test.fail

private const val DiagnosticTag = "PM_E2E_UI"
private const val PromptTitle = "Unlock your vault"
private const val UsePassphraseButton = "Use passphrase"
private const val EnrolTimeoutMs = 60_000L
private const val PollIntervalMs = 500L
private const val StepWaitMs = 1_500L
private const val PromptTimeoutMs = 5_000L
private const val LogChunkChars = 3_500

private val EnrolActionButtons: Pattern =
    Pattern.compile("(?i)^(more|i agree|agree|next|continue|start|set up|done)$")
private val FingerprintChooser: Pattern =
    Pattern.compile("(?i)^(fingerprint|fingerprint unlock)$")

/**
 * Drives AOSP biometric enrolment and the system BiometricPrompt outside the app window (ADR-0008 §4a).
 */
class BiometricRobot(
    private val context: Context = ApplicationProvider.getApplicationContext(),
    private val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()),
) {

    fun enrolFingerprint(pin: String) {
        if (isEnrolled()) return

        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "ACTION_BIOMETRIC_ENROLL requires API 30+, got ${Build.VERSION.SDK_INT}"
        }
        val intent = Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
            putExtra(
                Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                BiometricManager.Authenticators.BIOMETRIC_STRONG,
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)

        val deadline = SystemClock.elapsedRealtime() + EnrolTimeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isEnrolled()) return
            advanceEnrolScreen(pin)
            SystemClock.sleep(PollIntervalMs)
        }
        if (isEnrolled()) return

        dumpHierarchyToLogcat("Fingerprint enrolment timed out after $EnrolTimeoutMs ms")
        fail("Fingerprint enrolment did not reach BIOMETRIC_SUCCESS within $EnrolTimeoutMs ms")
    }

    fun promptIsShowing(timeoutMillis: Long = PromptTimeoutMs): Boolean {
        if (timeoutMillis <= 0L) {
            return device.hasObject(By.text(PromptTitle)) ||
                device.hasObject(By.text(UsePassphraseButton))
        }
        return device.wait(Until.hasObject(By.text(PromptTitle)), timeoutMillis) ||
            device.hasObject(By.text(UsePassphraseButton))
    }

    fun cancelWithUsePassphrase() {
        val button = device.wait(Until.findObject(By.text(UsePassphraseButton)), PromptTimeoutMs)
            ?: run {
                dumpHierarchyToLogcat("Biometric prompt '$UsePassphraseButton' button not found")
                fail("Biometric prompt had no '$UsePassphraseButton' button")
            }
        button.click()
        assertTrue(
            device.wait(Until.gone(By.text(PromptTitle)), PromptTimeoutMs),
            "Biometric prompt did not dismiss after tapping '$UsePassphraseButton'",
        )
    }

    fun cancelWithBack() {
        device.pressBack()
        assertTrue(
            device.wait(Until.gone(By.text(PromptTitle)), PromptTimeoutMs),
            "Biometric prompt did not dismiss after pressing Back",
        )
    }

    private fun isEnrolled(): Boolean =
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun advanceEnrolScreen(pin: String) {
        // Screens slide in from the bottom: a tap during the animation can land on the Back key.
        device.waitForIdle()
        device.findObject(By.clazz(EditText::class.java))?.let { pinField ->
            // Set through accessibility, never tapped; the PIN screen focuses its field itself.
            pinField.text = pin
            device.pressEnter()
            device.waitForWindowUpdate(null, StepWaitMs)
            return
        }
        findClickable(EnrolActionButtons)?.let { button ->
            button.click()
            device.waitForWindowUpdate(null, StepWaitMs)
            return
        }
        findClickable(FingerprintChooser)?.let { option ->
            option.click()
            device.waitForWindowUpdate(null, StepWaitMs)
        }
    }

    private fun findClickable(pattern: Pattern): UiObject2? {
        for (node in device.findObjects(By.text(pattern))) {
            if (node.isClickable) return node
            val parent = node.parent
            if (parent != null && parent.isClickable) return parent
        }
        return null
    }

    private fun dumpHierarchyToLogcat(reason: String) {
        val out = ByteArrayOutputStream()
        device.dumpWindowHierarchy(out)
        val xml = out.toString(Charsets.UTF_8.name())
        Log.w(DiagnosticTag, reason)
        var offset = 0
        while (offset < xml.length) {
            val end = minOf(offset + LogChunkChars, xml.length)
            Log.w(DiagnosticTag, xml.substring(offset, end))
            offset = end
        }
    }
}
