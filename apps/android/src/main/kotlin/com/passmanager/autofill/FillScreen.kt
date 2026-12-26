package com.passmanager.autofill

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.site.hostOf
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CategoryTile
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.PanelEmptyState
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.SearchPill
import com.passmanager.ui.components.SecondaryButton
import com.passmanager.ui.components.SectionHeader
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.TopBar
import com.passmanager.ui.components.dimUnderButtons
import com.passmanager.ui.components.inertWhileAndJustAfter
import com.passmanager.ui.components.rememberArmed
import com.passmanager.ui.components.sidesPadding
import com.passmanager.ui.theme.listSubtitle

/** The open vault as a page sees it: which login to give it, and nothing else of the application. */
@Composable
fun FillScreen(model: FillModel, onClose: () -> Unit) {
    val draft = model.account.draft
    if (draft != null) {
        NewAccountScreen(model.account, draft, onBack = model.account::cancel)
        return
    }
    val asking = model.asking
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().dimUnderButtons().sidesPadding().inertWhileAndJustAfter(asking != null)) {
            TopBar("Fill with PassManager", onClose, backGlyph = Glyphs.CLOSE, backLabel = "Close")
            FailureLine(
                model.failureMessage,
                onDismiss = model::dismissFailure,
                modifier = Modifier
                    .padding(horizontal = Metrics.Space.GUTTER.dp)
                    .padding(bottom = Metrics.Space.S.dp),
            )
            SavedLogins(model)
        }
        if (asking != null) {
            ConfirmSheet(
                title = "Fill on a different site?",
                body = bothAddresses(asking, model.form.host),
                confirm = "Fill anyway",
                onConfirm = model::confirm,
                onCancel = model::refuse,
                enabled = rememberArmed(asking),
                destructive = true,
            )
        }
    }
}

/** The page's own logins, or what a search finds in their place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedLogins(model: FillModel) {
    // Each answer is read from its top: a list kept would hold on to its first row, and what comes
    // before that one after a wider search would stand out of sight.
    val list = key(model.answered) { rememberLazyListState() }
    val focus = LocalFocusManager.current
    val sought = model.answered.trim()
    val shown = if (sought.isEmpty()) model.matches else model.found

    // As in the application: the page's own logins again before the way out, but not from under
    // the keyboard, which Back puts away first (R-FLOW-16).
    BackHandler(enabled = model.query.isNotBlank() && !WindowInsets.isImeVisible) {
        focus.clearFocus()
        model.query = ""
    }

    SearchPill(
        model.query,
        { model.query = it },
        Modifier.padding(horizontal = Metrics.Space.GUTTER.dp).padding(bottom = Metrics.Space.XS.dp),
        placeholder = "Search all logins",
    )
    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        state = list,
        contentPadding = WindowInsets.navigationBars.asPaddingValues(),
    ) {
        if (shown.isNotEmpty()) {
            if (sought.isEmpty()) item(key = "site") { SectionHeader("Logins for ${model.form.host}") }
            loginRows(shown, model::markOf, model::choose)
        } else if (sought.isEmpty()) {
            item(key = "none") {
                PanelEmptyState(
                    glyph = Glyphs.KEY,
                    title = "No login for this site",
                    body = "None is saved for ${model.form.host}. Search to use another one.",
                )
            }
        } else {
            item(key = "none") {
                PanelEmptyState(
                    glyph = Glyphs.SEARCH_OFF,
                    title = "No results",
                    body = "No login matches “$sought”.",
                )
            }
        }
        newLogin(model::startNew)
    }
}

internal fun LazyListScope.loginRows(
    logins: List<VaultItem>,
    markOf: (VaultItem) -> BrandMark?,
    onChoose: (VaultItem) -> Unit,
) = itemsIndexed(logins, key = { _, login -> login.id.value }) { index, login ->
    LoginRow(login, markOf(login)) { onChoose(login) }
    if (index < logins.lastIndex) PanelRowDivider(TileRowInset)
}

internal fun LazyListScope.newLogin(onClick: () -> Unit) = item(key = "new") {
    SecondaryButton(
        "New login",
        onClick,
        Modifier.fillMaxWidth().padding(horizontal = Metrics.Space.GUTTER.dp, vertical = Metrics.Space.M.dp),
        glyph = Glyphs.ADD,
    )
}

@Composable
private fun LoginRow(login: VaultItem, mark: BrandMark?, onClick: () -> Unit) {
    PanelRow(onClick) {
        CategoryTile(login.category, login.payload.title, mark)
        Column(Modifier.weight(1f)) {
            Text(
                login.payload.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = login.listSubtitle()
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun bothAddresses(login: VaultItem, host: String): String {
    val address = login.address
    val entry = when {
        address.isEmpty() -> "This entry has no address."
        // One that names no host is shown as the owner wrote it.
        else -> "This entry is for ${hostOf(address) ?: address}."
    }
    return "$entry The page is $host. Only continue if you trust the page."
}
