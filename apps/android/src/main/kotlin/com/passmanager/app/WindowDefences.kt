package com.passmanager.app

import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewStructure
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView

/**
 * [setContent] for a window that shows the vault, with the window's defences. One call, so that no
 * activity can have the content without them.
 */
internal fun ComponentActivity.setVaultContent(content: @Composable () -> Unit) {
    window.guardVault()
    val compose = ComposeView(this).apply { setContent(content) }
    setContentView(NoAutofillStructure(this).apply { addView(compose) })
}

/**
 * Describes nothing below itself to an autofill service: not on a request made by hand ("Autofill" in
 * a field's menu) and not on one Android makes by itself. What was typed would otherwise reach the
 * service when it saves, masked or not (seen on a device).
 *
 * It takes both halves, and reads backwards. On its own requests Android asks only views that count
 * as important, and steps over the rest to collect their children, a native text box among them (the
 * expiry roller's). So this frame is "important", to be asked and answer with nothing. What is below
 * it stays unimportant and, a native text box aside, would not be collected even if a walk came past.
 * The decor view is left alone: an excluding ancestor would override the frame's own setting.
 *
 * What stays: a service still learns that a field has focus, may draw a row under it, whose tap puts
 * the service's text into our field, and may raise an empty save prompt.
 */
private class NoAutofillStructure(context: Context) : FrameLayout(context) {
    init {
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_YES_EXCLUDE_DESCENDANTS
    }

    override fun dispatchProvideAutofillStructure(structure: ViewStructure, flags: Int) = Unit
}

private fun Window.guardVault() {
    // Keeps the vault out of the recents thumbnail and out of screenshots and screen
    // recordings. It is set for the whole window rather than per screen, because the
    // list shows entry titles and the recents thumbnail is taken on the way out.
    setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

    // FLAG_SECURE decides who may look at this window. The next three settings decide who
    // may cover it, tap through it, or read it as text: an overlay another application
    // draws over a button so that a tap lands where the user did not mean it, and an
    // accessibility service reading the screen. They matter most for a button that
    // approves something, such as the desktop link's.
    //
    // From Android 12 the system hides other applications' overlay windows for as long
    // as this window is showing, which includes while a dialog of ours is up over it.
    // The call needs HIDE_OVERLAY_WINDOWS — a normal permission, granted at install
    // with no prompt — and throws without it, so the manifest line and this one go
    // together. What it costs: a night filter or a chat bubble visibly switches off
    // while the vault is open. What it leaves: an accessibility service's overlay,
    // which the system trusts.
    setHideOverlayWindows(true)

    // Behind that, a touch that reached this window through another application's window
    // is dropped. Set on the decor view because every touch in the window passes through it
    // first, so it covers whatever Compose draws. It does not cover a dialog, which is a
    // window of its own: an approval belongs in this window, as the attachment viewer is,
    // or has to set the same flag on its own root. It judges only the point that was touched, so
    // an overlay with a hole over the button goes unnoticed.
    decorView.filterTouchesWhenObscured = true

    // From Android 14, only an accessibility service that declares itself an
    // accessibility tool — a screen reader, switch access — is shown what is in this
    // window; any other finds it empty. No permission is involved. The filter above
    // already implies this under the platform's default rule, and saying it outright
    // stops it depending on that rule. What it leaves: the declaration is the service's
    // own, which a store reviews and a sideloaded package simply makes; a service that
    // cannot see the window can still inject a blind tap into it; and dialogs, again,
    // are windows of their own.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
    }
}
