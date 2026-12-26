package com.passmanager.autofill

import android.view.autofill.AutofillId
import com.passmanager.domain.site.hostOf

class LoginForm(
    val host: String,
    val username: AutofillId?,
    val passwords: List<AutofillId>,
    val kind: Kind,
    /** The most characters its password boxes take, the smallest where they differ; null without a limit. */
    val limit: Int? = null,
    /** The boxes of a password being chosen, its repeat included; empty where one is only asked for. */
    val chosen: List<AutofillId> = emptyList(),
    /** The last of [chosen] is a repeat, the new password or a code. Only what is typed into the two tells. */
    val isLastUnclear: Boolean = false,
) {
    enum class Kind { SignIn, SignUp }

    /** The browser cuts a longer password and tells nobody. */
    fun cuts(length: Int): Boolean = limit != null && length > limit
}

/**
 * The login form of the site the focused field belongs to, or null when there is none to fill. The focus need
 * not be in the form: without an answer for a field under the password, Android forgets what was typed above it.
 *
 * A page that can be read two ways has no form where one of them puts a password into the wrong box. Two
 * unmarked password boxes are the exception: they are taken for a password and its repeat.
 */
fun findLoginForm(roots: List<FormNode>): LoginForm? {
    val shown = visibleFields(roots)
    // Two focused fields, one in each of two windows, do not say which page is being filled.
    val focused = shown.singleOrNull { it.focused } ?: return null
    val host = focused.domain?.let(::hostOf) ?: return null
    // A field's address is its own: a sandboxed frame has none.
    val own = shown.filter { it.scheme.equals("https", ignoreCase = true) && it.domain?.let(::hostOf) == host }
    if (focused !in own) return null
    val fields = own.filter { it.isInput() }
    if (fields.any { it.isDisguised() }) return null

    val passwords = fields.filter { it.isPassword() }
    if (passwords.size > MostPasswords) return null
    if (passwords.isNotEmpty()) return passwordForm(host, fields, passwords)
    // A lone email box is as likely a newsletter's, so only the page's own word will do.
    val username = focused.takeIf { it in fields && "username" in it.markings() } ?: return null
    return LoginForm(host, username.id, emptyList(), LoginForm.Kind.SignIn)
}

/** Every field that says its type, in the order of the page. What is inside a hidden node is hidden. */
private fun visibleFields(roots: List<FormNode>): List<FormNode> {
    val fields = mutableListOf<FormNode>()
    val stack = ArrayDeque(roots.asReversed())
    while (stack.isNotEmpty()) {
        val node = stack.removeLast()
        if (!node.visible) continue
        if (node.htmlType != null) fields.add(node)
        node.children.asReversed().forEach(stack::addLast)
    }
    return fields
}

private fun passwordForm(host: String, fields: List<FormNode>, passwords: List<FormNode>): LoginForm? {
    val current = passwords.firstOrNull { CurrentPassword in it.markings() }
    val new = passwords.filter { NewPassword in it.markings() }
    val signUp = current == null && (new.isNotEmpty() || passwords.size == 2)
    if (current == null && !areOneForm(fields, passwords, new)) return null

    val filled = when {
        !signUp -> listOf(current ?: passwords.first())
        // A new password and its repeat, which is often left unmarked.
        passwords.size == 2 -> passwords
        else -> new
    }
    val username = usernameAbove(fields, filled.first())
    val under = fields.drop(fields.indexOf(filled.first()) + 1).takeWhile { it.isPassword() }
    val unmarked = under.singleOrNull()?.takeIf { it !in new }
    val chosen = when {
        signUp -> filled
        // Under a username and a password it is a PIN or a code.
        username != null && unmarked != null -> emptyList()
        else -> under
    }
    val kind = if (signUp) LoginForm.Kind.SignUp else LoginForm.Kind.SignIn
    return LoginForm(
        host,
        username?.id,
        filled.map { requireNotNull(it.id) },
        kind,
        limit = filled.mapNotNull { it.maxLength }.minOrNull(),
        chosen = chosen.mapNotNull { it.id },
        isLastUnclear = username == null && unmarked != null && filled.first() !in new,
    )
}

/**
 * For a page that asks for no current password. A text field between the boxes makes them two forms, and an
 * unmarked box above a marked one asks for the old password. Chrome sends only the focused form, but fields
 * outside any form element arrive together, as one.
 */
private fun areOneForm(fields: List<FormNode>, passwords: List<FormNode>, new: List<FormNode>): Boolean {
    val span = fields.subList(fields.indexOf(passwords.first()), fields.indexOf(passwords.last()) + 1)
    val oldAbove = new.isNotEmpty() && passwords.first() !in new
    return !oldAbove && span.all { it.isPassword() }
}

/**
 * The nearest above [password] marked `username`, else as an email, else any text field. Another password box
 * ends the search: what is above it belongs to another form.
 */
private fun usernameAbove(fields: List<FormNode>, password: FormNode): FormNode? {
    val above = fields.subList(0, fields.indexOf(password)).takeLastWhile { !it.isPassword() }
    return above.lastOrNull { "username" in it.markings() }
        ?: above.lastOrNull { it.htmlType == "email" || "email" in it.markings() }
        ?: above.lastOrNull()
}

private fun FormNode.isInput(): Boolean {
    if (id == null) return false
    // A card's security code and a texted code are often drawn as password boxes.
    if (markings().any { it == "one-time-code" || it.startsWith("cc-") }) return false
    // Every web field says its type; the tag is `input` even for a textarea or a select.
    return htmlType in InputTypes
}

private fun FormNode.isPassword(): Boolean =
    htmlType == "password" || markings().any { it == CurrentPassword || it == NewPassword }

/**
 * Sites mark ordinary boxes `new-password` to keep browsers from filling them. A `current-password` of type
 * text is a password being shown.
 */
private fun FormNode.isDisguised(): Boolean {
    val words = markings()
    return when (htmlType) {
        "email", "tel" -> CurrentPassword in words || NewPassword in words
        "text" -> NewPassword in words
        else -> false
    }
}

/** Chrome passes each word of `autocomplete` on as an autofill hint. */
private fun FormNode.markings(): List<String> = hints.map { it.lowercase() }

/**
 * A login, a registration and a change of password on one page. Each box goes to Android by its id, in a
 * message of limited size.
 */
private const val MostPasswords = 6

private const val CurrentPassword = "current-password"
private const val NewPassword = "new-password"
private val InputTypes = setOf("password", "text", "email", "tel")
