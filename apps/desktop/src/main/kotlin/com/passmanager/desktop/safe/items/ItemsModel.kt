package com.passmanager.desktop.safe.items

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.design.BrandQuery
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.safe.data.ChosenFiles
import com.passmanager.desktop.safe.session.Refusal
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.desktop.ui.components.BrandMarks
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.VaultSession
import kotlinx.coroutines.Job
import java.text.Collator

/** The entries of the open safe: the list and what narrows it, reading one, saving and deleting. */
class ItemsModel(private val access: VaultAccess, private val clipboard: SecureClipboard, chosen: ChosenFiles) {

    private val sessions = access.sessions

    val attachments = AttachmentsModel(access, chosen)

    var items by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** The logos [items] wear; matched off the drawing thread, gone when the safe locks. */
    val brands = BrandMarks(access.scope, access.worker)

    private var typed by mutableStateOf("")
    private var searching: Job? = null

    /** What the last search that ended found. Null while nothing is looked for. */
    private var found by mutableStateOf<Set<ItemId>?>(null)

    var query: String
        get() = typed
        set(value) {
            typed = value
            search()
        }

    /** The one kind the list shows, or null for all. */
    var kind by mutableStateOf<ItemCategory?>(null)

    /** Whether the list shows less than the whole safe. */
    val narrowed: Boolean get() = kind != null || query.isNotBlank()

    /** What an editor's save is taking to disk. */
    private var beingSaved by mutableStateOf<VaultItem?>(null)

    /** Set while an editor's save is on its way to disk; no other is taken meanwhile. */
    val saving: Boolean get() = beingSaved != null

    fun isSaving(id: ItemId): Boolean = beingSaved?.id == id

    init {
        // Before the key goes: locking destroys every secret field the session held (ADR-0013 §3),
        // and nothing on screen may still be drawing one when it does.
        sessions.onLocked {
            items = emptyList()
            brands.clear()
            showAll()
        }
    }

    /** What the list shows: [items] narrowed by [query] and [kind]. */
    val visibleItems: List<VaultItem> by derivedStateOf {
        val matches = found
        items.filter { (matches == null || it.id in matches) && (kind == null || it.category == kind) }
    }

    /**
     * Looks for [query] on the worker: the vault answers nothing while a save has it, and the window
     * must not wait for that (R-FLOW-06). The last thing typed wins.
     */
    private fun search() {
        searching?.cancel()
        val sought = query
        val open = sessions.session
        if (sought.isBlank() || open == null) {
            found = null
            return
        }
        searching = access.read(
            "The safe couldn't be searched.",
            work = { open.search(sought).mapTo(HashSet()) { it.id } },
        ) { found = it }
    }

    fun showAll() {
        query = ""
        kind = null
    }

    /** Takes the entries from the open vault. */
    fun reload() = show(sessions.session?.items.orEmpty().byTitle())

    /** A backup changed the entries, or brought attachments to them. */
    fun restored() {
        attachments.restored()
        reload()
    }

    fun item(id: String): VaultItem? = items.firstOrNull { it.id.value == id }

    /** [item] as the owner last saved it, on disk yet or not: an editor that began from less would undo that save. */
    fun toEdit(item: VaultItem): VaultItem = beingSaved?.takeIf { it.id == item.id } ?: item

    /**
     * The entries [item] is tied to. A bank names its cards; the tie is as worth seeing from the
     * card, so there it is found by asking which banks name it.
     */
    fun relatedTo(item: VaultItem): List<VaultItem> = when (val payload = item.payload) {
        is ItemPayload.Bank -> payload.cardIds.mapNotNull { id -> items.firstOrNull { it.id == id } }
        is ItemPayload.Card -> items.filter { (it.payload as? ItemPayload.Bank)?.cardIds?.contains(item.id) == true }
        else -> emptyList()
    }

    /**
     * [onSaved] runs only once the entry is on disk, so an editor whose save failed stays open (R-FLOW-07).
     * [from] is what was edited: a backup restored meanwhile may have brought a newer version of it,
     * which this one would silently undo (R-DESKTOP-46).
     */
    fun save(item: VaultItem, from: VaultItem? = null, onSaved: () -> Unit = {}) {
        // A second press while the first save is on its way would close the editor twice.
        if (saving) return
        beingSaved = item
        change(
            "This entry couldn't be saved. Check that the disk has free space, then try again.",
            settled = { beingSaved = null },
            onDone = onSaved,
        ) { vault ->
            val kept = vault.items.firstOrNull { it.id == item.id }
            if (from != null && kept != null && kept.updatedAt > from.updatedAt) throw Refusal(ChangedMeanwhile)
            vault.save(item)
        }
    }

    fun delete(id: ItemId, onDeleted: () -> Unit = {}) {
        val now = now()
        change("This entry couldn't be deleted. Try again.", onDone = onDeleted) { it.delete(id, now) }
    }

    /** A secret is taken back off the clipboard after the interval the settings name. */
    fun copy(value: String, sensitive: Boolean) = clipboard.copy(value, sensitive)

    /** The time an edit is stamped with. */
    fun now(): Long = access.clock()

    private fun change(
        failed: String,
        settled: () -> Unit = {},
        onDone: () -> Unit,
        work: (VaultSession) -> Unit,
    ) {
        val open = sessions.session ?: return settled()
        access.change(failed, settled = settled, work = { work(open); open.items.byTitle() }) {
            show(it)
            onDone()
        }
    }

    /** Shows [entries] and has their logos matched; the tiles draw letters until they arrive. */
    private fun show(entries: List<VaultItem>) {
        items = entries
        search()
        brands.present(entries.map { it.id.value to it.brandQuery() })
    }
}

/**
 * In the order the phone lists them (R-FLOW-15). This collator spells a number where the phone's
 * counts it, so every number is given one width: "Scan 9" then comes before "Scan 12".
 */
private fun List<VaultItem>.byTitle(): List<VaultItem> {
    val alphabet = Collator.getInstance()
    return map { item ->
        val title = item.payload.title.trim().replace(Digits) { it.value.padStart(NumberWidth, '0') }
        alphabet.getCollationKey(title) to item
    }.sortedBy { it.first }.map { it.second }
}

private val Digits = Regex("\\d+")

private const val ChangedMeanwhile =
    "This entry was changed by a backup while you were editing it, so nothing was saved. " +
        "Copy what you typed, then open the entry again."

// As long as a card number, the longest a title is likely to hold.
private const val NumberWidth = 19

/**
 * What an entry is recognised by, as on the phone. Only a login's address is a web address — an
 * identity's is where somebody lives — and a bank is better known by its bank than by its
 * owner's title.
 */
private fun VaultItem.brandQuery(): BrandQuery = when (val p = payload) {
    is ItemPayload.Login -> BrandQuery(p.address, p.title)
    is ItemPayload.Bank -> BrandQuery("", p.bankName.ifBlank { p.title })
    is ItemPayload.Card, is ItemPayload.Note, is ItemPayload.Identity -> BrandQuery("", p.title)
}
