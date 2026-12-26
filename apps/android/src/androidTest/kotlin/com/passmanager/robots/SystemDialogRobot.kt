package com.passmanager.robots

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import kotlin.test.assertTrue
import kotlin.test.fail

private const val PermissionControllerPackage = "com.android.permissioncontroller"
private const val FirstDialogTimeoutMs = 5_000L
private const val NextDialogTimeoutMs = 2_000L
private const val ButtonTimeoutMs = 2_000L
private const val WindowUpdateTimeoutMs = 1_500L
private const val MaxDialogs = 5

// Matches both ASCII apostrophe and U+2019 in AOSP's "Don't allow" label.
private val DontAllowText: Pattern = Pattern.compile("(?i)don['\u2019]t allow")

/**
 * Drives AOSP system permission dialogs outside the application window via UiAutomator.
 */
class SystemDialogRobot(
    private val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()),
) {

    fun denyEveryPermissionDialog() {
        var denied = 0
        while (denied < MaxDialogs) {
            val timeout = if (denied == 0) FirstDialogTimeoutMs else NextDialogTimeoutMs
            if (!device.wait(Until.hasObject(By.pkg(PermissionControllerPackage)), timeout)) {
                break
            }
            val denyButton = findDenyButton()
                ?: fail("Permission dialog from $PermissionControllerPackage had no recognised deny button")
            denyButton.click()
            denied++
            device.waitForWindowUpdate(PermissionControllerPackage, WindowUpdateTimeoutMs)
        }
        assertTrue(
            denied > 0,
            "Expected at least one system permission dialog from $PermissionControllerPackage, but none appeared " +
                "(an earlier run's second refusal also suppresses it: reinstall the .dev app)",
        )
    }

    private fun findDenyButton(): UiObject2? {
        val selectors = listOf(
            By.res(PermissionControllerPackage, "permission_deny_button"),
            By.res(PermissionControllerPackage, "permission_deny_and_dont_ask_again_button"),
            By.pkg(PermissionControllerPackage).text(DontAllowText),
        )
        for (selector in selectors) {
            device.findObject(selector)?.let { return it }
        }
        for (selector in selectors) {
            device.wait(Until.findObject(selector), ButtonTimeoutMs)?.let { return it }
        }
        return null
    }
}
