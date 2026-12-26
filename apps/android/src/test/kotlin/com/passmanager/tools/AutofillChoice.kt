package com.passmanager.tools

import android.view.autofill.AutofillManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAutofillManager

/**
 * What the phone's owner chose as autofill service, for tests: Robolectric can't be told that it is
 * this application. A test sets both before it starts.
 */
@Implements(AutofillManager::class)
class AutofillChoice : ShadowAutofillManager() {

    @Implementation
    public override fun isAutofillSupported(): Boolean = isSupported

    @Implementation
    fun hasEnabledAutofillServices(): Boolean = isOurs

    companion object {
        var isSupported = false
        var isOurs = false
    }
}
