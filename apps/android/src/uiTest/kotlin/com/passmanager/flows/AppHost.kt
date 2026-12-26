package com.passmanager.flows

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.core.app.ApplicationProvider
import com.passmanager.app.Root
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.BiometricVaultKey
import com.passmanager.data.vaultFiles
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.DetailRobot
import com.passmanager.robots.EditRobot
import com.passmanager.robots.UnlockRobot
import com.passmanager.robots.VaultListRobot
import com.passmanager.app.AppModel
import com.passmanager.ui.theme.PassManagerTheme
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Mounts the real application root inside the same theme and surface wrapper [com.passmanager.app.MainActivity]
 * uses, backed by a [AppModel] at the file format's minimum legal Argon2 cost.
 */
internal class AppHost(val rule: ComposeContentTestRule) {

    val model: AppModel = createModel()

    val unlock = UnlockRobot(rule)
    val list = VaultListRobot(rule)
    val edit = EditRobot(rule)
    val detail = DetailRobot(rule)

    fun launch() {
        rule.setContent {
            PassManagerTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) { Root(model) }
                }
            }
        }
    }

    /** Cuts the vault's own file in half, as a failing disk could; its second copy is left alone. */
    fun damageVaultFile() {
        val file = File(ApplicationProvider.getApplicationContext<Application>().filesDir, "vault.pmvault")
        file.writeBytes(file.readBytes().let { it.copyOf(it.size / 2) })
    }

    private fun createModel(): AppModel {
        val application = ApplicationProvider.getApplicationContext<Application>()
        resetAppStorage(application)
        return AppModel(
            application = application,
            worker = Dispatchers.Unconfined,
            createCost = FloorCost,
            clipboardClearAfterMillis = ShortClipboardClearMs,
        )
    }

    companion object {
        private const val ShortClipboardClearMs = 2_000L

        private val FloorCost = Argon2Parameters(
            memoryKib = VaultDescriptor.MinMemoryKib,
            iterations = 1,
            parallelism = 1,
        )
    }
}

/** Clears persisted vault, biometric key, and blobs so each flow starts from an empty vault. */
internal fun resetAppStorage(application: Application) {
    vaultFiles(application).delete()
    BiometricVaultKey(application).remove()
    File(application.filesDir, "blobs").deleteRecursively()
}
