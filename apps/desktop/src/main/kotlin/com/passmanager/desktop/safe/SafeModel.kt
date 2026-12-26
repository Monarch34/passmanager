package com.passmanager.desktop.safe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.safe.data.ChosenFiles
import com.passmanager.desktop.safe.items.ItemsModel
import com.passmanager.desktop.safe.session.LastOutcome
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.desktop.safe.settings.SafeSettingsModel
import com.passmanager.desktop.safe.settings.TransferModel
import com.passmanager.desktop.safe.unlock.UnlockModel
import com.passmanager.vault.BlobFileStore
import com.passmanager.vault.FreshnessRecord
import com.passmanager.vault.VaultFileStore
import com.passmanager.vault.VaultSession
import com.passmanager.vault.VaultSessionHolder
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.swing.Swing

/**
 * The local safe, put together: one holder for the open vault, and one state holder for each
 * feature that uses it. It is what the phone's `AppModel` is to the phone (ADR-0005 M8), so no
 * screen receives it; [SafeShell] hands each its own part.
 *
 * What a vault holds and what changing it means is `core:vault`'s. What is decided here is only
 * whether the safe is open.
 */
class SafeModel(
    store: VaultFileStore,
    blobs: BlobFileStore,
    /** What this machine remembers about each vault it opened (ADR-0014 §3). */
    freshness: FreshnessRecord,
    clipboard: SecureClipboard,
    /** Where a backup is while it is neither here nor there. */
    transferFolder: File,
    kdf: Argon2Parameters = Argon2Parameters.Default,
    exportKdf: Argon2Parameters = Argon2Parameters.Export,
    worker: CoroutineDispatcher = Dispatchers.Default,
    /** The AWT event thread, because that is the thread Compose Desktop composes on. */
    main: CoroutineDispatcher = Dispatchers.Swing,
    clock: () -> Long = System::currentTimeMillis,
    maxImportBytes: Int = VaultSession.MaxImportBytes,
) {

    enum class Phase { Empty, Locked, Unlocked }

    private val scope = CoroutineScope(SupervisorJob() + main)
    private val sessions = VaultSessionHolder(store, blobs, freshness)
    private val access = VaultAccess(sessions, scope, worker, clock, onReplaced = ::lock)
    private val chosen = ChosenFiles()

    var phase by mutableStateOf(if (sessions.vaultExists) Phase.Locked else Phase.Empty)
        private set

    val isOpen: Boolean get() = phase == Phase.Unlocked

    /** Whether there is a key to lose: an open vault, or an older copy that waits for the owner's answer (ADR-0014 §3). */
    val holding: Boolean get() = isOpen || unlocking.olderCopy != null

    val outcome: LastOutcome = access.outcome
    val navigation = SafeNavigation()
    val entries = ItemsModel(access, clipboard, chosen)
    val settings =
        SafeSettingsModel(
            access,
            kdf,
            TransferModel(access, exportKdf, transferFolder, maxImportBytes, chosen, onImported = ::restored),
        )
    val unlocking = UnlockModel(access, kdf, onOpened = ::opened, onClosed = ::closed)

    /** Every feature lets go of what it holds of the open vault, and then the key goes. */
    fun lock() {
        sessions.lock()
        outcome.clear()
        // Where the owner was is a fact about an open vault: unlocking lands on the list, not on
        // the entry that was open when somebody else sat down.
        navigation.clear()
        closed()
    }

    /**
     * Locks and stops the background work, but for a file being written where the owner chose:
     * the process ends after this, and would end that halfway. The model is spent afterwards.
     */
    fun close() {
        lock()
        scope.cancel()
        chosen.close()
    }

    private fun restored() {
        entries.restored()
        navigation.restored()
    }

    private fun opened() {
        entries.reload()
        phase = Phase.Unlocked
        if (sessions.session?.openedFromCopy == true) {
            outcome.refuse("The safe's file was damaged, so its second copy was opened. Make a new backup to be safe.")
        } else {
            settings.transfer.sayIfCutOff()
        }
    }

    private fun closed() {
        phase = if (sessions.vaultExists) Phase.Locked else Phase.Empty
    }
}
