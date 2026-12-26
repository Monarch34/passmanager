package com.passmanager.app

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.passmanager.autofill.FillScreen
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.SaveScreen
import com.passmanager.ui.components.LocalReducedMotion
import com.passmanager.ui.components.rememberReducedMotion
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.unlock.LockScreen

/**
 * Behind the autofill row: unlock, choose, fill. Behind Android's question whether to save a typed
 * password: unlock, choose, save. The result stays `RESULT_CANCELED` unless a form was filled.
 */
class AutofillActivity : FragmentActivity() {

    private var model: AutofillViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val factory = viewModelFactory {
            initializer {
                AutofillViewModel(application, intent.loginForm(), token = intent.getStringExtra(ExtraToken))
            }
        }
        val model = ViewModelProvider(this, factory)[AutofillViewModel::class.java]
        this.model = model
        // The intent names no form, or what was typed is gone.
        if (model.phase == AutofillViewModel.Phase.Over) return finish()
        enableEdgeToEdge()

        model.onLeave = ::finish
        model.onFilled = { filled ->
            setResult(
                RESULT_OK,
                Intent()
                    .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, filled)
                    // Without it Android keeps the filled row, and the next tap fills without asking.
                    .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true),
            )
            finish()
        }
        model.onLeaveSaying = { said ->
            // The browser is in front by the time it is read, so it names nothing of the entry.
            Toast.makeText(applicationContext, said, Toast.LENGTH_LONG).show()
            finish()
        }

        setVaultContent(used = model.idle::used) {
            PassManagerTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(LocalReducedMotion provides rememberReducedMotion()) {
                        when (model.phase) {
                            AutofillViewModel.Phase.Locked -> LockScreen(model.unlockModel, onClose = ::finish)
                            AutofillViewModel.Phase.Open -> {
                                model.fillModel?.let { FillScreen(it, onClose = ::finish) }
                                model.saveModel?.let { SaveScreen(it, onClose = ::finish) }
                            }
                            AutofillViewModel.Phase.Over -> Unit
                        }
                    }
                }
            }
        }
    }

    /**
     * Every way out ends here, Back included, so none leaves the vault open. The window keeps its last
     * picture while Android moves it away: once locked, it would be drawn empty.
     */
    override fun finish() {
        val gone = SystemClock.uptimeMillis() + GoneAfterMs
        window.peekDecorView()?.viewTreeObserver?.addOnPreDrawListener { SystemClock.uptimeMillis() > gone }
        model?.lock()
        super.finish()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model?.idle?.used()
    }

    /** Only the screen going off ends it: a dialog in front pauses it too. */
    override fun onPause() {
        super.onPause()
        if (!getSystemService(PowerManager::class.java).isInteractive) finish()
    }

    /** Not when it stops only to be built again, for a theme change. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    /** Extras of the row's intent. Nothing of the vault is among them. */
    internal companion object {
        const val ExtraHost = "com.passmanager.autofill.HOST"
        const val ExtraUsername = "com.passmanager.autofill.USERNAME"
        const val ExtraPasswords = "com.passmanager.autofill.PASSWORDS"
        const val ExtraKind = "com.passmanager.autofill.KIND"

        /** 0 without a limit. */
        const val ExtraLimit = "com.passmanager.autofill.LIMIT"

        /** Stands for what is to be saved; null in the row's intent. */
        const val ExtraToken = "com.passmanager.autofill.TOKEN"
    }
}

/** The form the row was drawn for. The sender may have added extras; nothing else is read. */
private fun Intent.loginForm(): LoginForm? {
    val host = getStringExtra(AutofillActivity.ExtraHost) ?: return null
    val named = getStringExtra(AutofillActivity.ExtraKind)
    val kind = LoginForm.Kind.entries.firstOrNull { it.name == named } ?: return null
    val username = IntentCompat.getParcelableExtra(this, AutofillActivity.ExtraUsername, AutofillId::class.java)
    val passwords = IntentCompat
        .getParcelableArrayListExtra(this, AutofillActivity.ExtraPasswords, AutofillId::class.java)
        .orEmpty()
    if (username == null && passwords.isEmpty()) return null
    val limit = getIntExtra(AutofillActivity.ExtraLimit, 0).takeIf { it > 0 }
    return LoginForm(host, username, passwords, kind, limit)
}

/** Long enough for Android to move a window away; not for ever, as a refused draw is tried again each frame. */
private const val GoneAfterMs = 2_000L
