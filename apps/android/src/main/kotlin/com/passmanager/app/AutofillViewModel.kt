package com.passmanager.app

import android.app.Application
import android.content.Context
import android.service.autofill.Dataset
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passmanager.R
import com.passmanager.autofill.FillModel
import com.passmanager.autofill.Filling
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.SaveModel
import com.passmanager.autofill.Typed
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.AndroidFreshnessRecord
import com.passmanager.data.BiometricVaultKey
import com.passmanager.data.vaultFiles
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.items.BrandMarks
import com.passmanager.session.LastFailure
import com.passmanager.session.VaultAccess
import com.passmanager.ui.components.BrandMark
import com.passmanager.unlock.UnlockModel
import com.passmanager.unlock.UnlockWiring
import com.passmanager.vault.VaultSessionHolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * [AppModel]'s wiring with only what a browser's page needs (ADR-0005): a form filled, or what was
 * typed into one saved. The unlock, the lock and the window are the same for both. The session is
 * its own: the application's may be open or locked beside it, and two on one file are safe (ADR-0006).
 */
internal class AutofillViewModel(
    private val application: Application,
    /** The form to fill; null when something is to be saved. */
    form: LoginForm?,
    /**
     * Where vault work runs; a test passes one it can hold back. As in [AppModel] not `Default`, which
     * has a thread for each core: waiting for the vault's file while the application writes it keeps one.
     */
    worker: CoroutineDispatcher = Dispatchers.IO,
    /** What [PendingSave] gave for what is to be saved. */
    token: String? = null,
) : ViewModel() {

    enum class Phase { Locked, Open, Over }

    /** Receives the filled form. Set by each activity as it is built: a theme change builds another. */
    lateinit var onFilled: (Dataset) -> Unit

    /** Receives the sentence to leave with: what was typed is saved, or can't be any more. Set as [onFilled] is. */
    lateinit var onLeaveSaying: (said: String) -> Unit

    /** There is nothing left to do here. Set as [onFilled] is. */
    lateinit var onLeave: () -> Unit

    val sessions = VaultSessionHolder(
        vaultFiles(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )
    private val lastFailure = LastFailure()
    private val access = VaultAccess(
        sessions,
        lastFailure,
        viewModelScope,
        worker,
        onReplaced = ::onReplaced,
        // The screen was left by then: only leaving locks a vault with a change under way.
        saidLate = { onLeaveSaying(it) },
        onFailed = ::onFailed,
    )

    /** Taken here and not by the activity, which a theme change builds again: a token works once. */
    private val typed: Typed? = token?.let(PendingSave::take)

    /** Over from the start where there is nothing to unlock the vault for. */
    var phase by mutableStateOf(if (form == null && typed == null) Phase.Over else Phase.Locked)
        private set

    private val brands = BrandMarks(application::brandBundle)

    val fillModel: FillModel? = form?.let { page ->
        FillModel(access, page, brands::siteName, ::marksOf, onFill = { fill(page, it) })
    }

    val saveModel: SaveModel? = typed?.let { SaveModel(access, it, brands::siteName, ::marksOf, onDone = ::leaveSaying) }

    val unlockModel = UnlockModel(
        access,
        BiometricVaultKey(application),
        // No vault is made here, so without one there is nothing to stay for.
        UnlockWiring(onOpened = ::onOpened, onClosed = { onLeave() }),
    )

    /** Opening it repaired the file, so the application will not find it damaged and say so. */
    private val openedFromCopy: Boolean get() = sessions.session?.openedFromCopy == true

    private fun onOpened() {
        fun show() {
            phase = Phase.Open
            if (openedFromCopy) lastFailure.say(OpenedFromCopy)
        }
        fillModel?.load(::show)
        saveModel?.load(::show)
    }

    /**
     * Leaves with the sentence that says so: no lock screen stays here to show it. A turn later, since
     * [VaultAccess] says it only after this. A tap in between can take the sentence away, not the leaving.
     */
    private fun onReplaced() {
        viewModelScope.launch(Dispatchers.Main) { lastFailure.message?.let(onLeaveSaying) ?: onLeave() }
    }

    /**
     * The lock screen stays while the first load is under way. Where that fails it stays for good, so it
     * has to be true: over an open vault it takes no fingerprint. It shows the sentence, if there is one.
     */
    private fun onFailed() {
        if (phase == Phase.Locked && sessions.session != null) sessions.lock()
    }

    /** Where nothing was shown, the word about the copy has no other place. */
    private fun leaveSaying(said: String) =
        onLeaveSaying(if (phase == Phase.Locked && openedFromCopy) OpenedFromCopy else said)

    private fun marksOf(logins: List<VaultItem>): Map<ItemId, BrandMark> = brands.match(logins).byId

    private fun fill(form: LoginForm, filling: Filling) {
        val filled = filledForm(application, form, filling)
        if (filled == null) lastFailure.say("This login has nothing this form asks for.") else onFilled(filled)
    }

    /**
     * Ends the session, for good. Not back to [Phase.Locked]: the lock screen would ask for a
     * fingerprint while the activity is on its way out.
     */
    fun lock() {
        sessions.lock()
        // After the session, which waits for a change under way: that one still reads the password.
        typed?.erase()
        lastFailure.clear()
        phase = Phase.Over
    }
}

/**
 * What goes into the fields of [form], or null when [filling] has nothing for any of them. A field
 * it has nothing for is left as the page has it.
 */
internal fun filledForm(context: Context, form: LoginForm, filling: Filling): Dataset? {
    val username = form.username.takeIf { filling.username.isNotEmpty() }
    val passwords = form.passwords.takeUnless { filling.password.isEmpty }.orEmpty()
    if (username == null && passwords.isEmpty()) return null
    // Deprecated for the same reason as the row's own, in [lockedRow].
    @Suppress("DEPRECATION")
    return Dataset.Builder(RemoteViews(context.packageName, R.layout.autofill_row)).apply {
        if (username != null) setValue(username, AutofillValue.forText(filling.username))
        // Autofill takes text (ADR-0013 §4). It is made only for a page with a field to put it in.
        if (passwords.isNotEmpty()) {
            filling.password.reveal { text -> passwords.forEach { setValue(it, AutofillValue.forText(text)) } }
        }
    }.build()
}
