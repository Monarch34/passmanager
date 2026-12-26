package com.passmanager.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.passmanager.flows.AppHost
import com.passmanager.robots.PairingRobot
import com.passmanager.robots.SystemDialogRobot
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TestPassphrase = "fixture-passphrase-1"

@RunWith(AndroidJUnit4::class)
class PermissionFlowTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun R_FLOW_04_refusing_the_camera_stops_pairing_with_an_explanation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
            "Precondition failed: device must report FEATURE_CAMERA_ANY (set hw.camera.back=emulated on the AVD)",
        )
        assertEquals(
            PackageManager.PERMISSION_DENIED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA),
            "Precondition failed: CAMERA must not be granted before R-FLOW-04 runs (start from a fresh install)",
        )

        val app = AppHost(rule).apply { launch() }
        val pairing = PairingRobot(rule)
        val dialogs = SystemDialogRobot()

        app.unlock.create(TestPassphrase)
        pairing.openFromList()
        pairing.continueToPermissions()
        dialogs.denyEveryPermissionDialog()
        pairing.showsCameraRefused()

        // Android treats a second refusal as "don't ask again", so a third request is not offered.
        pairing.askAgain()
        dialogs.denyEveryPermissionDialog()
        pairing.showsCameraRefused()
        pairing.cannotAskAgain()
        pairing.cancel()
    }
}
