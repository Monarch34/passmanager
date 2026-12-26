package com.passmanager.desktop.safe.settings

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.safe.session.Refusal
import com.passmanager.desktop.safe.session.VaultAccess

class SafeSettingsModel(
    private val access: VaultAccess,
    private val kdf: Argon2Parameters,
    val transfer: TransferModel,
) {
    /** During a restore too: a new passphrase would stop it, since its attachments are wrapped for the safe as it was. */
    val busy: Boolean get() = transfer.busy

    val failure: String? get() = access.outcome.failure

    fun dismissFailure() = access.outcome.clear()

    fun changePassphrase(current: String, next: String, onChanged: () -> Unit) {
        val open = access.sessions.session ?: return
        access.derive(
            failed = "The passphrase couldn't be changed. Your current one still opens the safe.",
            work = {
                val changed = Secret.ofUtf8(current).use { a -> Secret.ofUtf8(next).use { b -> open.changePassphrase(a, b, kdf) } }
                if (!changed) throw Refusal("That isn't your current passphrase.")
            },
            changes = true,
        ) {
            access.outcome.tell("Passphrase changed.")
            onChanged()
        }
    }
}
