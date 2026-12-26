package com.passmanager.autofill

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewStructure
import android.view.autofill.AutofillValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is read from the structure Android hands an autofill service. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class FormNodeTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    /** A field as a browser reports one of a web page. */
    private class WebField(
        context: Context,
        private val htmlVisibility: String = "visible",
        private val maxLength: String = "-1",
        private val typed: AutofillValue? = null,
    ) : View(context) {
        override fun onProvideAutofillStructure(structure: ViewStructure, flags: Int) {
            super.onProvideAutofillStructure(structure, flags)
            structure.setWebDomain("https://example.com")
            val html = structure.newHtmlInfoBuilder("input")
                .addAttribute("TYPE", "PassWord")
                .addAttribute("visibility", htmlVisibility)
                .addAttribute("maxlength", maxLength)
                .build()
            structure.setHtmlInfo(html)
            structure.setAutofillHints(arrayOf("Current-Password"))
            if (typed != null) structure.setAutofillValue(typed)
        }
    }

    /** The window as a service is handed it, showing [view] at [size]. */
    private fun structureOf(view: View, size: Int = FrameLayout.LayoutParams.MATCH_PARENT): AssistStructure {
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        activity.setContentView(FrameLayout(activity).apply { addView(view, size, size) })
        shadowOf(Looper.getMainLooper()).idle()
        // Android builds it for a service and gives nobody else a way to.
        return AssistStructure::class.java
            .getDeclaredConstructor(Activity::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(activity, true, 0)
    }

    /** [view] as a service would read it. */
    private fun read(view: View, size: Int = FrameLayout.LayoutParams.MATCH_PARENT): FormNode {
        val pending = ArrayDeque(structureOf(view, size).toFormNodes())
        while (true) {
            val node = pending.removeFirst()
            if (node.id == view.autofillId) return node
            pending.addAll(node.children)
        }
    }

    @Test
    fun `R-AUTOFILL-06 a web field is read with its address when the structure is converted`() {
        val node = read(WebField(activity))
        assertEquals("example.com", node.domain)
        assertEquals("https", node.scheme)
        assertTrue(node.visible)
    }

    @Test
    fun `R-AUTOFILL-09 a web field's markings are read when the structure is converted`() {
        val node = read(WebField(activity))
        assertEquals("password", node.htmlType)
        assertEquals(listOf("Current-Password"), node.hints)
    }

    @Test
    fun `R-AUTOFILL-15 the length a page's box takes is read when the structure is converted`() {
        assertEquals(16, read(WebField(activity, maxLength = "16")).maxLength)
    }

    @Test
    fun `R-AUTOFILL-15 a box has no limit when the page sets no length it could hold`() {
        // The first is Chrome's own word for none.
        for (length in listOf("-1", "0", "")) {
            assertNull(read(WebField(activity, maxLength = length)).maxLength, "maxlength “$length”")
        }
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is read of the asked fields alone`() {
        val asked = WebField(activity, typed = AutofillValue.forText("şifre 🔑"))
        val other = WebField(activity, typed = AutofillValue.forText("4242"))
        val page = LinearLayout(activity)
        for (field in listOf(asked, other)) {
            field.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            page.addView(field, 100, 100)
        }

        val texts = structureOf(page).textOf(setOf(asked.autofillId))

        assertEquals(mapOf(asked.autofillId to "şifre 🔑"), texts)
    }

    @Test
    fun `R-AUTOFILL-10 a field without a text has none when it is read`() {
        for (value in listOf(null, AutofillValue.forToggle(true))) {
            val field = WebField(activity, typed = value)
            assertEquals(emptyMap(), structureOf(field).textOf(setOf(field.autofillId)))
        }
    }

    @Test
    fun `R-AUTOFILL-06 a field the browser reports as invisible is read as hidden`() {
        assertFalse(read(WebField(activity, htmlVisibility = "invisible")).visible)
    }

    @Test
    fun `R-AUTOFILL-06 a view that is not shown is read as hidden`() {
        assertFalse(read(WebField(activity).apply { visibility = View.INVISIBLE }).visible)
    }

    @Test
    fun `R-AUTOFILL-17 a field without a size is read as one the page shows`() {
        assertTrue(read(WebField(activity), size = 0).visible)
    }
}
