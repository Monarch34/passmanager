package com.passmanager.domain.item

import kotlinx.serialization.Serializable

/** Times are Unix epoch milliseconds. */
@Serializable
public data class VaultItem(
    public val id: ItemId,
    public val createdAt: Long,
    /**
     * Moved only by an edit of the content, never by an attachment or a new key: it would then win a
     * merge against a real edit.
     */
    public val updatedAt: Long,
    public val payload: ItemPayload,
) {
    public val category: ItemCategory get() = payload.category

    /** [updatedAt] moves only if [payload] differs: saving without a change is not an edit. */
    public fun edited(payload: ItemPayload, now: Long): VaultItem = VaultItem(
        id = id,
        createdAt = createdAt,
        updatedAt = if (payload == this.payload) updatedAt else now,
        payload = payload,
    )

    /** Strictly newer, with both times clamped to [now] so that a forged future time does not win. */
    public fun supersedes(other: VaultItem, now: Long): Boolean {
        require(id == other.id) { "merge compares one item against itself, not two items" }
        return minOf(updatedAt, now) > minOf(other.updatedAt, now)
    }
}
