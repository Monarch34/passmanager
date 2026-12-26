package com.passmanager.app

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.takeInsets
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A phone stays upright. A tablet with Android 16 or later turns: here with a camera at its left and the navigation buttons at its right. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w1000dp-h700dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeldSidewaysTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun openVault(): AppHost {
        val app = AppHost(rule)
        app.model.create("correct horse battery staple")
        val login = ItemPayload.Login("GitHub", username = "ayse", password = SecretText.of("hunter2"))
        app.model.save(VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, login))
        app.launch()
        rule.takeInsets { px ->
            setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, px(Buttons), 0))
            setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(px(Camera), 0, 0, 0))
        }
        return app
    }

    private fun bounds(node: SemanticsMatcher) = rule.onNode(node).getUnclippedBoundsInRoot()

    @Test
    fun `R-FLOW-30 nothing pressed lies under the navigation buttons or the camera`() {
        openVault()
        assertTrue(bounds(buttonNamed("All")).left >= Camera, "the first kind is under the camera")

        rule.onNode(rowOf("GitHub")).performClick()
        rule.waitForIdle()
        assertTrue(bounds(buttonNamed("Delete entry")).right <= Width - Buttons, "Delete is under the buttons")

        rule.onNode(buttonNamed("Edit entry")).performClick()
        rule.waitForIdle()
        assertTrue(bounds(buttonNamed("Save entry")).right <= Width - Buttons, "Save is under the buttons")
    }

    @Test
    fun `R-FLOW-30 the list beside an entry keeps clear of its own edge only`() {
        openVault()
        val add = bounds(buttonNamed("Add an entry"))
        // The list's far edge is in the middle of the screen, where no navigation button is.
        assertEquals(Camera + ListPane - 16.dp, add.right)
    }

    @Test
    fun `R-FLOW-30 a phone keeps the application upright`() {
        val activity = ComponentName(rule.activity, MainActivity::class.java)
        val declared = rule.activity.packageManager.getActivityInfo(activity, 0).screenOrientation
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, declared)
    }

    private fun rowOf(title: String) = hasText(title) and hasClickAction()

    private companion object {
        val Width = 1000.dp
        val Camera = 40.dp
        val Buttons = 48.dp
        val ListPane = 360.dp
    }
}
