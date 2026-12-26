package com.passmanager.desktop.safe.data

import com.passmanager.vault.FreshnessRecord
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/**
 * The highest generation this machine opened, per vault: one owner-only file each. It catches an old copy put back by
 * accident; whoever can replace the vault file as this user can replace this too (ADR-0014 §3).
 */
class JvmFreshnessRecord(dataDirectory: File) : FreshnessRecord {

    private val directory = File(dataDirectory.absoluteFile, "freshness")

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
        val id = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val temporary = File(directory, "$vaultId.$id.writing")
        try {
            writeAtomically(temporary, file, generation.toString().encodeToByteArray())
        } catch (_: IOException) {
            // Best effort (FreshnessRecord): the old number stays.
            temporary.delete()
            return
        }
        syncDirectory(directory)
    }

    /** Only 32 hex digits name a file, so nothing else can reach a path. */
    private fun fileFor(vaultId: String): File? =
        if (VaultId.matches(vaultId)) File(directory, vaultId) else null

    private companion object {
        val VaultId = Regex("[0-9a-f]{32}")
        val random = SecureRandom()
    }
}
