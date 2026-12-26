package com.passmanager.unlock

import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.AndroidFreshnessRecord
import com.passmanager.data.BiometricVaultKey
import com.passmanager.data.vaultFiles
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.session.LastFailure
import com.passmanager.session.VaultAccess
import com.passmanager.tools.ScreenRenderer
import com.passmanager.vault.VaultSessionHolder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The application hears of an accepted fingerprint later than the phone accepts it: after a message
 * to the main thread, or, when the screen was left first, once it is back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class LateFingerprintTest {

    private val application = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val sessions = VaultSessionHolder(
        vaultFiles(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )
    private val biometrics = BiometricVaultKey(application)
    private val model = UnlockModel(
        VaultAccess(sessions, LastFailure(), scope, Dispatchers.Unconfined, onReplaced = {}),
        biometrics,
        UnlockWiring(createCost = FloorCost, onOpened = {}, onClosed = {}),
    )

    private val keystore = object : Provider("AndroidKeyStore", 1.0, "") {
        init { put("KeyStore.AndroidKeyStore", OneKeyStore::class.java.name) }
    }

    /** A locked vault whose key is saved for the fingerprint. */
    @BeforeTest
    fun saveTheKey() {
        resetAppStorage(application)
        Security.addProvider(keystore)
        model.create(Passphrase)
        val sealing = Cipher.getInstance("AES/GCM/NoPadding")
        sealing.init(Cipher.ENCRYPT_MODE, SavedKey, GCMParameterSpec(128, ByteArray(12)))
        assertNotNull(sessions.session).useVaultKey { biometrics.store(sealing, it.toByteArray()) }
        sessions.lock()
    }

    @AfterTest
    fun end() {
        sessions.lock()
        scope.cancel()
        Security.removeProvider(keystore.name)
    }

    /** The lock screen asks for a finger. */
    private fun asked(): Cipher = assertNotNull(model.cipherToUnlock())

    @Test
    fun `R-VAULT-17 a fingerprint accepted in time opens the vault`() {
        val accepted = asked()
        // Drawn again for a theme change, the screen asks once more, and the first prompt stays up.
        asked()

        model.completeUnlockWithBiometrics(accepted)

        assertNotNull(sessions.session)
    }

    @Test
    fun `R-VAULT-17 a fingerprint heard of after the vault was locked opens nothing`() {
        val accepted = asked()
        sessions.lock()

        model.completeUnlockWithBiometrics(accepted)

        assertNull(sessions.session)
    }

    @Test
    fun `R-VAULT-17 a fingerprint from before a lock opens nothing when the next one is already asked for`() {
        val accepted = asked()
        sessions.lock()
        asked()

        model.completeUnlockWithBiometrics(accepted)

        assertNull(sessions.session)
    }

    @Test
    fun `R-VAULT-17 a fingerprint accepted while a vault is open changes nothing`() {
        val accepted = asked()
        model.unlock(Passphrase)
        val open = assertNotNull(sessions.session)

        model.completeUnlockWithBiometrics(accepted)

        assertSame(open, sessions.session)
    }

    @Test
    fun `R-VAULT-14 the question about an older copy stays as it is when a fingerprint is accepted meanwhile`() {
        val file = File(application.filesDir, "vault.pmvault")
        val older = file.readBytes()
        model.unlock(Passphrase)
        // Every save makes a newer copy, whatever is in it.
        assertNotNull(sessions.session).save { emptyList() }
        sessions.lock()
        file.writeBytes(older)
        val accepted = asked()
        model.unlock(Passphrase)
        val question = assertNotNull(model.olderCopy)

        model.completeUnlockWithBiometrics(accepted)

        assertSame(question, model.olderCopy)
        // Nobody locked what it opens, either.
        model.openOlderCopy()
        assertNotNull(sessions.session)
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}

private val SavedKey = SecretKeySpec(ByteArray(32), "AES")

/** The phone's Keystore, which Robolectric has none of, with [SavedKey] in it. Built by name, so public. */
class OneKeyStore : KeyStoreSpi() {
    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    override fun engineGetKey(alias: String, password: CharArray?): Key = SavedKey

    // Every key store has to have the rest; nothing here asks for it.
    override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
    override fun engineGetCertificate(alias: String): Certificate? = null
    override fun engineGetCreationDate(alias: String): Date? = null
    override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) = Unit
    override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<out Certificate>?) = Unit
    override fun engineSetCertificateEntry(alias: String, certificate: Certificate) = Unit
    override fun engineDeleteEntry(alias: String) = Unit
    override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()
    override fun engineContainsAlias(alias: String) = true
    override fun engineSize() = 1
    override fun engineIsKeyEntry(alias: String) = true
    override fun engineIsCertificateEntry(alias: String) = false
    override fun engineGetCertificateAlias(certificate: Certificate): String? = null
    override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
}
