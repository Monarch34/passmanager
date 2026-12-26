package com.passmanager.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager

/**
 * Whether pages in Chrome are filled from PassManager: Android's choice of autofill service, and Chrome's
 * own switch. Both can only be read here, not turned.
 */
class AutofillSetting(private val context: Context) {

    private val manager: AutofillManager? get() = context.getSystemService(AutofillManager::class.java)

    val isSupported: Boolean get() = manager?.isAutofillSupported == true

    val isOn: Boolean get() = manager?.hasEnabledAutofillServices() == true

    /** False for an application under Chrome's name that another key signed. */
    val hasChrome: Boolean get() = Browsers(context.packageManager).isKnown(ChromePackage)

    /** Null when Chrome does not say. For the worker: it may have to start Chrome's process. */
    fun chromeUsesIt(): Boolean? = try {
        // Unstable, or Android ends this process too when Chrome's dies with the answer open.
        context.contentResolver.acquireUnstableContentProviderClient(ChromeSwitch)?.use { chrome ->
            chrome.query(ChromeSwitch, arrayOf(UsesAnother), null, null, null)?.use { answer ->
                // As text, because a number is read out of anything: 0 out of a word or an empty column.
                val said = if (answer.moveToFirst()) answer.getString(answer.getColumnIndexOrThrow(UsesAnother)) else null
                when (said) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
            }
        }
    } catch (_: Exception) {
        // Another application's code answers, and may throw anything: it did not say.
        null
    }

    /**
     * Another page once PassManager is chosen: Android may answer the request at once, showing nothing,
     * when the application that asks is chosen already.
     */
    @SuppressLint("InlinedApi") // Before Android 14 nothing opens for it, which is said where it is opened.
    fun androidSettings(): Intent = Intent(
        if (isOn) Settings.ACTION_CREDENTIAL_PROVIDER else Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
        Uri.fromParts("package", context.packageName, null),
    )

    /** Chrome's page "Autofill services". */
    fun chromeSettings(): Intent = Intent(Intent.ACTION_APPLICATION_PREFERENCES)
        .addCategory(Intent.CATEGORY_DEFAULT)
        .addCategory(Intent.CATEGORY_APP_BROWSER)
        .addCategory(Intent.CATEGORY_PREFERENCE)
        .setPackage(ChromePackage)
}

// Published for autofill services, and readable without a permission:
// https://android-developers.googleblog.com/2025/02/chrome-3p-autofill-services-update.html
private val ChromeSwitch =
    Uri.parse("content://$ChromePackage.AutofillThirdPartyModeContentProvider/autofill_third_party_mode")
private const val UsesAnother = "autofill_third_party_state"
