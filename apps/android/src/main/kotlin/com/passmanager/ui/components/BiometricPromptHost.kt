package com.passmanager.ui.components

import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

/**
 * Hands back the cipher the system authenticated, since only that one can be used; a plain "it worked"
 * would prove nothing. [onFailure] gets null when there is nothing to say, as after a cancel.
 */
fun FragmentActivity.promptForCipher(
    cipher: Cipher,
    title: String,
    subtitle: String,
    onSuccess: (Cipher) -> Unit,
    onFailure: (String?) -> Unit,
    cancel: String = "Use passphrase",
) {
    val prompt = BiometricPrompt(
        this,
        ContextCompat.getMainExecutor(this),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val authenticated = result.cryptoObject?.cipher
                if (authenticated == null) onFailure(null) else onSuccess(authenticated)
            }

            override fun onAuthenticationError(code: Int, message: CharSequence) {
                val cancelled = code == BiometricPrompt.ERROR_USER_CANCELED ||
                    code == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    code == BiometricPrompt.ERROR_CANCELED
                onFailure(if (cancelled) null else message.toString())
            }

            // onAuthenticationFailed, for a finger not recognised, is left out: the sheet stays up and says so.
        },
    )

    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        // Not the device credential: the phone's PIN must not open the vault.
        .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setNegativeButtonText(cancel)
        .setConfirmationRequired(false)
        .build()

    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}
