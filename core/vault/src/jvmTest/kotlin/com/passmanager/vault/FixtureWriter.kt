package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.VaultBody
import java.io.File

/**
 * Writes the pinned vault and export fixtures into the directory given, refusing to replace
 * any. Not a test: `./gradlew :core:vault:writeVaultFixtures`. FixtureTest is what holds every
 * later build to them (R-VAULT-11).
 */
fun main(args: Array<String>) {
    FixtureWriter().write(File(args.single()))
}

private class FixtureWriter {

    private val minimumArgon2 = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    fun write(outputDir: File) {
        // Each set is written once, by the build current when it was added, and never again:
        // a set whose files all exist is skipped, and one partly there is an error.
        val first = listOf("v2-device.pmvault", "v2-device.json", "v2-export.pmvault", "v2-export.json")
        // Schema 2 (ADR-0014): the same device vault, with the body's generation.
        val schema2 = listOf("v2-device-schema2.pmvault", "v2-device-schema2.json")
        val pending = listOf(first, schema2).filter { set ->
            val present = set.count { File(outputDir, it).exists() }
            check(present == 0 || present == set.size) {
                "fixtures/vault has part of $set; fixtures are never regenerated — add a new file instead"
            }
            present == 0
        }.flatten().toSet()
        if (pending.isEmpty()) error("every fixture set exists; add a new set instead of regenerating one")
        outputDir.mkdirs()

        val loginId = fixedId("00000000-0000-4000-8000-000000000001")
        val cardId = fixedId("00000000-0000-4000-8000-000000000002")
        val bankId = fixedId("00000000-0000-4000-8000-000000000003")
        val noteId = fixedId("00000000-0000-4000-8000-000000000004")
        val identityId = fixedId("00000000-0000-4000-8000-000000000005")
        val deletedId = fixedId("00000000-0000-4000-8000-000000000006")

        val items = listOf(
            VaultItem(
                id = loginId,
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_001_000L,
                payload = ItemPayload.Login(
                    title = "Example Mail",
                    notes = SecretText.of("Recovery email for fixture"),
                    username = "alice@example.com",
                    address = "https://mail.example.com",
                    password = SecretText.of("correct-horse-battery-staple"),
                ),
            ),
            VaultItem(
                id = cardId,
                createdAt = 1_700_000_002_000L,
                updatedAt = 1_700_000_003_000L,
                payload = ItemPayload.Card(
                    title = "Example Visa",
                    notes = SecretText.of("Test card only"),
                    cardholderName = "Alice Example",
                    cardNumber = SecretText.of("4111111111111111"),
                    cardCvc = SecretText.of("123"),
                    cardExpiry = "12/29",
                    colour = 2,
                    linkedApps = listOf("Example Store", "Example Cloud"),
                ),
            ),
            VaultItem(
                id = bankId,
                createdAt = 1_700_000_004_000L,
                updatedAt = 1_700_000_005_000L,
                payload = ItemPayload.Bank(
                    title = "Example Bank",
                    notes = SecretText.of("Checking account"),
                    bankName = "Example Bank",
                    accountNumber = SecretText.of("TR000000000000000000000001"),
                    password = SecretText.of("bank-pass-2"),
                    previousPasswords = listOf(SecretText.of("bank-pass-1")),
                    cardIds = listOf(cardId),
                ),
            ),
            VaultItem(
                id = noteId,
                createdAt = 1_700_000_006_000L,
                updatedAt = 1_700_000_007_000L,
                payload = ItemPayload.Note(
                    title = "Wi-Fi Notes",
                    notes = SecretText.of("Guest network passphrase and router setup"),
                ),
            ),
            VaultItem(
                id = identityId,
                createdAt = 1_700_000_008_000L,
                updatedAt = 1_700_000_009_000L,
                payload = ItemPayload.Identity(
                    title = "Alice Identity",
                    notes = SecretText.of("Personal contact card"),
                    firstName = "Alice",
                    lastName = "Example",
                    email = "alice@example.com",
                    phone = "+1-555-0100",
                    address = "123 Example Street",
                    company = "Example Corp",
                ),
            ),
        )

        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val freshness = object : FreshnessRecord {
            var generation = 0L
            override fun highest(vaultId: String): Long? = null
            override fun record(vaultId: String, generation: Long) {
                this.generation = generation
            }
        }
        val session = Secret.ofUtf8(DevicePassphrase).use {
            Vault.create(store, blobs, it, minimumArgon2, freshness)
        }
        try {
            for (item in items) {
                session.save(item)
            }
            session.save(
                VaultItem(
                    id = deletedId,
                    createdAt = 1_700_000_009_500L,
                    updatedAt = 1_700_000_009_500L,
                    payload = ItemPayload.Note(title = "Deleted Entry"),
                ),
            )
            session.delete(deletedId, now = 1_700_000_010_000L)

            if ("v2-device.pmvault" in pending) {
                File(outputDir, "v2-device.pmvault").writeBytes(store.read())
                File(outputDir, "v2-device.json").writeText(
                    formatExpectedJson(session.items, session.deletions, attachments = null),
                    Charsets.UTF_8,
                )
            }
            if ("v2-device-schema2.pmvault" in pending) {
                File(outputDir, "v2-device-schema2.pmvault").writeBytes(store.read())
                File(outputDir, "v2-device-schema2.json").writeText(
                    formatExpectedJson(
                        session.items, session.deletions, attachments = null, generation = freshness.generation,
                    ),
                    Charsets.UTF_8,
                )
            }
            if ("v2-export.pmvault" !in pending) return

            val attachmentBytes =
                "Fixture attachment payload 0123456789abcdefghijklmnopqrstuvwxyz\n".encodeToByteArray()
            require(attachmentBytes.size == 64) { "expected 64-byte attachment fixture" }
            val attachmentCreatedAt = 1_700_000_011_000L
            Secret.of(attachmentBytes).use { secret ->
                session.attach(
                    itemId = noteId,
                    filename = "note.txt",
                    mimeType = "text/plain",
                    content = secret,
                    createdAt = attachmentCreatedAt,
                )
            }

            val exportBytes = Secret.ofUtf8(ExportPassphrase).use {
                session.export(it, minimumArgon2).file
            }
            val expectedAttachment = ExpectedAttachment(
                itemId = noteId.value,
                filename = "note.txt",
                mimeType = "text/plain",
                size = attachmentBytes.size.toLong(),
                createdAt = attachmentCreatedAt,
                sha256 = sha256(attachmentBytes).toHex(),
            )
            File(outputDir, "v2-export.pmvault").writeBytes(exportBytes)
            File(outputDir, "v2-export.json").writeText(
                formatExpectedJson(session.items, session.deletions, listOf(expectedAttachment)),
                Charsets.UTF_8,
            )
        } finally {
            session.lock()
        }
    }

    private data class ExpectedAttachment(
        val itemId: String,
        val filename: String,
        val mimeType: String,
        val size: Long,
        val createdAt: Long,
        val sha256: String,
    )

    private fun fixedId(raw: String): ItemId =
        requireNotNull(ItemId.parse(raw)) { "invalid fixture id: $raw" }

    private fun formatExpectedJson(
        items: List<VaultItem>,
        deletions: List<VaultBody.Deletion>,
        attachments: List<ExpectedAttachment>?,
        generation: Long? = null,
    ): String = buildString {
        appendLine("{")
        appendLine("  \"items\": [")
        items.forEachIndexed { index, item ->
            appendItemJson(item, isLast = index == items.lastIndex)
        }
        appendLine("  ],")
        append("  \"deletions\": [")
        if (deletions.isNotEmpty()) {
            appendLine()
            deletions.forEachIndexed { index, deletion ->
                val comma = if (index == deletions.lastIndex) "" else ","
                appendLine("    {")
                appendLine("      \"id\": ${jsonStr(deletion.id.value)},")
                appendLine("      \"deletedAt\": ${deletion.deletedAt}")
                appendLine("    }$comma")
            }
            append("  ]")
        } else {
            append("]")
        }
        if (generation != null) {
            appendLine(",")
            append("  \"generation\": $generation")
        }
        if (attachments != null) {
            appendLine(",")
            appendLine("  \"attachments\": [")
            attachments.forEachIndexed { index, att ->
                val comma = if (index == attachments.lastIndex) "" else ","
                appendLine("    {")
                appendLine("      \"itemId\": ${jsonStr(att.itemId)},")
                appendLine("      \"filename\": ${jsonStr(att.filename)},")
                appendLine("      \"mimeType\": ${jsonStr(att.mimeType)},")
                appendLine("      \"size\": ${att.size},")
                appendLine("      \"createdAt\": ${att.createdAt},")
                appendLine("      \"sha256\": ${jsonStr(att.sha256)}")
                appendLine("    }$comma")
            }
            appendLine("  ]")
        } else {
            appendLine()
        }
        appendLine("}")
    }

    private fun StringBuilder.appendItemJson(item: VaultItem, isLast: Boolean) {
        val comma = if (isLast) "" else ","
        val payload = item.payload
        val categoryName = when (payload) {
            is ItemPayload.Login -> "login"
            is ItemPayload.Card -> "card"
            is ItemPayload.Bank -> "bank"
            is ItemPayload.Note -> "note"
            is ItemPayload.Identity -> "identity"
        }
        // Fixture values are synthetic test data; reveal them to write the expected JSON.
        val notesText = payload.notes.reveal { it }
        appendLine("    {")
        appendLine("      \"id\": ${jsonStr(item.id.value)},")
        appendLine("      \"category\": ${jsonStr(categoryName)},")
        appendLine("      \"createdAt\": ${item.createdAt},")
        appendLine("      \"updatedAt\": ${item.updatedAt},")
        appendLine("      \"title\": ${jsonStr(payload.title)},")
        when (payload) {
            is ItemPayload.Login -> {
                appendLine("      \"notes\": ${jsonStr(notesText)},")
                appendLine("      \"username\": ${jsonStr(payload.username)},")
                appendLine("      \"address\": ${jsonStr(payload.address)},")
                appendLine("      \"password\": ${jsonStr(payload.password.reveal { it })}")
            }
            is ItemPayload.Card -> {
                appendLine("      \"notes\": ${jsonStr(notesText)},")
                appendLine("      \"cardholderName\": ${jsonStr(payload.cardholderName)},")
                appendLine("      \"cardNumber\": ${jsonStr(payload.cardNumber.reveal { it })},")
                appendLine("      \"cardCvc\": ${jsonStr(payload.cardCvc.reveal { it })},")
                appendLine("      \"cardExpiry\": ${jsonStr(payload.cardExpiry)},")
                appendLine("      \"colour\": ${payload.colour},")
                appendLine("      \"linkedApps\": ${jsonStrArray(payload.linkedApps)}")
            }
            is ItemPayload.Bank -> {
                appendLine("      \"notes\": ${jsonStr(notesText)},")
                appendLine("      \"bankName\": ${jsonStr(payload.bankName)},")
                appendLine("      \"accountNumber\": ${jsonStr(payload.accountNumber.reveal { it })},")
                appendLine("      \"password\": ${jsonStr(payload.password.reveal { it })},")
                appendLine(
                    "      \"previousPasswords\": ${jsonStrArray(payload.previousPasswords.map { it.reveal { s -> s } })},",
                )
                appendLine("      \"cardIds\": ${jsonStrArray(payload.cardIds.map { it.value })}")
            }
            is ItemPayload.Note -> {
                appendLine("      \"notes\": ${jsonStr(notesText)}")
            }
            is ItemPayload.Identity -> {
                appendLine("      \"notes\": ${jsonStr(notesText)},")
                appendLine("      \"firstName\": ${jsonStr(payload.firstName)},")
                appendLine("      \"lastName\": ${jsonStr(payload.lastName)},")
                appendLine("      \"email\": ${jsonStr(payload.email)},")
                appendLine("      \"phone\": ${jsonStr(payload.phone)},")
                appendLine("      \"address\": ${jsonStr(payload.address)},")
                appendLine("      \"company\": ${jsonStr(payload.company)}")
            }
        }
        appendLine("    }$comma")
    }

    private fun jsonStr(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
        append('"')
    }

    private fun jsonStrArray(values: List<String>): String =
        values.joinToString(prefix = "[", postfix = "]", separator = ", ") { jsonStr(it) }

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) {
            val v = byte.toInt() and 0xff
            append(HexDigits[v ushr 4])
            append(HexDigits[v and 0x0f])
        }
    }

    private companion object {
        const val DevicePassphrase = "fixture-passphrase-1"
        const val ExportPassphrase = "fixture-passphrase-2"
        const val HexDigits = "0123456789abcdef"
    }
}
