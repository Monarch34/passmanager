package com.passmanager.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.data.AutofillSetting
import com.passmanager.data.BiometricVaultKey
import com.passmanager.data.LockSetting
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

enum class BiometricSupport { Ready, NotEnrolled, Missing }

/** [on]: PassManager is Android's autofill service. [inChrome]: Chrome uses it, null when that is not known. */
data class AutofillState(val on: Boolean, val hasChrome: Boolean, val inChrome: Boolean?)

class SettingsModel(
    private val access: VaultAccess,
    resolver: ContentResolver,
    /** Where a backup is while it is neither here nor there. */
    transferFolder: File,
    private val biometrics: BiometricVaultKey,
    private val autofill: AutofillSetting,
    private val lock: LockSetting,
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

    val busy: Boolean get() = access.deriving || fetchingBackup || savingBackup || restoringBackup

    val fetchingBackup: Boolean get() = transfer.fetching

    val savingBackup: Boolean get() = transfer.writing

    val restoringBackup: Boolean get() = transfer.restoring

    /** In minutes; 0 for never. */
    val lockChoices: List<Int> get() = LockSetting.Choices

    // Read when the settings are opened, not when the application starts.
    private val lockAfter by lazy { mutableIntStateOf(lock.minutes) }

    val lockAfterMinutes: Int get() = lockAfter.intValue

    fun lockAfter(minutes: Int) {
        lock.minutes = minutes
        lockAfter.intValue = minutes
    }

    /** Null when there is none to give. The caller authenticates it, then calls [completeEnableBiometrics]. */
    fun cipherToEnableBiometrics(): Cipher? =
        if (sessions.session == null) null else runCatching { biometrics.cipherForStoring() }.getOrNull()

    fun completeEnableBiometrics(cipher: Cipher) {
        // The exception's own message is not shown: it can name a path (R-FLOW-11).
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

    /** The vault locks behind the page, as whenever the application is left. */
    fun openAutofillPage(start: (Intent) -> Unit) = open(
        autofill.androidSettings(),
        start,
        refused = "Android's page didn't open. Look for the autofill service in your phone's settings.",
    )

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

    /** Attachments that no entry can show (R-ATTACH-12). */
    var unreadableAttachments by mutableIntStateOf(0)
        private set

    fun countUnreadableAttachments() {
        val open = sessions.session ?: return
        access.read(failed = null, work = open::unreadableAttachments, inTurn = true) { unreadableAttachments = it }
    }

    fun removeUnreadableAttachments(onRemoved: () -> Unit) {
        val open = sessions.session ?: return
        val failed = "The unreadable attachments couldn't be removed. Try again."
        access.change(failed, work = open::removeUnreadableAttachments) {
            unreadableAttachments = it
            if (it == 0) onRemoved() else failure.say(failed)
        }
    }

    val pendingExport: PendingExport? get() = transfer.pendingExport

    val importPreview: ImportPreview? get() = transfer.importPreview

    fun export(passphrase: String) = transfer.export(passphrase)

    fun writeExport(uri: Uri, onSaved: () -> Unit) = transfer.writeExport(uri, onSaved)

    fun discardExport() = transfer.discardExport()

    fun pickImport(uri: Uri) = transfer.pickImport(uri)

    val asksImportPassphrase: Boolean get() = transfer.asksPassphrase

    val importPassphraseProblem: String? get() = transfer.passphraseProblem

    fun readImport(passphrase: String) = transfer.readImport(passphrase)

    fun applyImport(onRestored: () -> Unit) = transfer.applyImport(onRestored)

    fun discardImport() = transfer.discardImport()

    fun sayIfRestoreWasCutOff() = transfer.sayIfCutOff()

    /** What a picked file asks for above this app's own exports, while the owner decides. */
    val importCost: Argon2Parameters? get() = transfer.askedCost

    fun agreeToImportCost() = transfer.agreeToCost()

    fun refuseImportCost() = transfer.refuseCost()
}
