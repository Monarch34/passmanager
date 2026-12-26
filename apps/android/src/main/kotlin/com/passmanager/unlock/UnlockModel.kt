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

/** What the unlock feature needs from the application: the derivation's cost, and what opening means. */
class UnlockWiring(
    /**
     * Key-derivation cost for [UnlockModel.create]. Tests pass the format's floor so UI flows
     * finish in milliseconds; the application keeps the default cost.
     */
    val createCost: Argon2Parameters = Argon2Parameters.Default,
    val clockMillis: () -> Long = SystemClock::elapsedRealtime,
    /** A vault is open now. */
    val onOpened: () -> Unit,
    /** No vault is open, and there may be none at all: it was erased, or made during a lock. */
    val onClosed: () -> Unit,
    /** What was unlocked is an older copy; whether to open it is for the owner to say. */
    val onOlder: () -> Unit = {},
)

/**
 * Creating a vault, opening it with a passphrase or a stored key, and starting over (ADR-0005
 * M5). What opening produces is handed to the `VaultSessionHolder`, which keeps it.
 */
class UnlockModel(
    private val access: VaultAccess,
    private val biometrics: BiometricVaultKey,
    private val wiring: UnlockWiring,
) {
    private val sessions = access.sessions
    private val failure = access.failure

    val biometricsEnabled: Boolean get() = biometrics.isEnabled()

    /** The sentence the create and lock screens show. */
    val failureMessage: String? get() = failure.message

    /** [failureMessage] when it is about the passphrase, which is said at the field it was typed into. */
    val passphraseProblem: String? get() = failureMessage.takeIf { it == WrongPassphrase }

    /** How many times something has been refused; the screens shake on each one. */
    val refusals: Int get() = failure.count

    /** Set while a key is being derived, here or by another feature. */
    val busy: Boolean get() = access.deriving

    /**
     * The vault the passphrase or the stored key opened is an older copy than this phone last
     * opened (ADR-0014 §3, R-VAULT-14). Nothing is written while the owner decides; leaving the
     * app refuses it.
     */
    var olderCopy by mutableStateOf<UnlockResult.Older?>(null)
        private set

    /**
     * How often the vault had been locked when each cipher was handed out. For each, not only the
     * last: a finger accepted just as the application was left reaches [completeUnlockWithBiometrics]
     * once it is back, and by then the next cipher has been handed out.
     */
    private val handedOut = WeakHashMap<Cipher, Int>()

    init {
        sessions.onLocked { keepOlderCopyLocked() }
    }

    /** Opens the older copy the owner chose: this phone remembers it as the newest now. */
    fun openOlderCopy() {
        val older = olderCopy ?: return
        olderCopy = null
        access.derive(
            failed = "The vault couldn't be opened. Try again.",
            work = { UnlockResult.Unlocked(older.open()) },
            dropped = ::letGo,
            done = ::answer,
        )
    }

    /** Leaves the older copy locked; nothing was written. */
    fun keepOlderCopyLocked() {
        olderCopy?.keepLocked()
        olderCopy = null
    }

    /**
     * Makes a vault. Argon2id is deliberately slow — that is the whole defence behind a passphrase —
     * so this and every way of opening one is a derivation of [VaultAccess]'s: the screen keeps
     * drawing, one runs at a time, and a vault locked meanwhile stays locked (R-VAULT-17).
     */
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
            // ADR-0008 §5a: a compile-time constant, so neither the clock read nor the tag reaches
            // the release (R-PERF-09). The line carries a duration only.
            val startMs = if (BuildConfig.BENCH_LOG) wiring.clockMillis() else 0L
            val result = Secret.ofUtf8(passphrase).use { sessions.unlock(it) }
            if (BuildConfig.BENCH_LOG) Log.i("pm-bench", "unlock_ms=${wiring.clockMillis() - startMs}")
            result
        },
        dropped = ::letGo,
        done = ::answer,
    )

    /** One reading of every way a vault can answer, shared by both unlock paths. */
    private fun answer(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> if (sessions.open(result, sessions.ticket())) wiring.onOpened()
            is UnlockResult.Older -> {
                olderCopy = result
                wiring.onOlder()
            }
            // Wrong passphrase and a tampered file are one outcome, and saying so is the
            // point: claiming to know which would tell an attacker whether their forgery
            // was structurally correct.
            UnlockResult.WrongPassphrase -> failure.say(WrongPassphrase)
            // Where and how it is damaged is the parser's, for a log; the owner can do nothing
            // with a byte offset.
            is UnlockResult.Damaged -> failure.say("This vault file is damaged, so it can't be opened.")
            is UnlockResult.Unsupported -> failure.say("This vault was written by a newer version of PassManager. Update the app to open it.")
            UnlockResult.NotAVault -> failure.say("That file isn't a PassManager vault.")
            UnlockResult.NoVault -> wiring.onClosed()
        }
    }

    /** What arrived after a lock keeps no key. */
    private fun letGo(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> result.session.lock()
            is UnlockResult.Older -> result.keepLocked()
            else -> Unit
        }
    }

    /** A cipher to authenticate before reading the vault key back; null once the reason is on screen. */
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
     * Opens nothing when the vault was locked after [cipher] was handed out (R-VAULT-17), nor when
     * the passphrase was quicker: one is open already, or [olderCopy] waits for an answer, and
     * nobody would lock it once another had taken its place.
     */
    fun completeUnlockWithBiometrics(cipher: Cipher) {
        if (handedOut[cipher] != sessions.ticket() || sessions.session != null || olderCopy != null) return
        access.derive(
            failed = BiometricsFailed,
            work = {
                val key = Secret.adopt(biometrics.load(cipher))
                val result = sessions.unlockWithVaultKey(key)
                // An older copy is still this vault: the stored key opened it, so it is kept.
                if (result !is UnlockResult.Unlocked && result !is UnlockResult.Older) {
                    key.destroy()
                    // A stored key that no longer opens this vault fails every future attempt
                    // while still looking like an option, so it is removed rather than kept.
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

    /**
     * Deletes the vault, which is the only honest answer to a forgotten passphrase: nothing
     * here can open one without its key.
     */
    fun startOver() {
        sessions.destroy()
        if (sessions.vaultExists) {
            failure.say("The vault couldn't be deleted. Restart the phone, then try again.")
            return wiring.onClosed()
        }
        // The stored key would otherwise outlive the vault it opens, and would then fail
        // against whatever vault is created next while still offering itself as a way in.
        biometrics.remove()
        failure.clear()
        wiring.onClosed()
    }
}

private const val BiometricsFailed = "Biometric unlock didn't work this time. Use your passphrase."

private const val WrongPassphrase = "That passphrase doesn't open this vault."
