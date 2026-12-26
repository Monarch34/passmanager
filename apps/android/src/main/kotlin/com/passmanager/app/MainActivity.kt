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

// BiometricPrompt requires a FragmentActivity.
class MainActivity : FragmentActivity() {

    private val model: AppModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[AppModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setVaultContent(used = model::used) {
            PassManagerTheme {
                // Not a Box: a Surface also sets the content colour, which is otherwise black in the dark theme.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) { Root(model) }
                }
            }
        }
    }

    /** Before the picker's result, and before the vault is drawn: the phone may have slept behind the picker. */
    override fun onStart() {
        super.onStart()
        model.idle.look()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model.used()
    }

    /**
     * Here and not in [onStop]: with battery saver on, Android often cuts the network before `onStop`, and
     * a paired desktop would not hear that the vault is locking. In split screen it only means that the
     * other application was touched; there [onPause] tells.
     */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) model.returned() else if (!isInMultiWindowMode) leaving()
    }

    /**
     * The screen going off locks here: by [onStop] the network is gone. Anything else waits for [onStop],
     * because a permission dialog pauses the activity too.
     */
    override fun onPause() {
        super.onPause()
        if (!getSystemService(PowerManager::class.java).isInteractive) model.lock() else leaving()
    }

    private fun leaving() {
        if (!isChangingConfigurations) model.leaving()
    }

    override fun onStop() {
        super.onStop()
        // This app's own file picker stops the activity; locking would make attaching a file impossible.
        if (model.awaitingPicker) return
        // Stopping only to be built again, as for a theme change.
        if (isChangingConfigurations) return
        model.lock()
    }
}
