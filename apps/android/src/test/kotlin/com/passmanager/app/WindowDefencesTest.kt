package com.passmanager.app

import android.Manifest
import android.app.Activity
import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.service.autofill.FillRequest
import android.view.View
import android.view.ViewGroup
import android.view.ViewStructure
import android.view.WindowManager
import android.widget.EditText
import android.widget.NumberPicker
import androidx.activity.ComponentActivity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.components.ExpiryField
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a window that shows the vault is closed to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class WindowDefencesTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val activity: MainActivity

    init {
        // Granted at install on a phone; Robolectric grants nothing by itself.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    @Test
    fun `R-AUTOFILL-11 a structure Android asks for by itself holds none of the application's fields`() {
        // The expiry rollers are the platform's NumberPicker, with a native text box inside, which
        // Android collects even from below a view that is merely marked unimportant.
        val card = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val focus = FocusRequester()
        card.runOnUiThread {
            card.setVaultContent(used = {}) { PassManagerTheme { ExpiryField("0930", {}, {}, focus) } }
        }
        rule.onNodeWithContentDescription("Choose the month and year").performClick()
        rule.waitForIdle()
        assertTrue(card.window.decorView.all().any { it is NumberPicker && it.all().any { box -> box is EditText } })

        assertEquals(emptyList(), fieldsOffered(card, flags = 0))
    }

    @Test
    fun `R-AUTOFILL-11 a structure asked for by hand holds none of the application's fields`() {
        // Without this an empty answer would prove nothing: with no vault yet, the screen is the one
        // that asks for a new passphrase, and Compose has those fields to give.
        val given = Class.forName("android.app.assist.AssistStructure\$ViewNodeBuilder")
            .getConstructor().newInstance() as ViewStructure
        composeView().onProvideAutofillVirtualStructure(given, View.AUTOFILL_FLAG_INCLUDE_NOT_IMPORTANT_VIEWS)
        assertTrue(given.childCount > 0, "no field on screen")

        assertEquals(emptyList(), fieldsOffered(activity, FillRequest.FLAG_MANUAL_REQUEST))
    }

    // The second layer: a walk that came past the frame would still not collect what Compose draws.
    @Test
    fun `R-AUTOFILL-11 the view Compose draws into is not important to autofill`() {
        assertFalse(composeView().isImportantForAutofill)
    }

    @Test
    fun `R-WINDOW-02 the window is marked secure`() {
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun `R-WINDOW-03 the window drops a touch made through another window`() {
        assertTrue(activity.window.decorView.filterTouchesWhenObscured)
    }

    /** The view Compose draws into: the first one down the activity's content that is its. */
    private fun composeView(): View =
        activity.findViewById<View>(android.R.id.content).all().first { it.javaClass.simpleName == "AndroidComposeView" }

    private fun View.all(): Sequence<View> = sequence {
        yield(this@all)
        if (this@all is ViewGroup) for (index in 0 until childCount) yieldAll(getChildAt(index).all())
    }

    /**
     * The fields an autofill service would be told of. [flags] are a fill request's: none for one
     * Android makes by itself.
     */
    private fun fieldsOffered(of: Activity, flags: Int): List<String> {
        // Android builds it for a service and gives nobody else a way to.
        val structure = AssistStructure::class.java
            .getDeclaredConstructor(Activity::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(of, true, flags)
        assertTrue(structure.windowNodeCount > 0, "no window in the structure")
        val pending = ArrayDeque<ViewNode>()
        repeat(structure.windowNodeCount) { pending.add(structure.getWindowNodeAt(it).rootViewNode) }
        val fields = mutableListOf<String>()
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            if (node.autofillType != View.AUTOFILL_TYPE_NONE || node.inputType != 0 || node.autofillHints != null) {
                fields.add("${node.className} hints=${node.autofillHints?.toList()} inputType=${node.inputType} text=${node.text}")
            }
            repeat(node.childCount) { pending.add(node.getChildAt(it)) }
        }
        return fields
    }
}
