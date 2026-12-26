package com.passmanager.app

import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewStructure
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import com.passmanager.ui.components.LocalUse

/**
 * [setContent] for a window that shows the vault. One call, so that none has the content without the defences.
 * [used] hears of what an activity's `onUserInteraction` does not: typing, and a screen reader's steps.
 */
internal fun ComponentActivity.setVaultContent(used: () -> Unit, content: @Composable () -> Unit) {
    window.guardVault()
    val compose = ComposeView(this).apply {
        setContent { CompositionLocalProvider(LocalUse provides used, content) }
    }
    setContentView(VaultFrame(this, used).apply { addView(compose) })
}

/**
 * Describes nothing below itself to an autofill service, which would otherwise get what was typed when it
 * saves. Android steps over an unimportant view and collects its children, so this frame has to be
 * important, and answers with nothing. Not on the decor view: an ancestor that excludes its descendants
 * would override this. A service still learns that a field has focus, and may draw a row under it.
 */
private class VaultFrame(context: Context, private val used: () -> Unit) : FrameLayout(context) {
    init {
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_YES_EXCLUDE_DESCENDANTS
    }

    override fun dispatchProvideAutofillStructure(structure: ViewStructure, flags: Int) = Unit

    /** A screen reader moves and taps without a touch that the activity would see. */
    override fun requestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean {
        if (event.eventType in ReaderSteps) used()
        return super.requestSendAccessibilityEvent(child, event)
    }
}

/** From one element to the next, by the line or word within one, and a tap. */
private val ReaderSteps = setOf(
    AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
    AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY,
    AccessibilityEvent.TYPE_VIEW_CLICKED,
)

private fun Window.guardVault() {
    // For the whole window: the list shows titles, and the recents thumbnail is taken on the way out.
    setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

    // Against a tap steered by another application's overlay. Throws without HIDE_OVERLAY_WINDOWS. An
    // accessibility service's overlay stays.
    setHideOverlayWindows(true)

    // Drops a touch that came through another application's window. A dialog is a window of its own and
    // is not covered, so an approval belongs in this one. An overlay with a hole over the button is missed.
    decorView.filterTouchesWhenObscured = true

    // Only a service that declares itself an accessibility tool sees this window's content. Again, not
    // for dialogs.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
    }
}
