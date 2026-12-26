package com.passmanager.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillContext
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.widget.RemoteViews
import com.passmanager.R
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.Typed
import com.passmanager.autofill.findLoginForm
import com.passmanager.autofill.textOf
import com.passmanager.autofill.toFormNodes
import com.passmanager.data.Browsers
import com.passmanager.data.vaultFiles
import com.passmanager.domain.item.SecretText
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Android calls it for the fields of other applications, without the owner having opened this one: it
 * opens no vault and writes no log. What is to be saved waits in [PendingSave] until the vault is unlocked.
 */
class PassManagerAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        callback.onSuccess(fillResponse(request.fillContexts))
    }

    /** Null when there is no row to offer. Only the last context is the screen as it is now. */
    internal fun fillResponse(contexts: List<FillContext>): FillResponse? {
        if (!vaultFiles(this).exists()) return null
        val form = contexts.lastOrNull()?.let(::loginForm) ?: return null
        return lockedRow(this, form)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val typed = typedInto(request.fillContexts)
        if (typed == null) callback.onSuccess() else callback.onSuccess(saveScreen(this, PendingSave.hold(typed)))
    }

    /** Null when there is nothing to save. */
    private fun typedInto(contexts: List<FillContext>): Typed? {
        val page = contexts.lastOrNull() ?: return null
        val form = loginForm(page) ?: return null
        val first = form.passwords.firstOrNull() ?: return null
        val texts = page.structure.textOf((form.passwords + form.chosen).toSet())
        val unclear = form.chosen.lastOrNull()?.takeIf { form.isLastUnclear }
        val password = when {
            // Digits alone under a password that is more than digits are a code.
            unclear != null && texts[unclear].isCode() && !texts[first].isDigits() -> first
            // Two texts that differ are no password and its repeat.
            unclear != null && texts[unclear] != texts[first] -> unclear
            else -> form.chosen.firstOrNull() ?: first
        }
        // Above a password being chosen, on a page that changes one.
        val old = first.takeIf { it != password }
        val typed = texts[password].orEmpty()
        if (typed.isEmpty()) return null
        // A sign-in split in two has its username on the page before. Android lists earlier pages in no
        // order of time, but numbers its requests in one.
        val username = (listOf(page) + contexts.sortedByDescending { it.requestId })
            .firstNotNullOfOrNull { usernameIn(it, form.host) }
        return Typed(form.host, username.orEmpty(), SecretText.of(typed), old = SecretText.of(texts[old].orEmpty()))
    }

    private fun String?.isDigits(): Boolean = orEmpty().let { it.isNotEmpty() && it.all(Char::isDigit) }

    /** Digits, also in groups with spaces or dashes between them. A password can look like that too: a date. */
    private fun String?.isCode(): Boolean = orEmpty().filterNot { it.isWhitespace() || it == '-' }.isDigits()

    /** Null where the page has no box for one, or an empty one. */
    private fun usernameIn(page: FillContext, host: String): String? {
        val field = loginForm(page)?.takeIf { it.host == host }?.username ?: return null
        return page.structure.textOf(setOf(field))[field]?.trim()?.ifEmpty { null }
    }

    /** Null unless a known browser shows a login form. */
    private fun loginForm(context: FillContext): LoginForm? {
        val structure = context.structure
        if (!Browsers(packageManager).isKnown(structure.activityComponent.packageName)) return null
        return findLoginForm(structure.toFormNodes())
    }
}

/** One row with no value for any field: tapping it leads to the unlock screen. */
internal fun lockedRow(context: Context, form: LoginForm): FillResponse {
    // Deprecated in Android 13; Android 12 does not have its replacement.
    @Suppress("DEPRECATION")
    val dataset = Dataset.Builder(RemoteViews(context.packageName, R.layout.autofill_row)).apply {
        (listOfNotNull(form.username) + form.passwords).forEach { setValue(it, null) }
        setAuthentication(unlockScreen(context, form))
    }.build()
    return FillResponse.Builder().addDataset(dataset).setSaveInfo(saveInfo(form)).build()
}

private fun saveInfo(form: LoginForm): SaveInfo {
    val username = listOfNotNull(form.username)
    if (form.passwords.isEmpty()) {
        // The first page of a split sign-in. Android asks nothing here, and hands over what was typed
        // together with the password's page.
        return SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_USERNAME, username.toTypedArray())
            .setFlags(SaveInfo.FLAG_DELAY_SAVE)
            .build()
    }
    val required = form.chosen.ifEmpty { form.passwords }
    val named = if (username.isEmpty()) 0 else SaveInfo.SAVE_DATA_TYPE_USERNAME
    return SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD or named, required.toTypedArray())
        // The required ones too: Android compares those with its latest picture of the page, which has the
        // typed password in it once a field under it was touched; an optional one with what was filled.
        .setOptionalIds((username + form.passwords + form.chosen).distinct().toTypedArray())
        .build()
}

// Android keeps a PendingIntent after the process that made it has died, and hands the same one,
// old extras and all, to whoever asks with the same request code. So the count starts anywhere.
private val requestCodes = AtomicInteger(Random.nextInt())

private fun unlockScreen(context: Context, form: LoginForm): IntentSender {
    val intent = Intent(context, AutofillActivity::class.java)
        .putExtra(AutofillActivity.ExtraHost, form.host)
        .putExtra(AutofillActivity.ExtraKind, form.kind.name)
        .putParcelableArrayListExtra(AutofillActivity.ExtraPasswords, ArrayList(form.passwords))
        // All put even when there is none: a key left out is one the sender could supply.
        .putExtra(AutofillActivity.ExtraUsername, form.username)
        .putExtra(AutofillActivity.ExtraLimit, form.limit ?: 0)
        .putExtra(AutofillActivity.ExtraToken, null as String?)
    // Mutable because Android fills an authentication intent in as it sends it. Where both have an extra
    // ours stays, and every one the screen reads is set here, as is the component.
    return PendingIntent
        .getActivity(context, requestCodes.getAndIncrement(), intent, PendingIntent.FLAG_MUTABLE)
        .intentSender
}

/** Immutable: Android opens this one as it is. */
private fun saveScreen(context: Context, token: String): IntentSender = PendingIntent.getActivity(
    context,
    requestCodes.getAndIncrement(),
    Intent(context, AutofillActivity::class.java).putExtra(AutofillActivity.ExtraToken, token),
    PendingIntent.FLAG_IMMUTABLE,
).intentSender
