package com.passmanager.autofill

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.RequiredField
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.commonUsernames
import com.passmanager.domain.password.PasswordGenerator
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.domain.site.isSameSite
import com.passmanager.session.VaultAccess
import com.passmanager.ui.components.LongestPassword
import com.passmanager.vault.VaultSession
import kotlinx.coroutines.Job

/** [usernames] are offered for an empty username. */
class NewAccount(
    val address: String,
    title: String,
    username: String,
    password: String,
    /** The owner did not type [password], so it can be read from the start (R-FLOW-23). */
    val drawn: Boolean,
    val usernames: List<String>,
    /** One without a username would then not say which account it is (R-AUTOFILL-14). */
    val siteUsesUsernames: Boolean,
) {
    /** Made once: a save tried again writes the same entry, not a second one. */
    val id: ItemId = ItemId.random()

    var title by mutableStateOf(title)
    var username by mutableStateOf(username)
    var password by mutableStateOf(password)

    /** Until a save has looked, nothing is named as missing (R-FLOW-09). */
    var checked by mutableStateOf(false)
        internal set

    /** In the form's order (R-FLOW-08). */
    val gaps: List<RequiredField>
        get() = RequiredField.of(ItemCategory.LOGIN).filterNot { field ->
            field.isFilledBy(
                when (field) {
                    RequiredField.TITLE -> title
                    RequiredField.PASSWORD -> password
                    else -> error("a login has no field for $field")
                },
            )
        }
}

/**
 * [onSaved] hears of the account once it is in the vault and not before: a password that reached only the page
 * would lock the owner out (R-AUTOFILL-07). With [typed] the page has it already, and it is only saved.
 */
class NewAccountModel(
    private val access: VaultAccess,
    val form: LoginForm,
    private val siteName: (String) -> String?,
    private val typed: Typed? = null,
    private val onSaved: (Filling) -> Unit,
) {
    private val session: VaultSession? get() = access.sessions.session
    private val failure = access.failure

    val onlySaves: Boolean = typed != null

    /** Null where none is drawn: the page takes less than the shortest, or has its password already. */
    val longest: Int? = minOf(form.limit ?: LongestPassword, LongestPassword)
        .takeIf { it >= PasswordRecipe.MinLength }.takeUnless { onlySaves }

    var draft by mutableStateOf<NewAccount?>(null)
        private set

    var saving by mutableStateOf(false)
        private set

    /** The saved login that is the same account as [draft], while the owner is asked about it. */
    var same by mutableStateOf<VaultItem?>(null)
        private set

    private var starting: Job? = null

    val failureMessage: String? get() = failure.message

    init {
        access.sessions.onLocked {
            draft = null
            same = null
        }
    }

    /**
     * [then] runs once [draft] is in place, and not at all if the vault was locked meanwhile. [settled] runs just
     * before it, and also where no draft could be made.
     */
    fun start(then: () -> Unit = {}, settled: () -> Unit = {}) {
        val open = session ?: return
        failure.clear()
        // The last tap counts: a second draft must not take the place of one already typed into.
        starting?.cancel()
        starting = access.read(
            failed = "The new login couldn't be started. Try again.",
            work = {
                val address = "https://${form.host}"
                // On a sign-in page the owner has an account already, and types the password it has.
                val drawn = if (form.kind == LoginForm.Kind.SignUp) longest?.let(::strongPassword) else null
                val items = open.items
                val own = items.filter { isSameSite(it.address, form.host) }
                NewAccount(
                    address,
                    siteName(address) ?: form.host,
                    username = typed?.username.orEmpty(),
                    // As text: the field it goes into holds text (ADR-0013 §4).
                    password = typed?.password?.reveal { it } ?: drawn.orEmpty(),
                    drawn = drawn != null,
                    // The site's own first: after a refused sign-up, or on a reset page, it is one of those.
                    usernames = listOf(own, items).flatMap { it.commonUsernames(OfferedUsernames) }
                        .distinct().take(OfferedUsernames),
                    siteUsesUsernames = own.any { it.username.isNotEmpty() },
                )
            },
            settled = settled,
        ) {
            draft = it
            then()
        }
    }

    /** An account without a username would then fill nothing. */
    val asksOnlyUsername: Boolean = form.username != null && form.passwords.isEmpty()

    fun lacksUsername(account: NewAccount): Boolean =
        account.username.isBlank() && (asksOnlyUsername || account.siteUsesUsernames)

    /** The page would cut it, and the site would keep another password than the vault (R-AUTOFILL-15). */
    fun isTooLong(account: NewAccount): Boolean = form.cuts(account.password.length)

    /** Without a question: a password drawn here was used nowhere yet. */
    fun cancel() {
        if (saving) return
        starting?.cancel()
        failure.clear()
        draft = null
        same = null
    }

    /** Only asks, by [same], when the vault has this account already. */
    fun save() = write(agreed = null)

    fun replace() {
        same?.let { write(agreed = it.id) }
    }

    fun keep() {
        same = null
    }

    /** [agreed] is the one login that may be changed without asking. */
    private fun write(agreed: ItemId?) {
        val account = draft ?: return
        val open = session ?: return
        if (saving) return
        account.checked = true
        if (account.gaps.isNotEmpty() || lacksUsername(account) || isTooLong(account)) return
        saving = true
        // Made once: what is typed while it is being written reaches neither the vault nor the page.
        val login = ItemPayload.Login(
            account.title,
            username = account.username,
            address = account.address,
            password = SecretText.of(account.password),
        )
        val now = System.currentTimeMillis()
        val made = VaultItem(account.id, createdAt = now, updatedAt = now, login)
        fun isWritten(entry: VaultItem) = entry.id == made.id || entry.id == agreed
        access.change(
            if (onlySaves) {
                NotSaved
            } else {
                "This login couldn't be saved, so nothing was filled. Check that the phone has free storage, then try again."
            },
            work = { open.saveUnlessTaken(made, agreed) },
            settled = {
                saving = false
                same = null
            },
            wrote = ::isWritten,
        ) { entry ->
            if (isWritten(entry)) {
                // From the entry: the username is filled as the vault spells it.
                val saved = entry.payload as ItemPayload.Login
                onSaved(Filling(saved.username, saved.password))
            } else {
                same = entry
            }
        }
    }

    fun dismissFailure() = failure.clear()
}

/**
 * Writes [made], unless a login of its site has its username (R-AUTOFILL-14): that one is returned instead, or
 * gets the password if it is the one the owner [agreed] to.
 *
 * It looks from inside the save, since the application may have changed the entries up to then. [Taken] is the
 * way out that writes nothing. [made]'s password is erased where it was not written: nobody else has it.
 */
internal fun VaultSession.saveUnlessTaken(made: VaultItem, agreed: ItemId?): VaultItem {
    var entry = made
    var written = false
    try {
        save { entries ->
            val same = entries.firstOrNull { it.id != made.id && it.isSameAccount(made) }
            if (same != null) {
                if (same.id != agreed) throw Taken(same)
                entry = same.withPassword((made.payload as ItemPayload.Login).password, made.updatedAt)
            }
            listOf(entry)
        }
        written = true
    } catch (taken: Taken) {
        return taken.by
    } finally {
        // From the write on it is the vault's, and what the page is filled with.
        if (!written) (made.payload as ItemPayload.Login).password.destroy()
    }
    return entry
}

private class Taken(val by: VaultItem) : Exception()

private fun VaultItem.isSameAccount(other: VaultItem): Boolean =
    isSameSite(address, other.address) && username.equals(other.username, ignoreCase = true)

internal const val NotSaved = "This login couldn't be saved. Check that the phone has free storage, then try again."

internal fun VaultItem.withPassword(password: SecretText, now: Long): VaultItem =
    edited((payload as ItemPayload.Login).copy(password = password), now)

/** Trimmed; empty when it has none. */
internal val VaultItem.username: String get() = (payload as? ItemPayload.Login)?.username.orEmpty().trim()

/** As text: the field it goes into holds text (ADR-0013 §4). */
internal fun strongPassword(longest: Int): String =
    PasswordGenerator.generate(PasswordRecipe(length = minOf(longest, PasswordRecipe.DefaultLength))).reveal { it }

private const val OfferedUsernames = 3
