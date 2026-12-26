package com.passmanager.data

import android.content.Context
import com.passmanager.vault.FreshnessRecord
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom

/**
 * The highest generation this phone opened, per vault (ADR-0014 §3): one file per vault in
 * `noBackupFilesDir/freshness`, holding the number as text.
 *
 * `noBackupFilesDir` because a backup that carried this record would carry it back together
 * with the vault it describes, and then an older vault would look current. The vault itself is
 * excluded from backup too; this keeps the record from ever being the thing that is restored.
 *
 * Root, or anything that can roll back this app's files, can roll this back with the vault.
 * Nothing an application keeps can stop that, and ADR-0014 says so.
 */
class AndroidFreshnessRecord(context: Context) : FreshnessRecord {

    private val directory = File(context.noBackupFilesDir, "freshness")

    override fun highest(vaultId: String): Long? {
        val file = fileFor(vaultId) ?: return null
        return try {
            file.readText().trim().toLong()
        } catch (_: IOException) {
            null // none recorded yet, or unreadable: the record answers null (FreshnessRecord)
        } catch (_: NumberFormatException) {
            null
        }
    }

    override fun record(vaultId: String, generation: Long) {
        val file = fileFor(vaultId) ?: return
        directory.mkdirs()
        // A name of this write's own, then a rename: a reader sees the old number or the new.
        val id = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val temporary = File(directory, "$vaultId.$id.writing")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(generation.toString().encodeToByteArray())
                stream.fd.sync()
            }
        } catch (_: IOException) {
            // Best effort (FreshnessRecord): the old number stays.
            temporary.delete()
            return
        }
        if (!temporary.renameTo(file)) temporary.delete()
    }

    /** Only the core's ids name a file: 32 hex digits, so nothing else can reach a path. */
    private fun fileFor(vaultId: String): File? =
        if (VaultId.matches(vaultId)) File(directory, vaultId) else null

    private companion object {
        val VaultId = Regex("[0-9a-f]{32}")
        val random = SecureRandom()
    }
}
