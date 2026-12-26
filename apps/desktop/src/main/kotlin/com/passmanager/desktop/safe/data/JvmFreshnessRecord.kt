package com.passmanager.desktop.safe.data

import com.passmanager.vault.FreshnessRecord
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/**
 * The highest generation this machine opened, per vault (ADR-0014 §3): one owner-only file per
 * vault in `freshness/` next to the safe's vault, holding the number as text.
 *
 * Whoever can roll back the vault file as this user can roll this back too; it stops an old
 * copy put back by accident or by another program that only knew where the vault was. That
 * is all an application-level record can do, and ADR-0014 says so.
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

    /** Only the core's ids name a file: 32 hex digits, so nothing else can reach a path. */
    private fun fileFor(vaultId: String): File? =
        if (VaultId.matches(vaultId)) File(directory, vaultId) else null

    private companion object {
        val VaultId = Regex("[0-9a-f]{32}")
        val random = SecureRandom()
    }
}
