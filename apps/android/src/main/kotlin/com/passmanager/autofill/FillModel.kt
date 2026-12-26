package com.passmanager.autofill

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.site.isSameSite
import com.passmanager.session.VaultAccess
import com.passmanager.session.byTitle
import com.passmanager.ui.components.BrandMark
import com.passmanager.vault.VaultSession
import kotlinx.coroutines.Job

/** [password] is the vault's own field, which a lock erases. */
class Filling(val username: String, val password: SecretText)

/** Another site's login waits for the owner's yes (R-AUTOFILL-04). [onFill] hears of a new one once it is saved. */
class FillModel(
    private val access: VaultAccess,
    val form: LoginForm,
    /** Reads a file, so it is asked on the worker, as [marksOf] is. */
    siteName: (String) -> String?,
    private val marksOf: (List<VaultItem>) -> Map<ItemId, BrandMark>,
    private val onFill: (Filling) -> Unit,
) {
    private val session: VaultSession? get() = access.sessions.session
    private val failure = access.failure

    /** The logins of exactly this site. */
    var matches by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    private var typed by mutableStateOf("")

    /** Of any site. */
    var found by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /**
     * The search the list shows the result of: behind [query] until the search for that has ended. Blank while the
     * page's own logins are shown.
     */
    var answered by mutableStateOf("")
        private set

    /** Another site's login, until the owner answers [confirm] or [refuse]. */
    var asking by mutableStateOf<VaultItem?>(null)
        private set

    private var marks by mutableStateOf<Map<ItemId, BrandMark>>(emptyMap())

    /** While it has a draft, that is shown in place of the logins. */
    val account = NewAccountModel(access, form, siteName, onSaved = onFill)

    private var searching: Job? = null
    private var filling: Job? = null

    val failureMessage: String? get() = failure.message

    init {
        access.sessions.onLocked {
            matches = emptyList()
            typed = ""
            found = emptyList()
            answered = ""
            asking = null
            marks = emptyMap()
        }
    }

    var query: String
        get() = typed
        set(value) {
            typed = value
            search()
        }

    /** Null while it is being looked for, and for a site without one. */
    fun markOf(login: VaultItem): BrandMark? = marks[login.id]

    /**
     * Starts a new account where the page asks for one and the site has no login here. With one there is none: a
     * site that refuses a sign-up shows the form again, and a second account would leave two passwords for it.
     * [then] runs once that is in place, and not at all if the vault was locked meanwhile.
     */
    fun load(then: () -> Unit = {}) {
        val open = session ?: return
        fun shown() {
            then()
            // Last, since nothing waits for them; of every login, since a search finds any.
            access.read(
                failed = null,
                work = { marksOf(open.items.filter { it.payload is ItemPayload.Login }) },
            ) { marks = it }
        }
        list { if (form.kind == LoginForm.Kind.SignUp && matches.isEmpty()) account.start(::shown) else shown() }
    }

    private fun list(then: () -> Unit = {}) {
        val open = session ?: return
        access.read(failed = null, work = { open.items.filter { isSameSite(it.address, form.host) }.logins() }) {
            matches = it
            then()
        }
        search()
    }

    private fun search() {
        searching?.cancel()
        val sought = typed
        val open = session
        if (sought.isBlank() || open == null) {
            found = emptyList()
            answered = ""
            return
        }
        searching = access.read("The vault couldn't be searched.", work = { open.search(sought).logins() }) {
            found = it
            answered = sought
        }
    }

    fun choose(item: VaultItem) {
        // The last tap counts: what an earlier one started neither fills nor comes up in front.
        filling?.cancel()
        account.cancel()
        if (isSameSite(item.address, form.host)) fill(item) else asking = item
    }

    fun startNew() {
        filling?.cancel()
        account.start()
    }

    fun confirm() {
        val item = asking ?: return
        asking = null
        fill(item)
    }

    fun refuse() {
        asking = null
    }

    /** Reads the vault again: the application may have changed or deleted the login since it was listed here. */
    private fun fill(item: VaultItem) {
        val open = session ?: return
        failure.clear()
        filling = access.read(
            "The form couldn't be filled. Try again.",
            work = {
                open.refresh()
                open.items.firstOrNull { it.id == item.id }
            },
        ) { now ->
            val login = now?.payload as? ItemPayload.Login
            when {
                now == null || login == null -> {
                    failure.say("That login is no longer in the vault.")
                    list()
                }
                // The yes, or the match, was for the address it had.
                now.address != item.address -> choose(now)
                // Only where a password is being chosen: one that was cut then has to be cut again to sign in.
                form.kind == LoginForm.Kind.SignUp && form.cuts(login.password.length) ->
                    failure.say("This page takes at most ${form.limit} characters, and the saved password is longer.")
                else -> onFill(Filling(login.username, login.password))
            }
        }
    }

    fun dismissFailure() = failure.clear()
}

/** Trimmed; empty when it has none. */
internal val VaultItem.address: String get() = (payload as? ItemPayload.Login)?.address.orEmpty().trim()

internal fun List<VaultItem>.logins(): List<VaultItem> = filter { it.payload is ItemPayload.Login }.byTitle()
