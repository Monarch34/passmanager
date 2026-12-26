package com.passmanager.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import com.passmanager.crypto.Secret
import com.passmanager.data.AutofillSetting
import com.passmanager.data.BiometricVaultKey
import com.passmanager.session.Refusal
import com.passmanager.session.VaultAccess
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.settings.transfer.PendingExport
import com.passmanager.settings.transfer.TransferModel
import com.passmanager.vault.ImportPreview
import com.passmanager.vault.VaultSession
import java.io.File
import javax.crypto.Cipher
import kotlinx.coroutines.Job

/** Whether this phone can offer biometric unlock, as the settings screen tells it. */
enum class BiometricSupport { Ready, NotEnrolled, Missing }

/**
 * The two switches that decide whether PassManager fills in Chrome, neither of them ours. [on] is
 * Android's: PassManager is its autofill service. [inChrome] is Chrome's, null when it is not known.
 */
data class AutofillState(val on: Boolean, val hasChrome: Boolean, val inChrome: Boolean?)

/**
 * Settings (ADR-0005 M5): the second way in, the passphrase, and the copy that leaves the
 * phone. Export and import are [TransferModel]'s; this forwards to it.
 */
class SettingsModel(
    private val access: VaultAccess,
    resolver: ContentResolver,
    /** Where a backup is while it is neither here nor there. */
    transferFolder: File,
    private val biometrics: BiometricVaultKey,
    private val autofill: AutofillSetting,
    /** An import changed the vault's entries. */
    onImported: () -> Unit,
    /** The application is being left for one of the two pages that decide about autofill. */
    private val onAutofillPage: () -> Unit,
    maxImportBytes: Int = VaultSession.MaxImportBytes,
) {
    private val sessions = access.sessions
    private val failure = access.failure

    private val transfer = TransferModel(resolver, access, transferFolder, maxImportBytes, onImported)

    val biometricSupport: BiometricSupport
        get() = when (biometrics.availability()) {
            BiometricVaultKey.Availability.Ready -> BiometricSupport.Ready
            BiometricVaultKey.Availability.NotEnrolled -> BiometricSupport.NotEnrolled
            BiometricVaultKey.Availability.NoHardware, BiometricVaultKey.Availability.Unavailable ->
                BiometricSupport.Missing
        }

    val biometricsEnabled: Boolean get() = biometrics.isEnabled()

    val failureMessage: String? get() = failure.message

    /** Goes up with every failure, the same sentence again included. */
    val failures: Int get() = failure.count

    fun dismissFailure() {
        failure.clear()
    }

    /** Set while a key is being derived, here or by another feature, or a backup is on its way in or out. */
    val busy: Boolean get() = access.deriving || fetchingBackup || savingBackup || restoringBackup

    val fetchingBackup: Boolean get() = transfer.fetching

    val savingBackup: Boolean get() = transfer.writing

    val restoringBackup: Boolean get() = transfer.restoring

    /**
     * A cipher to authenticate before storing the vault key, or null if there is no open
     * vault to store. The caller shows the prompt and returns the authenticated cipher to
     * [completeEnableBiometrics].
     */
    fun cipherToEnableBiometrics(): Cipher? =
        if (sessions.session == null) null else runCatching { biometrics.cipherForStoring() }.getOrNull()

    fun completeEnableBiometrics(cipher: Cipher) {
        // The exception's message is not passed on (R-FLOW-11): one raised while storing a key
        // can name a path, and is written for a log.
        try {
            val open = sessions.session ?: error("the vault is locked")
            open.useVaultKey { key -> biometrics.store(cipher, key.toByteArray()) }
        } catch (_: Exception) {
            failure.say("Biometric unlock couldn't be turned on. Your passphrase still works.")
        }
    }

    fun disableBiometrics() {
        biometrics.remove()
    }

    fun biometricFailed(message: String?) {
        if (message != null) failure.say(message)
    }

    /** What is known without asking Chrome; null on a phone that has no autofill. */
    fun autofillState(): AutofillState? {
        if (!autofill.isSupported) return null
        val on = autofill.isOn
        val hasChrome = autofill.hasChrome
        // Chrome goes on naming another service after Android has dropped it, until it is started anew.
        return AutofillState(on, hasChrome, inChrome = if (hasChrome && !on) false else null)
    }

    /** [show]s [autofillState] at once, and again when Chrome has answered. */
    fun readAutofill(show: (AutofillState?) -> Unit): Job? {
        val state = autofillState()
        show(state)
        if (state == null || !state.on || !state.hasChrome) return null
        return access.read(failed = null, work = autofill::chromeUsesIt) { show(state.copy(inChrome = it)) }
    }

    /** Has [start] open Android's page. The vault locks behind it, as whenever the application is left. */
    fun openAutofillPage(start: (Intent) -> Unit) = open(
        autofill.androidSettings(),
        start,
        refused = "Android's page didn't open. Look for the autofill service in your phone's settings.",
    )

    /** [openAutofillPage] for Chrome's. */
    fun openChromePage(start: (Intent) -> Unit) = open(
        autofill.chromeSettings(),
        start,
        refused = "Chrome's page didn't open. In Chrome, open Settings, then Autofill services.",
    )

    private fun open(page: Intent, start: (Intent) -> Unit, refused: String) {
        failure.clear()
        try {
            start(page)
            onAutofillPage()
        } catch (_: ActivityNotFoundException) {
            failure.say(refused)
        } catch (_: SecurityException) {
            failure.say(refused)
        }
    }

    fun pickerOpened() = access.pickerOpened()

    fun pickerClosed() = access.pickerClosed()

    /**
     * Replaces the passphrase. [onChanged] runs once it is replaced, so the screen can say so
     * rather than leaving the user to guess whether several seconds of waiting meant anything.
     */
    fun changePassphrase(current: String, next: String, onChanged: () -> Unit) {
        val open = sessions.session ?: return
        access.derive(
            failed = "The passphrase couldn't be changed. Your current one still opens the vault.",
            work = {
                val changed = Secret.ofUtf8(current).use { a -> Secret.ofUtf8(next).use { b -> open.changePassphrase(a, b) } }
                if (!changed) throw Refusal("That isn't your current passphrase.")
            },
            changes = true,
        ) { onChanged() }
    }

    // ── Leaving the device, and coming back ─────────────────────────────────

    /** An export, waiting for the user to choose where it goes. */
    val pendingExport: PendingExport? get() = transfer.pendingExport

    /** What an import that has been read would do, waiting to be agreed to or refused. */
    val importPreview: ImportPreview? get() = transfer.importPreview

    fun export(passphrase: String) = transfer.export(passphrase)

    fun writeExport(uri: Uri, onSaved: () -> Unit) = transfer.writeExport(uri, onSaved)

    fun discardExport() = transfer.discardExport()

    fun pickImport(uri: Uri) = transfer.pickImport(uri)

    /** A backup was picked and can be opened with its passphrase, which is asked for now. */
    val asksImportPassphrase: Boolean get() = transfer.asksPassphrase

    val importPassphraseProblem: String? get() = transfer.passphraseProblem

    fun readImport(passphrase: String) = transfer.readImport(passphrase)

    fun applyImport(onRestored: () -> Unit) = transfer.applyImport(onRestored)

    fun discardImport() = transfer.discardImport()

    fun sayIfRestoreWasCutOff() = transfer.sayIfCutOff()

    /** The cost an import file asks for, above this app's exports, while the owner decides. */
    val importCost: Argon2Parameters? get() = transfer.askedCost

    fun agreeToImportCost() = transfer.agreeToCost()

    fun refuseImportCost() = transfer.refuseCost()
}
