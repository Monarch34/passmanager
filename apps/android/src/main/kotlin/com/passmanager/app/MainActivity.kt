package com.passmanager.app

import android.os.Bundle
import android.os.PowerManager
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.passmanager.ui.theme.PassManagerTheme

// FragmentActivity, not ComponentActivity: BiometricPrompt requires one, and it is the only
// reason this is not the plainer base class.
class MainActivity : FragmentActivity() {

    private val model: AppModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[AppModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setVaultContent {
            PassManagerTheme {
                // A Surface and not a Box with a background: a Surface also says what colour
                // goes *on* it. A bare Box leaves the content colour at Compose's default,
                // which is black whatever the theme — every piece of text that did not name a
                // colour of its own was black on near-black in the dark theme.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) { Root(model) }
                }
            }
        }
    }

    /**
     * A paired desktop is told here, not in [onStop], that the vault is locking.
     *
     * With battery saver on, Android takes this application's network away whenever it is left, and
     * often before `onStop`: the desktop then kept the entry list until its heartbeat noticed
     * the silence. This is the first word of leaving, 15 ms before the network goes at the least;
     * `onPause` came 5 ms later and lost that race once, measured on a phone. The notification
     * shade causes neither.
     *
     * In split screen it only says that the other application was touched. There [onPause] tells.
     * Touching a pop-up window over this one looks the same as leaving and ends the session too:
     * waiting to tell them apart would lose the race.
     */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (!isTopResumedActivity && !isInMultiWindowMode) leaving()
    }

    /**
     * The screen going off locks the vault here, not in [onStop], which comes after the network is
     * gone. `isInteractive` is already false then. For anything else it is true and the
     * vault waits for [onStop], because a permission dialog pauses the activity too.
     */
    override fun onPause() {
        super.onPause()
        if (!getSystemService(PowerManager::class.java).isInteractive) model.lock() else leaving()
    }

    /** A rotation takes the activity away too, only to build it again. */
    private fun leaving() {
        if (!isChangingConfigurations) model.leaving()
    }

    /**
     * Leaving the app locks it.
     *
     * `onStop` rather than `onPause`: `onPause` also fires for a permission dialog or the
     * notification shade, and locking behind those would be unusable. `onStop` means the app
     * is genuinely no longer on screen, which is when the key should stop existing.
     */
    override fun onStop() {
        super.onStop()
        // Except when the thing in front is a system screen this app asked for. The document
        // picker stops the activity, so locking here unconditionally would make attaching a
        // file impossible: the picker would return to a vault that had locked itself.
        if (model.awaitingPicker) return
        // And except when the activity is stopping only to be built again — a rotation, a
        // font-size change, a theme switch. The vault never left the screen; treating that as
        // leaving meant the application locked itself every time the phone was turned.
        if (isChangingConfigurations) return
        model.lock()
    }
}
