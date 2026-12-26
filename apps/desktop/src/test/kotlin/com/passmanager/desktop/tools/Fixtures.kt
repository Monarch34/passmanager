package com.passmanager.desktop.tools

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.data.appVersion
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.settings.AboutApp
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.BlobFileStore
import com.passmanager.vault.FreshnessRecord
import com.passmanager.vault.Vault
import com.passmanager.vault.VaultFileLock
import com.passmanager.vault.VaultFileStore
import com.passmanager.vault.VaultLockAttempt
import com.passmanager.vault.VaultSession
import java.awt.datatransfer.Clipboard
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

object Fixtures {

    const val Passphrase = "correct horse battery staple"

    /** The smallest legal cost, for speed. */
    val CheapKdf = Argon2Parameters(memoryKib = 8 * 1024, iterations = 1, parallelism = 1)

    class MemoryVaultStore : VaultFileStore {
        var bytes: ByteArray? = null
        var writes = 0

        /** The message of the exception every write throws once this is set. */
        var failure: String? = null
        override fun exists() = bytes != null
        override fun read(): ByteArray = bytes ?: error("no vault")
        override fun write(bytes: ByteArray) {
            failure?.let { throw IOException(it) }
            this.bytes = bytes.copyOf()
            writes++
        }
        override fun delete() { bytes = null }
        // Never contended: the tests run every operation on one thread.
        override fun lock(timeoutMillis: Long): VaultLockAttempt =
            VaultLockAttempt.Acquired(object : VaultFileLock { override fun release() = Unit })
    }

    class MemoryBlobStore : BlobFileStore {
        val files = LinkedHashMap<String, ByteArray>()

        var failure: String? = null

        /** Runs before each write. */
        var beforeWrite: () -> Unit = {}
        override fun list(): List<String> = files.keys.toList()
        override fun read(id: String): ByteArray = files[id] ?: error("no blob $id")
        override fun readPrefix(id: String, maxBytes: Int): ByteArray = read(id).copyOf(minOf(maxBytes, read(id).size))
        override fun write(id: String, bytes: ByteArray) {
            beforeWrite()
            failure?.let { throw IOException(it) }
            files[id] = bytes.copyOf()
        }
        override fun delete(id: String) { files.remove(id) }
        override fun sweepUnfinished() = Unit
    }

    /** With the default dispatchers every operation is over before its call returns. */
    fun holder(
        store: VaultFileStore = MemoryVaultStore(),
        blobs: BlobFileStore = MemoryBlobStore(),
        clock: () -> Long = System::currentTimeMillis,
        freshness: FreshnessRecord = MemoryFreshness(),
        worker: CoroutineDispatcher = Dispatchers.Unconfined,
        main: CoroutineDispatcher = Dispatchers.Unconfined,
        maxImportBytes: Int = VaultSession.MaxImportBytes,
        clipboard: SecureClipboard = clipboard(),
    ): SafeModel = SafeModel(
        store = store,
        blobs = blobs,
        freshness = freshness,
        clipboard = clipboard,
        transferFolder = transferFolder,
        kdf = CheapKdf,
        exportKdf = CheapKdf,
        worker = worker,
        main = main,
        clock = clock,
        maxImportBytes = maxImportBytes,
    )

    /** One pass more than this app's exports, so opening such a file is asked about first. */
    val MorePasses = Argon2Parameters(memoryKib = 8 * 1024, iterations = Argon2Parameters.Export.iterations + 1, parallelism = 1)

    /** A backup of another vault with one entry, at the cost of [MorePasses]. */
    fun costlyBackup(passphrase: String): File {
        val elsewhere = Secret.ofUtf8(Passphrase).use { Vault.create(MemoryVaultStore(), MemoryBlobStore(), it, CheapKdf) }
        elsewhere.save(sampleItems().first())
        val sealed = Secret.ofUtf8(passphrase).use { elsewhere.export(it, MorePasses).file }
        return File.createTempFile("costly", ".pmvault").apply { writeBytes(sealed) }
    }

    /** Must be empty at any moment: a backup in transit leaves no visible file. */
    val transferFolder: File = Files.createTempDirectory("transfer").toFile()

    /** Never clears itself. */
    fun clipboard(board: Clipboard = Clipboard("test")): SecureClipboard =
        SecureClipboard(CoroutineScope(Dispatchers.Unconfined), { board }) { 0 }

    class MemoryFreshness : FreshnessRecord {
        val remembered = HashMap<String, Long>()
        override fun highest(vaultId: String): Long? = remembered[vaultId]
        override fun record(vaultId: String, generation: Long) {
            remembered[vaultId] = generation
        }
    }

    /** A locked safe whose file was put back to an older copy, asking what to do. */
    fun olderCopy(): SafeModel {
        val store = MemoryVaultStore()
        val vault = holder(store)
        vault.unlocking.create(Passphrase)
        val oldCopy = checkNotNull(store.bytes).copyOf()
        sampleItems().take(2).forEach(vault.entries::save)
        vault.lock()
        store.bytes = oldCopy
        vault.unlocking.unlock(Passphrase)
        checkNotNull(vault.unlocking.olderCopy) { "the older copy was not noticed" }
        return vault
    }

    /** A small file that says it is 26000 by 26000 pixels, 2 GB once decoded. */
    fun hugePicture(): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "jpeg", out)
        val bytes = out.toByteArray()
        // The frame header: FF C0, length (2 bytes), sample depth (1), height (2), width (2).
        val frame = bytes.indices.first { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xC0.toByte() }
        ByteBuffer.wrap(bytes).putShort(frame + 5, 26_000).putShort(frame + 7, 26_000)
        return bytes
    }

    val About = AboutApp(appVersion(), File("/home/example/.local/share/passmanager"))

    fun openVault(items: List<VaultItem> = sampleItems(), vault: SafeModel = holder()): SafeModel {
        vault.unlocking.create(Passphrase)
        check(vault.phase == SafeModel.Phase.Unlocked) { "fixture vault did not open: ${vault.outcome.failure}" }
        items.forEach(vault.entries::save)
        return vault
    }

    /** One of every kind and a second login; the bank names the card. */
    fun sampleItems(): List<VaultItem> {
        val now = 1_757_000_000_000L
        fun item(payload: ItemPayload, offset: Int) =
            VaultItem(ItemId.random(), createdAt = now + offset, updatedAt = now + offset, payload = payload)

        val card = item(
            ItemPayload.Card(
                title = "Personal Visa",
                cardholderName = "Ayşe Yılmaz",
                cardNumber = SecretText.of("4111 1111 1111 1111"),
                cardCvc = SecretText.of("123"),
                cardExpiry = "09/29",
            ),
            2,
        )
        return listOf(
            item(
                ItemPayload.Login(
                    title = "GitHub",
                    username = "ayse",
                    address = "https://github.com",
                    password = SecretText.of("hunter2-but-longer!"),
                    notes = SecretText.of("Recovery codes are in the safe."),
                ),
                1,
            ),
            card,
            item(ItemPayload.Note(title = "Wi-Fi", notes = SecretText.of("SSID: home\nKey: not-this-one")), 3),
            item(
                ItemPayload.Identity(
                    title = "Passport",
                    firstName = "Ayşe",
                    lastName = "Yılmaz",
                    email = "ayse@example.com",
                    phone = "+90 555 000 0000",
                ),
                4,
            ),
            item(
                ItemPayload.Bank(
                    title = "Demo Bank",
                    bankName = "Demo Bank A.Ş.",
                    accountNumber = SecretText.of("TR00 0000 0000 0000 0000 0000 00"),
                    password = SecretText.of("bank-pass-2026"),
                    previousPasswords = listOf(SecretText.of("bank-pass-2025")),
                    cardIds = listOf(card.id),
                ),
                5,
            ),
            item(
                ItemPayload.Login(
                    title = "Wikipedia",
                    username = "ayse.y",
                    address = "https://wikipedia.org",
                    password = SecretText.of("another-long-one"),
                ),
                6,
            ),
        )
    }
}
