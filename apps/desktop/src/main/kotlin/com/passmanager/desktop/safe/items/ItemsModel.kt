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

class ItemsModel(private val access: VaultAccess, private val clipboard: SecureClipboard, chosen: ChosenFiles) {

    private val sessions = access.sessions

    val attachments = AttachmentsModel(access, chosen)

    var items by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    val brands = BrandMarks(access.scope, access.worker)

    private var typed by mutableStateOf("")
    private var searching: Job? = null

    /** What the last search found; null while nothing is searched for. */
    private var found by mutableStateOf<Set<ItemId>?>(null)

    var query: String
        get() = typed
        set(value) {
            typed = value
            search()
        }

    var kind by mutableStateOf<ItemCategory?>(null)

    val narrowed: Boolean get() = kind != null || query.isNotBlank()

    private var beingSaved by mutableStateOf<VaultItem?>(null)

    val saving: Boolean get() = beingSaved != null

    fun isSaving(id: ItemId): Boolean = beingSaved?.id == id

    init {
        // Locking destroys every secret field of the session, and nothing on screen may still be drawing one.
        sessions.onLocked {
            items = emptyList()
            brands.clear()
            showAll()
        }
    }

    val visibleItems: List<VaultItem> by derivedStateOf {
        val matches = found
        items.filter { (matches == null || it.id in matches) && (kind == null || it.category == kind) }
    }

    /** On the worker: the vault answers nothing while it saves, and the window must not wait. The last thing typed wins. */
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

    fun reload() = show(sessions.session?.items.orEmpty().byTitle())

    fun restored() {
        attachments.restored()
        reload()
    }

    fun item(id: String): VaultItem? = items.firstOrNull { it.id.value == id }

    /** [item] as last saved, on disk yet or not: an editor that began from less would undo that save. */
    fun toEdit(item: VaultItem): VaultItem = beingSaved?.takeIf { it.id == item.id } ?: item

    /** A bank names its cards; from a card, the banks that name it. */
    fun relatedTo(item: VaultItem): List<VaultItem> = when (val payload = item.payload) {
        is ItemPayload.Bank -> payload.cardIds.mapNotNull { id -> items.firstOrNull { it.id == id } }
        is ItemPayload.Card -> items.filter { (it.payload as? ItemPayload.Bank)?.cardIds?.contains(item.id) == true }
        else -> emptyList()
    }

    /**
     * [onSaved] runs only once the entry is on disk. [from] is what was edited: a restored backup may have brought a newer
     * version meanwhile, which this save would silently undo.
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
            vault.eraseWithLock(listOf(item))
            val kept = vault.items.firstOrNull { it.id == item.id }
            if (from != null && kept != null && kept.updatedAt > from.updatedAt) throw Refusal(ChangedMeanwhile)
            vault.save(item)
        }
    }

    fun delete(id: ItemId, onDeleted: () -> Unit = {}) {
        val now = now()
        change("This entry couldn't be deleted. Try again.", onDone = onDeleted) { it.delete(id, now) }
    }

    fun copy(value: String, sensitive: Boolean) = clipboard.copy(value, sensitive)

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

    private fun show(entries: List<VaultItem>) {
        items = entries
        search()
        brands.present(entries.map { it.id.value to it.brandQuery() })
    }
}

/** In the phone's order. The collator compares digits one by one, so numbers are padded: "Scan 9" before "Scan 12". */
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

// As long as a card number.
private const val NumberWidth = 19

/** Only a login's address is a web address; an identity's is where somebody lives. */
private fun VaultItem.brandQuery(): BrandQuery = when (val p = payload) {
    is ItemPayload.Login -> BrandQuery(p.address, p.title)
    is ItemPayload.Bank -> BrandQuery("", p.bankName.ifBlank { p.title })
    is ItemPayload.Card, is ItemPayload.Note, is ItemPayload.Identity -> BrandQuery("", p.title)
}
