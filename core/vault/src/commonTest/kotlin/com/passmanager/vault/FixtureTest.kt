package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.VaultBody
import com.passmanager.testing.TestData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

class FixtureTest {

    private val minimumArgon2 = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    @Test
    fun `R-VAULT-11 the fixtures are byte for byte the ones first written`() {
        // A fixture changed together with the code would pass the two tests below and prove
        // nothing about files already on phones. A new format gets a new file instead.
        val pinned = mapOf(
            "vault/v2-device.json" to "8e54f81bd985db648df83cfb285ca1ef98785206b40af219cfaafc7b6ecf51ee",
            "vault/v2-device.pmvault" to "8981e87702cc7271fe5a20801ddf34dc9b2d68cdc8a0eff6f9345d581bb2872f",
            "vault/v2-export.json" to "7acf251519c29ce4ac4effb0366f76f991dea6aa605fa6e25872030366b4445a",
            "vault/v2-export.pmvault" to "cec87e7ac8ac807be1826ec1f9c4c7cb140d1fa43463f4c2816f2d1e1cab11fc",
            "vault/v2-device-schema2.json" to "7ac26163635e43a9de3b0cd88c7c329aeeb0ed391f578a77973d09a15907d801",
            "vault/v2-device-schema2.pmvault" to "711eab3a2e1964dd69b0309b4f6703690f78caa73063d0ae30c47184af1afca0",
        )
        for ((path, digest) in pinned) {
            assertEquals(digest, sha256(TestData.fixture(path)).toHex(), path)
        }
    }

    @Test
    fun `R-VAULT-11 a device vault written by an earlier build opens and yields the same items`() {
        val vaultBytes = TestData.fixture("vault/v2-device.pmvault")
        val expectedText = TestData.fixture("vault/v2-device.json").decodeToString()
        val expected = parseJson(expectedText).asObject()

        val store = InMemoryVaultStore().apply { bytes = vaultBytes }
        val blobs = InMemoryBlobs()
        val result = Secret.ofUtf8(DevicePassphrase).use { Vault.unlock(store, blobs, it) }
        val session = assertIs<UnlockResult.Unlocked>(result).session
        try {
            assertItemsMatch(expected.arr("items"), session.items)
            assertDeletionsMatch(expected.arr("deletions"), session.deletions)
        } finally {
            session.lock()
        }
    }

    @Test
    fun `R-VAULT-11 a schema-1 device vault opens as generation 0 and its next write is 1`() {
        val store = InMemoryVaultStore().apply { bytes = TestData.fixture("vault/v2-device.pmvault") }
        val record = Remembered()
        val result = Secret.ofUtf8(DevicePassphrase).use { Vault.unlock(store, InMemoryBlobs(), it, record) }
        val session = assertIs<UnlockResult.Unlocked>(result).session
        try {
            assertEquals(0L, record.generation)
            session.save(session.items.first())
            assertEquals(1L, record.generation)
        } finally {
            session.lock()
        }
    }

    @Test
    fun `R-VAULT-11 a schema-2 device vault opens with the same items and its generation`() {
        val vaultBytes = TestData.fixture("vault/v2-device-schema2.pmvault")
        val expected = parseJson(TestData.fixture("vault/v2-device-schema2.json").decodeToString())

        val store = InMemoryVaultStore().apply { bytes = vaultBytes }
        val record = Remembered()
        val result = Secret.ofUtf8(DevicePassphrase).use { Vault.unlock(store, InMemoryBlobs(), it, record) }
        val session = assertIs<UnlockResult.Unlocked>(result).session
        try {
            assertItemsMatch(expected.arr("items"), session.items)
            assertDeletionsMatch(expected.arr("deletions"), session.deletions)
            assertEquals(expected.num("generation"), record.generation)
        } finally {
            session.lock()
        }
    }

    private class Remembered : FreshnessRecord {
        var generation: Long? = null
        override fun highest(vaultId: String): Long? = null
        override fun record(vaultId: String, generation: Long) {
            this.generation = generation
        }
    }

    @Test
    fun `R-VAULT-11 an export written by an earlier build imports with the same items and attachment`() {
        val exportBytes = TestData.fixture("vault/v2-export.pmvault")
        val expectedText = TestData.fixture("vault/v2-export.json").decodeToString()
        val expected = parseJson(expectedText).asObject()

        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8("receiver-passphrase").use {
            Vault.create(store, blobs, it, minimumArgon2)
        }
        try {
            val read = Secret.ofUtf8(ExportPassphrase).use {
                session.read(exportBytes, it, now = ImportNow)
            }
            val ready = assertIs<ImportRead.Ready>(read)
            ready.apply()

            assertItemsMatch(expected.arr("items"), session.items)
            assertDeletionsMatch(expected.arr("deletions"), session.deletions)
            assertAttachmentsMatch(expected.arr("attachments"), session)
        } finally {
            session.lock()
        }
    }

    private fun assertItemsMatch(expectedList: List<JsonElement>, actualItems: List<VaultItem>) {
        assertEquals(expectedList.size, actualItems.size, "item count mismatch")
        val byId = actualItems.associateBy { it.id.value }
        for (entry in expectedList) {
            val obj = entry.asObject()
            val id = obj.str("id")
            val item = assertNotNull(byId[id], "missing item $id")
            assertEquals(obj.num("createdAt"), item.createdAt, "createdAt for $id")
            assertEquals(obj.num("updatedAt"), item.updatedAt, "updatedAt for $id")
            assertEquals(obj.str("title"), item.payload.title, "title for $id")
            // Fixture assertions compare synthetic decrypted values against the pinned JSON.
            assertEquals(obj.str("notes"), item.payload.notes.reveal { it }, "notes for $id")
            assertPayloadMatch(obj, item.payload, id)
        }
    }

    private fun assertPayloadMatch(expected: JsonObject, payload: ItemPayload, id: String) {
        when (val category = expected.str("category")) {
            "login" -> {
                val login = assertIs<ItemPayload.Login>(payload)
                assertEquals(expected.str("username"), login.username, "username for $id")
                assertEquals(expected.str("address"), login.address, "address for $id")
                assertEquals(expected.str("password"), login.password.reveal { it }, "password for $id")
            }
            "card" -> {
                val card = assertIs<ItemPayload.Card>(payload)
                assertEquals(expected.str("cardholderName"), card.cardholderName, "cardholderName for $id")
                assertEquals(expected.str("cardNumber"), card.cardNumber.reveal { it }, "cardNumber for $id")
                assertEquals(expected.str("cardCvc"), card.cardCvc.reveal { it }, "cardCvc for $id")
                assertEquals(expected.str("cardExpiry"), card.cardExpiry, "cardExpiry for $id")
                assertEquals(expected.num("colour").toInt(), card.colour, "colour for $id")
                assertEquals(expected.strList("linkedApps"), card.linkedApps, "linkedApps for $id")
            }
            "bank" -> {
                val bank = assertIs<ItemPayload.Bank>(payload)
                assertEquals(expected.str("bankName"), bank.bankName, "bankName for $id")
                assertEquals(expected.str("accountNumber"), bank.accountNumber.reveal { it }, "accountNumber for $id")
                assertEquals(expected.str("password"), bank.password.reveal { it }, "password for $id")
                assertEquals(
                    expected.strList("previousPasswords"),
                    bank.previousPasswords.map { it.reveal { s -> s } },
                    "previousPasswords for $id",
                )
                assertEquals(expected.strList("cardIds"), bank.cardIds.map { it.value }, "cardIds for $id")
            }
            "note" -> {
                assertIs<ItemPayload.Note>(payload)
            }
            "identity" -> {
                val identity = assertIs<ItemPayload.Identity>(payload)
                assertEquals(expected.str("firstName"), identity.firstName, "firstName for $id")
                assertEquals(expected.str("lastName"), identity.lastName, "lastName for $id")
                assertEquals(expected.str("email"), identity.email, "email for $id")
                assertEquals(expected.str("phone"), identity.phone, "phone for $id")
                assertEquals(expected.str("address"), identity.address, "address for $id")
                assertEquals(expected.str("company"), identity.company, "company for $id")
            }
            else -> error("unexpected fixture category: $category")
        }
    }

    private fun assertDeletionsMatch(expectedList: List<JsonElement>, actualDeletions: List<VaultBody.Deletion>) {
        assertEquals(expectedList.size, actualDeletions.size, "deletion count mismatch")
        val byId = actualDeletions.associateBy { it.id.value }
        for (entry in expectedList) {
            val obj = entry.asObject()
            val id = obj.str("id")
            val deletion = assertNotNull(byId[id], "missing deletion $id")
            assertEquals(obj.num("deletedAt"), deletion.deletedAt, "deletedAt for $id")
        }
    }

    private fun assertAttachmentsMatch(expectedList: List<JsonElement>, session: VaultSession) {
        for (entry in expectedList) {
            val obj = entry.asObject()
            val itemId = requireNotNull(ItemId.parse(obj.str("itemId"))) { "invalid itemId in fixture" }
            val attachments = session.attachments(itemId)
            val filename = obj.str("filename")
            val actual = assertNotNull(
                attachments.singleOrNull { it.filename == filename },
                "missing attachment $filename on $itemId",
            )
            assertEquals(obj.str("mimeType"), actual.mimeType, "mimeType for $filename")
            assertEquals(obj.num("size"), actual.size, "size for $filename")
            assertEquals(obj.num("createdAt"), actual.createdAt, "createdAt for $filename")

            val opened = assertNotNull(session.openAttachment(actual.id), "could not open $filename")
            opened.use { secret ->
                // Reveal synthetic fixture attachment bytes to verify size and SHA-256 digest.
                secret.reveal { bytes ->
                    assertEquals(obj.num("size"), bytes.size.toLong(), "opened size for $filename")
                    assertEquals(obj.str("sha256"), sha256(bytes).toHex(), "sha256 for $filename")
                }
            }
        }
    }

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
        const val ImportNow = 1_800_000_000_000L
        const val HexDigits = "0123456789abcdef"
    }
}

private fun parseJson(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

private fun JsonElement.asObject(): JsonObject = jsonObject

private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

private fun JsonObject.num(key: String): Long = getValue(key).jsonPrimitive.long

private fun JsonObject.arr(key: String): List<JsonElement> = getValue(key).jsonArray

private fun JsonObject.strList(key: String): List<String> = arr(key).map { it.jsonPrimitive.content }
