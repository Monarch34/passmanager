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
import com.passmanager.data.LockSetting
import com.passmanager.data.SecureClipboard
import com.passmanager.data.vaultFiles
import com.passmanager.items.EditorKey
import com.passmanager.items.ItemsModel
import com.passmanager.pairing.PairingModel
import com.passmanager.session.IdleLock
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
 * Builds the session holder and each feature's state holder, and holds the phase and the route stack
 * (ADR-0005). Only [Root] sees it.
 */
class AppModel @JvmOverloads constructor(
    application: Application,
    /** Not `Default`, which has a thread per core: a file a cloud never sends keeps one. */
    worker: CoroutineDispatcher = Dispatchers.IO,
    /** Tests pass the format's floor; the application never passes this. */
    createCost: Argon2Parameters = Argon2Parameters.Default,
    clipboardClearAfterMillis: Long = SecureClipboard.DefaultClearAfterMillis,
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
     * Here and not in a screen: the timer that takes a secret back outlives the screen that copied it.
     * [lock] leaves it alone, because the owner usually leaves to paste.
     */
    val clipboard = SecureClipboard(application, viewModelScope, clipboardClearAfterMillis)

    var phase by mutableStateOf(if (sessions.vaultExists) Phase.Locked else Phase.Empty)
        private set

    /** Kept over a lock: the owner left from the settings to turn autofill on, so the next unlock leads back there. */
    private var backToSettings = false

    private val lockSetting = LockSetting(application)

    val idle: IdleLock = IdleLock(
        lockSetting,
        viewModelScope,
        clockMillis,
        keepsWaiting = access::keepsWaiting,
        onIdle = {
            // Behind the file picker nobody sees the lock screen before they come back.
            val inFront = !awaitingPicker
            lock()
            if (inFront) unlockModel.waitForOwner()
        },
    )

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
        lockSetting,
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
            onOlder = {
                backToSettings = false
                idle.start()
            },
            onOlderGone = idle::stop,
        ),
    )

    /** Told about every lock before the key goes ([lock]). */
    val pairing: PairingModel = PairingModel.forApplication(
        application,
        viewModelScope,
        vault = { itemsModel.items },
        countAttachments = { item, found -> itemsModel.attachments(item) { found(it.size) } },
        onUse = idle::used,
    )

    /** The screens on top of the list, oldest first. Nothing typed or secret in it, and cleared by [lock]. */
    private val stack = mutableStateListOf<Route>()

    val route: Route get() = stack.lastOrNull() ?: Route.Vault

    val canGoBack: Boolean get() = stack.isNotEmpty()

    /** Here and in [back] the failure on screen goes: it is about the screen it was said on (R-FLOW-10). */
    fun open(route: Route) {
        lastFailure.clear()
        // An editor is open once: asked for again, it comes to the front with what is in it.
        if (route is Route.Editor) stack.remove(route)
        if (route == Route.Vault) stack.clear() else stack.add(route)
        settle()
    }

    /** False when there is nowhere to go back to. */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        lastFailure.clear()
        stack.removeAt(stack.lastIndex)
        settle()
        return true
    }

    /** Lets go of the drafts of editors that left the stack, and of a picked backup once the settings did. */
    private fun settle() {
        backToSettings = false
        if (Route.Settings !in stack) settingsModel.discardImport()
        itemsModel.editors.keep(
            stack.filterIsInstance<Route.Editor>()
                .mapTo(HashSet()) { EditorKey(it.id, it.startAs, it.forBank, it.title) },
        )
    }

    /** The owner did something on this phone. */
    fun used() {
        idle.used()
        pairing.ownerIsHere()
    }

    val awaitingPicker: Boolean get() = access.awaitingPicker

    /** The Lock button. A tap means this application has focus, so only our own secret is taken off the clipboard. */
    fun lockByOwner() {
        clipboard.clearIfStillOurs()
        lock()
    }

    /** Touched again after another application, which in split screen leaves the vault open. */
    fun returned() = itemsModel.refresh()

    /** The application is going off the screen; [lock] follows once it is gone. */
    fun leaving() {
        if (!awaitingPicker) pairing.leaving()
    }

    fun lock() {
        // First, while there is still a session: the desktop is told to forget what it was shown.
        pairing.vaultLocked()
        idle.stop()
        sessions.lock()
        unlockModel.ownerLeft()
        lastFailure.clear()
        stack.clear()
        closed()
    }

    private fun onOpened() {
        idle.start()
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

    private fun closed() {
        phase = if (sessions.vaultExists) Phase.Locked else Phase.Empty
        if (phase == Phase.Empty) backToSettings = false
    }

    override fun onCleared() {
        itemsModel.editors.keep(emptySet())
        pairing.disconnect()
    }
}

/** The logo bundle, which the build adds to the assets. */
internal fun Context.brandBundle(): String = assets.open("brands.tsv").use { it.readBytes().decodeToString() }

/** Said by whichever screen opened the vault: opening repairs the file, so the next one finds no damage. */
internal const val OpenedFromCopy =
    "The vault's file was damaged, so its second copy was opened. Make a new backup to be safe."
