package com.passmanager.unlock

import android.os.SystemClock
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.BuildConfig
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.BiometricVaultKey
import com.passmanager.session.Refusal
import com.passmanager.session.VaultAccess
import com.passmanager.vault.UnlockResult
import java.util.WeakHashMap
import javax.crypto.Cipher

class UnlockWiring(
    /** Tests pass the format's floor; the application keeps the default. */
    val createCost: Argon2Parameters = Argon2Parameters.Default,
    val clockMillis: () -> Long = SystemClock::elapsedRealtime,
    val onOpened: () -> Unit,
    /** No vault is open, and there may be none at all. */
    val onClosed: () -> Unit,
    /** What was unlocked is an older copy, and the owner is asked whether to open it. */
    val onOlder: () -> Unit = {},
    /** It was let go of, or is being opened. */
    val onOlderGone: () -> Unit = {},
)

/** Creates a vault, opens it with a passphrase or a stored key, and starts over. */
class UnlockModel(
    private val access: VaultAccess,
    private val biometrics: BiometricVaultKey,
    private val wiring: UnlockWiring,
) {
    private val sessions = access.sessions
    private val failure = access.failure

    val biometricsEnabled: Boolean get() = biometrics.isEnabled()

    val failureMessage: String? get() = failure.message

    /** [failureMessage] when it is about the passphrase, which is said at its field. */
    val passphraseProblem: String? get() = failureMessage.takeIf { it == WrongPassphrase }

    /** The screens shake each time it goes up. */
    val refusals: Int get() = failure.count

    /** While a key is derived, here or by another feature. */
    val busy: Boolean get() = access.deriving

    /**
     * What was opened is older than what this phone last opened (ADR-0014 §3). Nothing is written until the
     * owner decides; leaving the app refuses it.
     */
    var olderCopy by mutableStateOf<UnlockResult.Older?>(null)
        private set

    private var nobodyHere = false

    /**
     * It locked because nobody used it. A prompt at once would run out unanswered, and a face in view would
     * open the vault again.
     */
    fun waitForOwner() {
        nobodyHere = true
    }

    /** Coming back is then an arrival like any other. */
    fun ownerLeft() {
        nobodyHere = false
    }

    /** Whether the lock screen asks for the fingerprint by itself. Not over a sentence: opening the vault takes it away. */
    val asksAtOnce: Boolean get() = !nobodyHere && biometricsEnabled && olderCopy == null && failureMessage == null

    /**
     * The session holder's ticket when each cipher was handed out. For each, not only the last: a finger
     * accepted as the application was left may arrive once it is back, after the next cipher was handed out.
     */
    private val handedOut = WeakHashMap<Cipher, Int>()

    init {
        sessions.onLocked { keepOlderCopyLocked() }
    }

    /** From then on this phone remembers it as the newest. */
    fun openOlderCopy() {
        val older = olderCopy ?: return
        olderCopy = null
        wiring.onOlderGone()
        access.derive(
            failed = "The vault couldn't be opened. Try again.",
            work = { UnlockResult.Unlocked(older.open()) },
            dropped = ::letGo,
            done = ::answer,
        )
    }

    /** Nothing was written. */
    fun keepOlderCopyLocked() {
        olderCopy?.keepLocked()
        olderCopy = null
        wiring.onOlderGone()
    }

    fun create(passphrase: String) = access.derive(
        failed = "The vault couldn't be created. Check that the phone has free storage, then try again.",
        work = { Secret.ofUtf8(passphrase).use { sessions.create(it, wiring.createCost) } },
        changes = true,
        dropped = {
            letGo(it)
            wiring.onClosed()
        },
        done = ::answer,
    )

    fun unlock(passphrase: String) = access.derive(
        failed = "The vault couldn't be opened. Try again.",
        work = {
            // A compile-time constant, so neither the clock read nor the tag reaches the release (R-PERF-09).
            val startMs = if (BuildConfig.BENCH_LOG) wiring.clockMillis() else 0L
            val result = Secret.ofUtf8(passphrase).use { sessions.unlock(it) }
            if (BuildConfig.BENCH_LOG) Log.i("pm-bench", "unlock_ms=${wiring.clockMillis() - startMs}")
            result
        },
        dropped = ::letGo,
        done = ::answer,
    )

    private fun answer(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> if (sessions.open(result, sessions.ticket())) wiring.onOpened()
            is UnlockResult.Older -> {
                olderCopy = result
                wiring.onOlder()
            }
            // Also for a tampered file: telling them apart would tell a forger how far they got.
            UnlockResult.WrongPassphrase -> failure.say(WrongPassphrase)
            is UnlockResult.Damaged -> failure.say("This vault file is damaged, so it can't be opened.")
            is UnlockResult.Unsupported -> failure.say("This vault was written by a newer version of PassManager. Update the app to open it.")
            UnlockResult.NotAVault -> failure.say("That file isn't a PassManager vault.")
            UnlockResult.NoVault -> wiring.onClosed()
        }
    }

    /** What arrived after a lock must keep no key. */
    private fun letGo(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> result.session.lock()
            is UnlockResult.Older -> result.keepLocked()
            else -> Unit
        }
    }

    /** Null once the reason is on screen. */
    fun cipherToUnlock(): Cipher? = biometrics.cipherForLoading()
        .onSuccess { handedOut[it] = sessions.ticket() }
        .getOrElse {
            failure.say(
                if (it is KeyPermanentlyInvalidatedException) {
                    "Fingerprint or face enrolment changed, so the saved key was discarded. " +
                        "Unlock with your passphrase to set it up again."
                } else {
                    BiometricsFailed
                },
            )
            null
        }

    /**
     * Opens nothing when the vault was locked after [cipher] was handed out (R-VAULT-17), nor when the
     * passphrase was quicker: nobody would lock the session or the [olderCopy] this one replaced.
     */
    fun completeUnlockWithBiometrics(cipher: Cipher) {
        if (handedOut[cipher] != sessions.ticket() || sessions.session != null || olderCopy != null) return
        access.derive(
            failed = BiometricsFailed,
            work = {
                val key = Secret.adopt(biometrics.load(cipher))
                val result = sessions.unlockWithVaultKey(key)
                // An older copy is still this vault, so the stored key is kept.
                if (result !is UnlockResult.Unlocked && result !is UnlockResult.Older) {
                    key.destroy()
                    // It would fail every time and still be offered.
                    biometrics.remove()
                    throw Refusal("The saved key doesn't open this vault. Use your passphrase.")
                }
                result
            },
            dropped = ::letGo,
            done = ::answer,
        )
    }

    fun biometricFailed(message: String?) {
        if (message != null) failure.say(message)
    }

    fun startOver() {
        sessions.destroy()
        if (sessions.vaultExists) {
            failure.say("The vault couldn't be deleted. Restart the phone, then try again.")
            return wiring.onClosed()
        }
        // The stored key would outlive its vault and be offered for the next one, which it cannot open.
        biometrics.remove()
        failure.clear()
        wiring.onClosed()
    }
}

private const val BiometricsFailed = "Biometric unlock didn't work this time. Use your passphrase."

private const val WrongPassphrase = "That passphrase doesn't open this vault."
