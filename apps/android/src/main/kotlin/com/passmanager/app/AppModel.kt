package com.passmanager.app

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.AndroidFreshnessRecord
import com.passmanager.data.AutofillSetting
import com.passmanager.data.BiometricVaultKey
import com.passmanager.data.SecureClipboard
import com.passmanager.data.vaultFiles
import com.passmanager.items.EditorKey
import com.passmanager.items.ItemsModel
import com.passmanager.pairing.PairingModel
import com.passmanager.session.LastFailure
import com.passmanager.session.VaultAccess
import com.passmanager.settings.SettingsModel
import com.passmanager.unlock.UnlockModel
import com.passmanager.unlock.UnlockWiring
import com.passmanager.vault.VaultSession
import com.passmanager.vault.VaultSessionHolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The application's wiring and where the owner is (ADR-0005): it builds the session holder and
 * each feature's state holder by plain constructor passing, and holds the phase and the route
 * stack. [Root] hands each screen its own feature's holder; no screen is given this.
 *
 * A `ViewModel` rather than something the `Application` holds, so all of it — the holder of
 * the open vault included — lasts as long as the activity's screen and no longer: it survives
 * a rotation, and it is gone once the activity is finished.
 */
class AppModel @JvmOverloads constructor(
    application: Application,
    /**
     * Where vault work runs; a test passes an immediate dispatcher. Not `Default`, which has a thread
     * for each core: a file a cloud never sends keeps one, long after the owner gave it up.
     */
    worker: CoroutineDispatcher = Dispatchers.IO,
    /**
     * Key-derivation cost for creating a vault. Tests pass the format's floor so UI flows
     * finish in milliseconds; the application never passes this parameter.
     */
    createCost: Argon2Parameters = Argon2Parameters.Default,
    /**
     * How long a copied secret stays on the clipboard. Tests pass a short interval so device
     * flows do not wait half a minute; production keeps [SecureClipboard.DefaultClearAfterMillis].
     */
    clipboardClearAfterMillis: Long = SecureClipboard.DefaultClearAfterMillis,
    /** The largest file an import reads. Tests pass a small one; the application never does. */
    maxImportBytes: Int = VaultSession.MaxImportBytes,
    clockMillis: () -> Long = SystemClock::elapsedRealtime,
) : AndroidViewModel(application) {

    enum class Phase { Empty, Locked, Unlocked }

    private val sessions = VaultSessionHolder(
        vaultFiles(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )
    private val biometrics = BiometricVaultKey(application)
    private val lastFailure = LastFailure()
    private val access = VaultAccess(sessions, lastFailure, viewModelScope, worker, onReplaced = ::lock)

    /**
     * Here rather than remembered by a screen, because the timer that takes a copied secret
     * back has to outlive the screen that copied it: `viewModelScope` lasts until the
     * activity is finished, where a composition's scope ends with the detail screen.
     *
     * [lock] deliberately does not touch it. Leaving the application locks the vault, and
     * the usual reason for leaving straight after a copy is to paste.
     */
    val clipboard = SecureClipboard(application, viewModelScope, clipboardClearAfterMillis)

    var phase by mutableStateOf(if (sessions.vaultExists) Phase.Locked else Phase.Empty)
        private set

    /**
     * The one thing kept over a lock: the application was left from the settings for one of the two
     * pages that turn autofill on, and the next unlock leads back there, where the other one waits.
     */
    private var backToSettings = false

    val itemsModel = ItemsModel(
        access,
        application.contentResolver,
        clipboard,
        brandBundle = application::brandBundle,
    )

    val settingsModel = SettingsModel(
        access,
        application.contentResolver,
        application.noBackupFilesDir,
        biometrics,
        AutofillSetting(application),
        onImported = itemsModel::restored,
        onAutofillPage = { backToSettings = true },
        maxImportBytes = maxImportBytes,
    )

    val unlockModel = UnlockModel(
        access,
        biometrics,
        UnlockWiring(
            createCost = createCost,
            clockMillis = clockMillis,
            onOpened = ::onOpened,
            onClosed = ::closed,
            onOlder = { backToSettings = false },
        ),
    )

    /**
     * The desktop link. It reads the unlocked vault through the entries, which are empty
     * whenever the vault is locked, and it is told about every lock before the key goes ([lock]).
     */
    val pairing: PairingModel = PairingModel.forApplication(
        application,
        viewModelScope,
        vault = { itemsModel.items },
        countAttachments = { item, found -> itemsModel.attachments(item) { found(it.size) } },
    )

    // ── Where the owner is ──────────────────────────────────────────────────

    /**
     * The screens on top of the list, oldest first.
     *
     * Held here rather than in the composition because Back has to be answered in one place and
     * because a rotation must not throw the owner out of an entry — and cleared by [lock] and
     * by starting over, because where somebody was is a fact about an open vault.
     *
     * A route names an entry by its identifier and nothing else. Nothing typed and nothing
     * secret lives here: what an open editor holds is [ItemsModel]'s draft, let go of the moment
     * the editor leaves this stack ([settle]) and when the vault locks, so a half-written
     * password never outlives the key.
     */
    private val stack = mutableStateListOf<Route>()

    /** What to draw: the list, or whatever is on top of it. */
    val route: Route get() = stack.lastOrNull() ?: Route.Vault

    /** True while there is somewhere to go back to. */
    val canGoBack: Boolean get() = stack.isNotEmpty()

    /**
     * Opens [route]. Here and in [back] the failure on screen goes (R-FLOW-10): it is about the
     * screen it was said on, and carried to the next a sentence about a passphrase change would
     * sit over the list as if the list had failed. One the lock screen shows is said after the
     * lock, which moves neither way.
     */
    fun open(route: Route) {
        lastFailure.clear()
        // An editor is open once: asked for again, it comes to the front with what is in it.
        if (route is Route.Editor) stack.remove(route)
        if (route == Route.Vault) stack.clear() else stack.add(route)
        settle()
    }

    /** Goes back one screen. False when there is nowhere to go, which Back then means literally. */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        lastFailure.clear()
        stack.removeAt(stack.lastIndex)
        settle()
        return true
    }

    /**
     * An editor no longer on the stack has closed, by Save, Discard or Back alike (R-FLOW-12). Without
     * the settings on it, nobody waits for the backup that was picked there (R-IMPORT-07).
     */
    private fun settle() {
        backToSettings = false
        if (Route.Settings !in stack) settingsModel.discardImport()
        itemsModel.editors.keep(
            stack.filterIsInstance<Route.Editor>()
                .mapTo(HashSet()) { EditorKey(it.id, it.startAs, it.forBank, it.title) },
        )
    }

    /** See [VaultAccess.awaitingPicker]. */
    val awaitingPicker: Boolean get() = access.awaitingPicker

    /**
     * The Lock button (R-CLIPBOARD-02). A copied secret is taken back first, if the clipboard still
     * holds it: a tap means this application has focus, so the check is exact and nobody
     * else's clip is touched. [lock] alone leaves the clipboard to its timer, because it also
     * runs when the owner leaves for the application the secret was copied for.
     */
    fun lockByOwner() {
        clipboard.clearIfStillOurs()
        lock()
    }

    /** The application is going off the screen; [lock] follows once it is gone. */
    fun leaving() {
        if (!awaitingPicker) pairing.leaving()
    }

    fun lock() {
        // First, while there is still a session to speak through: the desktop is told to
        // forget what it was shown, and the link ends. A paired desktop must not outlive
        // the key any more than an export does.
        pairing.vaultLocked()
        // What each feature holds of the open vault — the entries, an export, a half-agreed
        // import — is let go of on the holder's lock event, before the key goes.
        sessions.lock()
        lastFailure.clear()
        // Where the owner was is a fact about an open vault. It goes with the key: coming back
        // to a locked vault and unlocking it lands on the list, not on the entry that was open
        // when somebody else picked the phone up. [backToSettings] is the one exception.
        stack.clear()
        closed()
    }

    private fun onOpened() {
        itemsModel.reload {
            phase = Phase.Unlocked
            if (sessions.session?.openedFromCopy == true) {
                lastFailure.say(OpenedFromCopy)
            } else {
                settingsModel.sayIfRestoreWasCutOff()
                if (backToSettings) stack.add(Route.Settings)
            }
            backToSettings = false
        }
    }

    /** There is nothing to unlock before the first vault, or after starting over (R-FLOW-28). */
    private fun closed() {
        phase = if (sessions.vaultExists) Phase.Locked else Phase.Empty
        if (phase == Phase.Empty) backToSettings = false
    }

    /** The activity is gone for good, not merely stopped: nothing should be left dialling. */
    override fun onCleared() {
        itemsModel.editors.keep(emptySet())
        pairing.disconnect()
    }
}

/** The logo bundle `tools/brands` writes to core/design/brands, which the build adds to the assets. */
internal fun Context.brandBundle(): String = assets.open("brands.tsv").use { it.readBytes().decodeToString() }

/** Said by whichever screen opened the vault, because opening it repairs the file (R-VAULT-19). */
internal const val OpenedFromCopy =
    "The vault's file was damaged, so its second copy was opened. Make a new backup to be safe."
