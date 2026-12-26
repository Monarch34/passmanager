package com.passmanager.format

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

/** Everything inside the seal, as JSON. */
@Serializable
public data class VaultBody(
    public val items: List<VaultItem> = emptyList(),
    /**
     * An id and a time, never a title, which would outlive the deleted item. Without this, importing an
     * older export would bring the item back.
     *
     * Never pruned: the oldest are the ones an old export needs.
     */
    public val deletions: List<Deletion> = emptyList(),
    /**
     * The ids of the attachments an export carries; empty on a device.
     *
     * Each attachment record has its own tag, but only this list puts the set under one: without it, a
     * record could be removed unnoticed.
     */
    public val attachments: List<String> = emptyList(),
    /**
     * How many times this vault was written: each write stores what it read plus one, so that an older
     * copy can be told from the current one (ADR-0014).
     *
     * 0 when absent: in a body from before schema 2, and in an export.
     */
    public val generation: Long = 0,
) {
    @Serializable
    public data class Deletion(public val id: ItemId, public val deletedAt: Long)
}

/**
 * Keeps top-level members it does not know, so that an older app re-saving the vault does not
 * destroy what a newer one added.
 *
 * Unknown members inside an item's payload are lost: a field that must not be dropped has to raise
 * `minSchema`, and older readers then refuse the file.
 */
internal object VaultBodyCodec {

    private val json = Json {
        // What must not be ignored is gated by minSchema instead.
        ignoreUnknownKeys = true
        encodeDefaults = false
        classDiscriminator = "type"
    }

    private val knownMembers = setOf("items", "deletions", "attachments", "generation")

    fun encode(body: VaultBody, preserved: JsonObject): String {
        val encoded = json.encodeToJsonElement(body) as JsonObject
        if (preserved.isEmpty()) return json.encodeToString(JsonObject.serializer(), encoded)
        // Known members first, in declaration order, so that the bytes do not depend on a map's order.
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
     * This module writes six levels. Without a limit, a run of `[` in a foreign export overflows the
     * parser's stack.
     */
    private const val MaxDepth = 32

    /** Ignores brackets inside strings. */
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
