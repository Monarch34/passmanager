package com.passmanager.autofill

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.RequiredField
import com.passmanager.ui.components.CardField
import com.passmanager.ui.components.CardFieldDivider
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.FieldInput
import com.passmanager.ui.components.FieldOffers
import com.passmanager.ui.components.GeneratorSheet
import com.passmanager.ui.components.Offer
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PasswordField
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.ScreenScaffold
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.inertWhileAndJustAfter
import com.passmanager.ui.components.rememberArmed

/** The login a page is about to get, or has been sent already. [onBack] leads to the saved ones. */
@Composable
internal fun NewAccountScreen(model: NewAccountModel, draft: NewAccount, onBack: () -> Unit) {
    var generating by remember { mutableStateOf(false) }
    val title = remember { FocusRequester() }
    val username = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    val longest = model.longest
    val same = model.same
    val covered = generating || same != null
    val busy = SavingNow.takeIf { model.saving }

    // Every gap is named at once, and the cursor goes to the first (R-FLOW-09).
    fun save() {
        model.save()
        when {
            RequiredField.TITLE in draft.gaps -> title.requestFocus()
            model.lacksUsername(draft) -> username.requestFocus()
            RequiredField.PASSWORD in draft.gaps || model.isTooLong(draft) -> password.requestFocus()
        }
    }

    fun problem(sentence: String, found: Boolean) = sentence.takeIf { draft.checked && found }

    BackHandler(enabled = !covered, onBack = onBack)

    Box(Modifier.fillMaxSize()) {
        ScreenScaffold(
            title = "New login",
            onBack = onBack,
            modifier = Modifier.inertWhileAndJustAfter(covered),
            bottom = {
                // The button can come up where one of the list was, under the second tap of a double
                // tap on that one. Such a tap is ignored rather than the button dimmed, which would
                // look dead at every opening.
                val armed = rememberArmed(draft)
                Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp)) {
                    // Beside the button, since the keyboard may have scrolled the top of the form
                    // away; it is the sentence that gives way when the two do not fit.
                    FailureLine(
                        model.failureMessage,
                        onDismiss = model::dismissFailure,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val label = if (model.onlySaves) "Save" else "Save and fill"
                    PrimaryButton(label, { if (armed) save() }, busy = busy)
                }
            },
        ) {
            PanelCard {
                CardField(
                    Glyphs.LABEL,
                    "Title",
                    draft.title,
                    { draft.title = it },
                    error = problem("Give this entry a title.", found = RequiredField.TITLE in draft.gaps),
                    focus = title,
                )
                CardFieldDivider()
                CardField(
                    Glyphs.PERSON,
                    "Username",
                    draft.username,
                    { draft.username = it },
                    input = FieldInput.Email,
                    error = problem(
                        if (model.asksOnlyUsername) {
                            "This page asks for a username."
                        } else {
                            "This site already has a saved login. Enter the username this password is for."
                        },
                        found = model.lacksUsername(draft),
                    ),
                    focus = username,
                ) {
                    if (draft.username.isEmpty() && draft.usernames.isNotEmpty()) {
                        FieldOffers { draft.usernames.forEach { Offer(it) { draft.username = it } } }
                    }
                }
                CardFieldDivider()
                PasswordField(
                    "Password",
                    draft.password,
                    { draft.password = it },
                    error = problem("Enter the password.", found = RequiredField.PASSWORD in draft.gaps)
                        ?: problem(
                            "This page takes at most ${model.form.limit} characters.",
                            found = model.isTooLong(draft),
                        ),
                    focus = password,
                    shown = draft.drawn,
                    onSuggest = longest?.let { most -> { draft.password = strongPassword(most) } },
                    onGenerate = longest?.let { { generating = true } },
                )
            }
            val then = if (model.onlySaves) "" else ", then filled into the page"
            SectionFootnote("Saved in the vault for ${model.form.host}$then.")
        }
        if (same != null) {
            val name = if (draft.username.isBlank()) "without a username" else "with this username"
            val warning = if (model.onlySaves) " $MayBeRefused" else ""
            ConfirmSheet(
                title = "Replace the password?",
                body = "“${same.payload.title}” is already saved for ${model.form.host} $name. " +
                    "It gets the new password, and the one saved now can't be brought back.$warning",
                confirm = "Replace",
                onConfirm = model::replace,
                onCancel = model::keep,
                enabled = rememberArmed(same),
                destructive = true,
                busy = busy,
            )
        } else if (generating && longest != null) {
            GeneratorSheet(
                onUse = {
                    draft.password = it
                    generating = false
                },
                onCancel = { generating = false },
                longest = longest,
            )
        }
    }
}

/** On the button that was pressed, until the vault is written. */
internal const val SavingNow = "Saving…"
