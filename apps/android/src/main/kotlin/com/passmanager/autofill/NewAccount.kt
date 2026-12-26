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

/** A login as it is being written for a page. [usernames] are what an empty username may be filled from. */
class NewAccount(
    val address: String,
    title: String,
    username: String,
    password: String,
    /** [password] is one the owner did not type, which can be read from the start (R-FLOW-23). */
    val drawn: Boolean,
    val usernames: List<String>,
    /** A login of the site has a username: one without would not say which account it is (R-AUTOFILL-14). */
    val siteUsesUsernames: Boolean,
) {
    /** Given once: a save tried again changes the same entry and adds no second one. */
    val id: ItemId = ItemId.random()

    var title by mutableStateOf(title)
    var username by mutableStateOf(username)
    var password by mutableStateOf(password)

    /** True once a save has looked. Until then nothing is named as missing (R-FLOW-09). */
    var checked by mutableStateOf(false)
        internal set

    /** What it cannot be saved without and still lacks, in the form's order (R-FLOW-08). */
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
 * A new account on its way into the vault. [onSaved] hears of it once it is in there and not
 * before: a password that reached a page and no vault would lock the owner out (R-AUTOFILL-07).
 * With [typed] it is one the page has already, which is only saved.
 */
class NewAccountModel(
    private val access: VaultAccess,
    /** What the page asks for, and how much it takes. */
    val form: LoginForm,
    private val siteName: (String) -> String?,
    private val typed: Typed? = null,
    private val onSaved: (Filling) -> Unit,
) {
    private val session: VaultSession? get() = access.sessions.session
    private val failure = access.failure

    val onlySaves: Boolean = typed != null

    /**
     * The longest password to draw for the page; null where none is drawn: even the shortest is too
     * long for it, or the page has its password.
     */
    val longest: Int? = minOf(form.limit ?: LongestPassword, LongestPassword)
        .takeIf { it >= PasswordRecipe.MinLength }.takeUnless { onlySaves }

    /** Null while none is being written. */
    var draft by mutableStateOf<NewAccount?>(null)
        private set

    /** True while a save is on its way to disk. */
    var saving by mutableStateOf(false)
        private set

    /** The saved login that [draft] turned out to be, until the owner answers [keep], or [replace] has ended. */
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
     * [then] runs once [draft] is in place, and not at all if the vault was locked meanwhile. [settled]
     * runs just before it, and also where no draft could be made.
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
                    // As text, because the field it goes into holds text (ADR-0013 §4).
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

    /** The page asks for a username and nothing else, so an account without one would fill nothing. */
    val asksOnlyUsername: Boolean = form.username != null && form.passwords.isEmpty()

    /** Whether [account] has no username where the page, or the site's other logins, make it need one. */
    fun lacksUsername(account: NewAccount): Boolean =
        account.username.isBlank() && (asksOnlyUsername || account.siteUsesUsernames)

    /** The page would cut the password, and the site keep another one than the vault (R-AUTOFILL-15). */
    fun isTooLong(account: NewAccount): Boolean = form.cuts(account.password.length)

    /** Lets go of what was typed, without a question: a password drawn here was used nowhere yet. */
    fun cancel() {
        if (saving) return
        starting?.cancel()
        failure.clear()
        draft = null
        same = null
    }

    /** Writes [draft] and fills the page; or only asks, by [same], when the vault has this account already. */
    fun save() = write(agreed = null)

    /** The owner's yes: [same] gets the new password. */
    fun replace() {
        same?.let { write(agreed = it.id) }
    }

    /** Back to the form, as it was. */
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
        // Made here, once: what is typed while it is being written reaches neither the vault nor the page.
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
 * Writes [made], unless a login of its site has its username: one account is one entry
 * (R-AUTOFILL-14). Of the one the owner [agreed] to, only the password is changed, to [made]'s.
 * Answers with the entry it wrote, or with the login that kept it from writing any.
 *
 * It looks from inside the save, at the entries as they are on the disk by then: the application
 * may have added, renamed or deleted one up to that moment. The exception is the way out of a save
 * that writes nothing; an empty answer would write the vault again as it is. The password of [made]
 * is erased where it was not written: nobody else has it.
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

/** This login with another password and nothing else changed. */
internal fun VaultItem.withPassword(password: SecretText, now: Long): VaultItem =
    edited((payload as ItemPayload.Login).copy(password = password), now)

/** The username a login is kept under, without the space around it; empty when it has none. */
internal val VaultItem.username: String get() = (payload as? ItemPayload.Login)?.username.orEmpty().trim()

/** At most [longest] characters. As text, because the field it goes into holds text (ADR-0013 §4). */
internal fun strongPassword(longest: Int): String =
    PasswordGenerator.generate(PasswordRecipe(length = minOf(longest, PasswordRecipe.DefaultLength))).reveal { it }

private const val OfferedUsernames = 3
