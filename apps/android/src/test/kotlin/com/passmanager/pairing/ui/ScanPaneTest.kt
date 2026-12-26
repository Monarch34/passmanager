package com.passmanager.pairing.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.test.Test

/** The ways on from the page that scans, once the owner has refused it the camera. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
class ScanPaneTest {

    @get:Rule
    val rule = createComposeRule()

    private val phone = shadowOf(RuntimeEnvironment.getApplication().packageManager)

    /**
     * Asks for the camera and is not given it, [ms] later. Android says of a permission whether it
     * was refused once, before the question and after it; never refused and refused for good look alike.
     */
    private fun ask(onceBefore: Boolean, onceAfter: Boolean, ms: Long) {
        phone.setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        phone.setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, onceBefore)
        val question = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
                    phone.setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, onceAfter)
                    dispatchResult(requestCode, false)
                }
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides question) {
                PassManagerTheme { ScanPane(hint = null, onText = { false }, onCancel = {}) }
            }
        }
        rule.onNode(buttonNamed("Continue")).performClick()
        rule.waitForIdle()
        rule.onNode(buttonNamed("Open settings")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-04 a camera refused once can be asked for again`() {
        ask(onceBefore = false, onceAfter = true, ms = 2000)
        rule.onNode(buttonNamed("Ask again")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-04 asking again goes on to the camera when it was allowed in the settings meanwhile`() {
        ask(onceBefore = false, onceAfter = true, ms = 2000)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
        rule.onNode(buttonNamed("Ask again")).performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Allow the camera")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-04 a question closed without an answer can be put again`() {
        ask(onceBefore = false, onceAfter = false, ms = 2000)
        rule.onNode(buttonNamed("Ask again")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-04 a camera just refused for good is only sent to the settings`() {
        ask(onceBefore = true, onceAfter = false, ms = 2000)
        rule.onNode(buttonNamed("Ask again")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-04 a camera Android refuses by itself is only sent to the settings`() {
        ask(onceBefore = false, onceAfter = false, ms = 200)
        rule.onNode(buttonNamed("Ask again")).assertDoesNotExist()
    }
}
