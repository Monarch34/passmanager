package com.passmanager.vault

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.VaultBody
import com.passmanager.format.VaultContents

/**
 * For every id the side whose last event is newer wins, and the destination wins ties. An event is
 * an item's `updatedAt` or a deletion's `deletedAt`; absence is none, so a file that does not mention
 * an item never removes it.
 *
 * The file's times are clamped to now as it is read: a forged future time then loses to the next
 * real edit here.
 *
 * One of the two payloads is taken whole, never a mix, which neither device ever wrote.
 */
internal object Merge {

    fun of(
        destination: VaultContents,
        source: VaultContents,
        now: Long,
    ): MergeResult {
        val here = normalise(destination.items, destination.deletions, clamp = false, now = now)
        // Only the file is untrusted, so only its times are clamped.
        val there = normalise(source.items, source.deletions, clamp = true, now = now)

        val items = ArrayList<VaultItem>(here.size + there.size)
        val deletions = ArrayList<VaultBody.Deletion>()
        val added = ArrayList<VaultItem>()
        val replaced = ArrayList<VaultItem>()
        val removed = ArrayList<VaultItem>()
        var unchanged = 0
        var newerHere = 0
        var deletedHere = 0

        for (id in here.keys + there.keys) {
            val mine = here[id]
            val theirs = there[id]
            // Strictly greater: a tie leaves the destination as it was.
            val winner = when {
                mine == null -> theirs
                theirs == null -> mine
                theirs.at > mine.at -> theirs
                else -> mine
            }
            when (winner) {
                is Side.Present -> {
                    items += winner.item
                    when {
                        mine == null -> added += winner.item
                        winner === theirs -> replaced += winner.item
                        else -> {
                            unchanged++
                            // Clamped like the file's time: a future date does not make an entry newer.
                            if (theirs is Side.Present && theirs.at < minOf(mine.at, now)) newerHere++
                        }
                    }
                }
                is Side.Deleted -> {
                    deletions += VaultBody.Deletion(id, winner.at)
                    // Named only if it is here now; otherwise the owner sees nothing go.
                    if (mine is Side.Present) removed += mine.item else if (theirs is Side.Present) deletedHere++
                }
                null -> Unit
            }
        }

        return MergeResult(
            contents = destination.with(items, deletions).adoptingUnknownMembersOf(source),
            preview = ImportPreview(
                added = added,
                replaced = replaced,
                removed = removed,
                unchanged = unchanged,
                newerHere = newerHere,
                deletedHere = deletedHere,
            ),
            kept = items.mapTo(HashSet()) { it.id },
        )
    }

    /**
     * One outcome per id, by the same rule: a body may name an id as both present and deleted, or hold
     * it twice.
     */
    private fun normalise(
        items: List<VaultItem>,
        deletions: List<VaultBody.Deletion>,
        clamp: Boolean,
        now: Long,
    ): Map<ItemId, Side> {
        // Linked, so that a merge keeps the order of the entries.
        val out = LinkedHashMap<ItemId, Side>(items.size + deletions.size)
        for (item in items) {
            val settled = if (!clamp) item else item.copy(
                createdAt = minOf(item.createdAt, now),
                updatedAt = minOf(item.updatedAt, now),
            )
            val existing = out[settled.id]
            if (existing == null || settled.updatedAt > existing.at) {
                out[settled.id] = Side.Present(settled)
            }
        }
        for (deletion in deletions) {
            val at = if (clamp) minOf(deletion.deletedAt, now) else deletion.deletedAt
            val existing = out[deletion.id]
            if (existing == null || at > existing.at) out[deletion.id] = Side.Deleted(at)
        }
        return out
    }

    private sealed interface Side {
        val at: Long

        class Present(val item: VaultItem) : Side {
            override val at: Long get() = item.updatedAt
        }

        class Deleted(override val at: Long) : Side
    }
}

internal class MergeResult(
    val contents: VaultContents,
    val preview: ImportPreview,
    private val kept: Set<ItemId>,
) {
    /** An item keeps its attachments even when the file's version of it won. */
    fun keeps(id: ItemId): Boolean = id in kept
}

/** What an import would do. [removed] holds whole items so that the owner is told their names. */
public class ImportPreview internal constructor(
    public val added: List<VaultItem>,
    public val replaced: List<VaultItem>,
    public val removed: List<VaultItem>,
    public val unchanged: Int,
    /** Entries the file holds an older version of; this vault's stays. */
    public val newerHere: Int,
    /** Entries the file holds that were deleted here later; they stay deleted. */
    public val deletedHere: Int,
) {
    /** Whole attachments of the file that this vault does not hold whole. Filled in by the session. */
    public var attachmentsAdded: Int = 0
        internal set

    /** Damaged in the file and not whole here: not imported (R-IMPORT-04). Filled in by the session. */
    public var attachmentsDamaged: Int = 0
        internal set

    /** Agreeing would change nothing. The file may still differ: see [newerHere] and [deletedHere]. */
    public val isEmpty: Boolean
        get() = added.isEmpty() && replaced.isEmpty() && removed.isEmpty() && attachmentsAdded == 0
}
