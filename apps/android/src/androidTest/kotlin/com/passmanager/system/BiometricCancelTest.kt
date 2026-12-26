package com.passmanager.system

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.passmanager.app.MainActivity
import com.passmanager.flows.resetAppStorage
import com.passmanager.robots.BiometricRobot
import com.passmanager.robots.SettingsRobot
import com.passmanager.robots.UnlockRobot
import com.passmanager.robots.VaultListRobot
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

private const val TestPassphrase = "fixture-passphrase-1"
private const val PinArgument = "pmTestPin"
private const val NoRepromptWindowMs = 3_000L

@RunWith(AndroidJUnit4::class)
class BiometricCancelTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    @Test
    fun R_FLOW_05_cancelling_the_prompt_on_the_lock_screen_shows_the_passphrase_screen() {
        withLockedBiometricVault { unlock, biometrics ->
            biometrics.cancelWithUsePassphrase()
            unlock.showsPassphraseScreen()
            assertFalse(
                biometrics.promptIsShowing(timeoutMillis = NoRepromptWindowMs),
                "Biometric prompt reappeared within $NoRepromptWindowMs ms after tapping Use passphrase",
            )
            unlock.showsPassphraseScreen()
        }
    }

    @Test
    fun R_FLOW_05_backing_out_of_a_second_prompt_also_returns_to_the_passphrase_screen() {
        withLockedBiometricVault { unlock, biometrics ->
            biometrics.cancelWithUsePassphrase()
            unlock.showsPassphraseScreen()

            unlock.unlockWithBiometrics()
            assertTrue(
                biometrics.promptIsShowing(),
                "Expected biometric prompt after tapping Unlock with biometrics",
            )

            biometrics.cancelWithBack()
            unlock.showsPassphraseScreen()
            assertFalse(
                biometrics.promptIsShowing(timeoutMillis = NoRepromptWindowMs),
                "Biometric prompt reappeared within $NoRepromptWindowMs ms after pressing Back",
            )
        }
    }

    private fun withLockedBiometricVault(block: (UnlockRobot, BiometricRobot) -> Unit) {
        val application = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(
            application.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT),
            "Precondition failed: device must report FEATURE_FINGERPRINT",
        )
        val pin = testPin()

        resetAppStorage(application)
        val biometrics = BiometricRobot(application)
        withTouches { biometrics.enrolFingerprint(pin) }

        ActivityScenario.launch(MainActivity::class.java).use {
            val unlock = UnlockRobot(rule)
            val list = VaultListRobot(rule)
            val settings = SettingsRobot(rule)

            unlock.create(TestPassphrase)
            settings.openFromList()
            withTouches { settings.turnOnBiometricUnlock() }
            settings.back()
            list.lock()

            assertTrue(
                biometrics.promptIsShowing(),
                "Expected biometric prompt when locking with biometric unlock enabled",
            )
            block(unlock, biometrics)
        }
    }

    private fun testPin(): String =
        InstrumentationRegistry.getArguments().getString(PinArgument).orEmpty().ifBlank {
            fail(
                "Precondition failed: instrumentation argument '$PinArgument' is missing " +
                    "(run via tools/dev/device-test.sh --biometric)",
            )
        }
}
