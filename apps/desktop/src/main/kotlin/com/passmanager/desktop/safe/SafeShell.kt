package com.passmanager.desktop.safe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.safe.items.EditItemPane
import com.passmanager.desktop.safe.items.ItemDetailPane
import com.passmanager.desktop.safe.items.NothingSelectedPane
import com.passmanager.desktop.safe.items.VaultListPane
import com.passmanager.desktop.safe.settings.SafeSettings
import com.passmanager.desktop.safe.unlock.CreateVaultScreen
import com.passmanager.desktop.safe.unlock.LockScreen
import com.passmanager.desktop.ui.components.ConfirmSheet
import com.passmanager.desktop.ui.components.SectionFootnote

/** Below this width the list and the detail take turns; at or above it they sit side by side. */
val TwoPaneMinWidth = Metrics.Layout.EXPANDED.dp

/** The local safe: its gates, then its list and panes. Each is handed the holder of its own feature. */
@Composable
fun SafeShell(safe: SafeModel) {
    when (safe.phase) {
        SafeModel.Phase.Empty -> CreateVaultScreen(safe.unlocking)
        SafeModel.Phase.Locked -> LockScreen(safe.unlocking)
        SafeModel.Phase.Unlocked -> BoxWithConstraints(Modifier.fillMaxSize()) {
            Panes(safe, both = maxWidth >= TwoPaneMinWidth)
        }
    }
}

/** The safe's part of the settings page: what can be done with it, once it is open. */
@Composable
fun SafeSettingsSection(safe: SafeModel) {
    if (safe.isOpen) SafeSettings(safe.settings)
    else SectionFootnote("Open the safe to change its passphrase, or to export or restore a backup.")
}

/**
 * The list and what is open in it: side by side when there is room for [both], and otherwise the one
 * the owner is at. One arrangement and not two, so that an editor keeps its caret and its place when
 * the window is made narrower or wider (R-DESKTOP-41).
 */
@Composable
private fun Panes(safe: SafeModel, both: Boolean) {
    val navigation = safe.navigation
    val route = navigation.route
    val atList = route is SafeRoute.Nothing || (route is SafeRoute.Detail && safe.entries.item(route.id) == null)
    Row(Modifier.fillMaxSize()) {
        if (both || atList) {
            VaultListPane(
                model = safe.entries,
                selectedId = navigation.selectedId,
                onOpen = { safe.leaveFor { navigation.open(it.id.value) } },
                onAdd = { safe.leaveFor { navigation.route = SafeRoute.Edit(null) } },
                // Beside a page the index sits on a quieter fill than it, the way a desk's own
                // windows set a sidebar apart without drawing a box round it.
                modifier = if (both) {
                    Modifier.width(ListPaneWidth).background(MaterialTheme.colorScheme.surfaceContainerLow)
                } else {
                    Modifier
                },
                explainsEmpty = !both,
            )
        }
        if (both) VerticalDivider(thickness = Metrics.Stroke.HAIRLINE.dp, color = MaterialTheme.colorScheme.outlineVariant)
        if (both || !atList) {
            Box(Modifier.fillMaxSize()) { RoutePane(safe, showBack = !both || navigation.cameFromAnotherEntry) }
        }
    }
}

@Composable
private fun RoutePane(safe: SafeModel, showBack: Boolean) {
    val navigation = safe.navigation
    val entries = safe.entries
    when (val route = navigation.route) {
        SafeRoute.Nothing -> NothingSelectedPane(hasEntries = entries.items.isNotEmpty())
        is SafeRoute.Edit -> key(route) {
            EditItemPane(
                model = entries,
                fields = route.fields,
                onCancel = {
                    safe.leaveFor {
                        val existing = route.fields.existing
                        if (existing != null) navigation.route = SafeRoute.Detail(existing.id.value) else navigation.clear()
                    }
                },
                onSaved = { saved -> if (navigation.isAt(route)) navigation.route = SafeRoute.Detail(saved.id.value) },
            )
            route.leaving?.let { go ->
                ConfirmSheet(
                    title = "Discard changes?",
                    body = "Your changes haven't been saved and will be lost.",
                    confirm = "Discard",
                    onConfirm = go,
                    onCancel = { route.leaving = null },
                    destructive = true,
                    cancel = "Keep editing",
                )
            }
        }
        is SafeRoute.Detail -> {
            val item = entries.item(route.id)
            if (item == null) {
                NothingSelectedPane(hasEntries = entries.items.isNotEmpty())
            } else {
                // Its own pane for each entry: what was shown or scrolled in one is not carried to the next.
                key(item.id) {
                    ItemDetailPane(
                        model = entries,
                        item = item,
                        onEdit = { navigation.route = SafeRoute.Edit(entries.toEdit(item)) },
                        onOpen = { navigation.openRelated(it.id.value) },
                        onBack = if (showBack) navigation::back else null,
                        onDeleted = { if (navigation.isAt(route)) navigation.clear() },
                    )
                }
            }
        }
    }
}

/** Does [go], once the owner has let go of what is typed in an open editor. What is being saved is not lost. */
private fun SafeModel.leaveFor(go: () -> Unit) {
    val editor = navigation.route as? SafeRoute.Edit
    if (editor == null || !editor.fields.changed || entries.isSaving(editor.fields.id)) go() else editor.leaving = go
}

/** All the kinds of entry stand on one line in it. */
private val ListPaneWidth = 376.dp
