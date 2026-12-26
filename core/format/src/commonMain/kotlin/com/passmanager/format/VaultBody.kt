package com.passmanager.format

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Everything the vault holds, as it appears inside the seal.
 *
 * JSON rather than a hand-rolled binary encoding, because these bytes sit *inside* an
 * authentication tag: a parser here only ever sees input the vault key already vouched for,
 * so the usual argument against parsing untrusted structure does not apply. What does apply
 * is that the encoding must be identical on three platforms forever, and
 * kotlinx-serialization emits members in declaration order deterministically — the exact
 * property Foundation's `.sortedKeys` failed to provide.
 */
@Serializable
public data class VaultBody(
    public val items: List<VaultItem> = emptyList(),
    /**
     * That an item was deleted, without saying what it was.
     *
     * No title and no category: a record naming what was deleted outlives the item it names,
     * which is the opposite of deleting it. An identifier and a time are enough to stop a
     * merge resurrecting it.
     *
     * Written when an item is deleted and consumed when a file is imported: without it, any
     * export taken before a deletion would bring the item back. The knowledge that a deletion
     * happened is destroyed at the instant of the deletion, so this is the only moment it can
     * be recorded.
     *
     * They are never pruned. Any cap keeps the newest and discards the oldest, and the oldest
     * are exactly the ones an old export needs — a cap would delete the only records doing
     * any work. The cost is about sixty bytes per deletion, inside the body, re-sealed on
     * every save.
     */
    public val deletions: List<Deletion> = emptyList(),
    /**
     * The attachments this file claims to carry, by identifier.
     *
     * Only an export ever has any: on a device the attachments are separate files and this
     * list would be a second copy of a directory listing, guaranteed to drift.
     *
     * It exists because the attachment records are outside the body's seal. Each is
     * authenticated on its own, so none can be forged or altered — but the *set* of them is
     * not bound to anything, and without this list someone could delete a record from an
     * export and the import would carry on cheerfully, one scan lighter and none the wiser.
     * Naming them inside the body puts the set under the body's tag.
     */
    public val attachments: List<String> = emptyList(),
    /**
     * How many times this vault has been written: every write stores the number it read plus
     * one (ADR-0014). Inside the seal, so it cannot be changed without the key; it is how a
     * session and a device tell an older copy of the same vault from the current one, which
     * the key alone cannot do, because the key never changes.
     *
     * Absent means 0: a body written before schema 2, or an export, which is its own file
     * with its own key and carries none.
     */
    public val generation: Long = 0,
) {
    @Serializable
    public data class Deletion(public val id: ItemId, public val deletedAt: Long)
}

/**
 * Encodes and decodes the body, preserving members it does not recognise.
 *
 * ### Why unknown members are kept
 *
 * There is one canonical copy of the vault and no second store to fall back on, so a reader
 * that drops what it does not understand destroys it permanently on the next save. That is
 * not hypothetical: version 1's importer re-encoded through its payload encoder and lost
 * unknown fields at rest immediately, and the next export propagated the loss.
 *
 * It matters here because the desktop client ships *after* both apps and nothing forces a
 * phone to update. A vault written by a newer desktop and re-saved by an older phone must
 * come back intact.
 *
 * ### What is preserved, and what is not
 *
 * Unknown members at the top level are round-tripped. Unknown members *inside an item's
 * payload* are not: preserving those means every payload carrying a bag of raw JSON, which
 * pushes a serialisation type into the domain model for a case that cannot arise until a
 * second client exists. The gap is covered rather than ignored — a field that must not be
 * dropped ships with a `minSchema` bump, and an older reader then refuses the file outright
 * instead of quietly discarding it.
 */
internal object VaultBodyCodec {

    private val json = Json {
        // A newer writer's additions must not make the file unreadable. The dangerous cases
        // are gated by minSchema instead, which refuses the file rather than silently
        // mangling it.
        ignoreUnknownKeys = true
        // Absent optional fields mean their defaults, and defaults are not written back.
        // This keeps the body small and, more importantly, keeps it stable: a value that is
        // sometimes written and sometimes omitted would change the bytes without changing
        // the meaning.
        encodeDefaults = false
        classDiscriminator = "type"
    }

    private val knownMembers = setOf("items", "deletions", "attachments", "generation")

    fun encode(body: VaultBody, preserved: JsonObject): String {
        val encoded = json.encodeToJsonElement(body) as JsonObject
        if (preserved.isEmpty()) return json.encodeToString(JsonObject.serializer(), encoded)
        // Known members first and in declaration order, then whatever a newer writer added,
        // so the byte layout does not depend on the order a map happened to iterate in.
        val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(encoded)
        for ((key, value) in preserved) if (key !in knownMembers) merged[key] = value
        return json.encodeToString(JsonObject.serializer(), JsonObject(merged))
    }

    fun decode(text: String): Decoded {
        require(depthWithin(text, MaxDepth)) { "the vault body nests deeper than $MaxDepth" }
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalArgumentException("the vault body is not a JSON object")
        val body = json.decodeFromJsonElement(VaultBody.serializer(), root)
        val unknown = root.filterKeys { it !in knownMembers }
        return Decoded(body, JsonObject(unknown))
    }

    data class Decoded(val body: VaultBody, val preserved: JsonObject)

    /**
     * Brackets nested deeper than any body this module writes (six levels) by a wide margin,
     * and shallow enough for the tree parser's recursion on every platform. Without it, a run
     * of `[` in an export someone else wrote overflows the stack instead of reading as damaged.
     */
    private const val MaxDepth = 32

    /** True if bracket nesting never exceeds [limit], ignoring brackets inside strings. */
    private fun depthWithin(text: String, limit: Int): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (c in text) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '[', '{' -> if (++depth > limit) return false
                ']', '}' -> depth--
            }
        }
        return true
    }
}
