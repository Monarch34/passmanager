package com.passmanager.desktop.safe.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.ConfirmSheet
import com.passmanager.desktop.ui.components.FileDialogs
import com.passmanager.desktop.ui.components.Glyph
import com.passmanager.desktop.ui.components.LocalWindowFrame
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PanelRow
import com.passmanager.desktop.ui.components.PanelRowDivider
import com.passmanager.desktop.ui.components.SectionFootnote
import com.passmanager.desktop.ui.components.SectionHeader
import com.passmanager.desktop.ui.components.SettingText
import com.passmanager.desktop.ui.components.Sheet
import com.passmanager.desktop.ui.components.SheetCancel
import com.passmanager.desktop.ui.components.SheetConfirm
import com.passmanager.vault.ImportPreview
import kotlinx.coroutines.delay

/**
 * What the settings page offers for the open safe: its passphrase, and its backups. A question
 * about a passphrase that opens something stays up until that is tried, so a mistyped one is put
 * right where it was typed (R-FLOW-20).
 */
@Composable
fun SafeSettings(model: SafeSettingsModel) {
    var changing by remember { mutableStateOf(false) }

    SectionHeader("Passphrase")
    PanelCard {
        NavigationRow(
            "Change passphrase",
            "Your entries stay as they are.",
            enabled = !model.busy,
        ) {
            // What failed before a question was asked is not about its answer.
            model.dismissFailure()
            changing = true
        }
    }
    Transfer(model.transfer, working = model.busy && !changing && !model.transfer.asksPassphrase)

    // The current one is asked for even though the vault is already open: an unlocked computer
    // left on a desk must not be enough to lock its owner out.
    if (changing) {
        // What fails is about the open question only once its answer has been tried. A restore that ends
        // badly meanwhile is said over the page, when the question is gone (R-FLOW-20).
        var tried by remember { mutableStateOf(false) }
        PassphraseSheet(
            title = "Change passphrase",
            body = "Backups you've already exported keep their own passphrases.",
            confirm = "Change",
            askCurrent = true,
            busy = model.busy,
            problem = model.failure.takeIf { tried },
            onCancel = {
                changing = false
                if (tried) model.dismissFailure()
            },
            onSubmit = { current, next ->
                tried = true
                model.changePassphrase(current, next) { changing = false }
            },
        )
    }

    if (model.transfer.asksPassphrase) {
        PassphraseSheet(
            title = "Open backup file",
            body = "Enter the passphrase for ${model.transfer.pickedName}.",
            confirm = "Open",
            repeated = false,
            busy = model.busy,
            problem = model.transfer.passphraseProblem,
            onCancel = model.transfer::discardImport,
            onSubmit = { _, typed -> model.transfer.readImport(typed) },
        )
    }
}

/** A row that opens something: its words, and a chevron that says it goes somewhere. */
@Composable
private fun NavigationRow(title: String, subtitle: String, enabled: Boolean = true, onClick: () -> Unit) {
    PanelRow(onClick = if (enabled) onClick else null) {
        SettingText(title, subtitle, Modifier.weight(1f))
        Glyph(
            Glyphs.CHEVRON,
            label = null,
            size = Metrics.Size.GLYPH_INLINE,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Taking a copy off this computer, and putting one back — which is also how a vault from the
 * phone arrives here. Both sit under one heading because they are two directions of the same
 * thing.
 */
@Composable
private fun Transfer(model: TransferModel, working: Boolean) {
    val frame = LocalWindowFrame.current
    var exporting by remember { mutableStateOf(false) }

    // The bytes exist before a destination does, so where to put them is asked the moment
    // they are ready rather than before the passphrase has even been typed.
    LaunchedEffect(model.pendingExport) {
        if (model.pendingExport != null) {
            val target = FileDialogs.save(frame, "Save the export", "PassManager.pmvault")
            if (target != null) model.writeExport(target) else model.discardExport()
        }
    }

    SectionHeader("Backup")
    PanelCard {
        NavigationRow(
            "Export a backup",
            "Save an encrypted copy of this safe to a file. Your phone can restore it.",
            enabled = !model.busy,
        ) { exporting = true }
        PanelRowDivider()
        NavigationRow(
            "Restore from a backup",
            "Merge a backup file into this safe. You review the changes first.",
            enabled = !model.busy,
        ) { FileDialogs.open(frame, "Choose a backup file")?.let(model::pickImport) }
    }

    // What is over in a moment gets no line: it would push the page down and up again.
    val lasting by produceState(false, working) {
        value = false
        if (working) {
            delay(LastingAfterMs)
            value = true
        }
    }
    if (working && lasting) {
        // The page may end above it: what is happening is said where it is seen.
        val line = remember { BringIntoViewRequester() }
        LaunchedEffect(Unit) { line.bringIntoView() }
        Column(
            Modifier.bringIntoViewRequester(line).padding(horizontal = Metrics.Space.M.dp),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
        ) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                if (model.restoring) {
                    "Restoring the attachments\u2026 if you close the window, it waits for them."
                } else {
                    "Working\u2026 this can take a while."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionFootnote(
        "A backup has its own passphrase. Anyone with the file and that passphrase can read " +
            "everything in it, so keep both safe."
    )

    if (exporting) {
        PassphraseSheet(
            title = "Protect the export",
            body = "Choose a passphrase for this file. You'll need it to restore the backup, and it " +
                "can't be recovered.",
            confirm = "Export",
            onCancel = { exporting = false },
            onSubmit = { _, typed -> exporting = false; model.export(typed) },
        )
    }

    model.askedCost?.let {
        CostlyImportSheet(it.memoryKib / KibPerMib, it.iterations, model::refuseCost, model::agreeToCost)
    }

    model.importPreview?.let { ImportSheet(model, it) }
}

private const val LastingAfterMs = 300L

private const val KibPerMib = 1024

/** A file that asks for a costlier unlock than this app's own exports (R-IMPORT-03). Nothing has been derived yet. */
@Composable
internal fun CostlyImportSheet(memoryMib: Int, passes: Int, onCancel: () -> Unit, onOpen: () -> Unit) {
    val export = Argon2Parameters.Export
    ConfirmSheet(
        title = "Open this file?",
        body = "It asks for a much slower unlock than PassManager's own backups ($memoryMib\u00A0MB and $passes passes, " +
            "instead of ${export.memoryKib / KibPerMib}\u00A0MB and ${export.iterations}). Checking the passphrase " +
            "may take a minute or more. Only continue if you trust where it came from.",
        confirm = "Open anyway",
        onConfirm = onOpen,
        onCancel = onCancel,
    )
}

/** Attachments the file carries that will not be imported because they no longer open (R-IMPORT-04). */
@Composable
private fun DamagedAttachments(count: Int) {
    if (count == 0) return
    Text(
        if (count == 1) {
            "1 attachment in this file is damaged and won't be restored."
        } else {
            "$count attachments in this file are damaged and won't be restored."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

/** What the file holds otherwise than the safe, which restoring it leaves as it is (R-IMPORT-11). */
private fun leftAsItIs(newerHere: Int, deletedHere: Int): List<String> = listOfNotNull(
    when (newerHere) {
        0 -> null
        1 -> "1 entry in this file was changed here later, so the newer version stays."
        else -> "$newerHere entries in this file were changed here later, so the newer versions stay."
    },
    when (deletedHere) {
        0 -> null
        1 -> "1 entry in this file was deleted here later, so it stays deleted."
        else -> "$deletedHere entries in this file were deleted here later, so they stay deleted."
    },
)

@Composable
private fun Quiet(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What agreeing would do, before it is done. */
@Composable
private fun ImportSheet(model: TransferModel, preview: ImportPreview) {
    if (preview.isEmpty) {
        Sheet(
            title = "Nothing to restore",
            onCancel = model::discardImport,
            content = {
                // Nothing left as it is and nothing damaged: only then is all of the file here.
                if (preview.newerHere + preview.deletedHere + preview.attachmentsDamaged == 0) {
                    Quiet("Everything in this file is already in your safe.")
                }
                leftAsItIs(preview.newerHere, preview.deletedHere).forEach { Quiet(it) }
                DamagedAttachments(preview.attachmentsDamaged)
            },
            actions = { SheetConfirm("Done", model::applyImport) },
        )
        return
    }
    Sheet(
        title = "Restore from this file?",
        onCancel = model::discardImport,
        content = {
            PanelCard {
                val lines = listOfNotNull(
                    preview.added.size.takeIf { it > 0 }?.let { Triple("New entries", it, false) },
                    preview.replaced.size.takeIf { it > 0 }?.let { Triple("Updated entries", it, false) },
                    preview.attachmentsAdded.takeIf { it > 0 }?.let { Triple("New attachments", it, false) },
                    preview.removed.size.takeIf { it > 0 }?.let { Triple("Entries to delete", it, true) },
                )
                lines.forEachIndexed { index, (label, count, danger) ->
                    ImportLine(label, count, danger)
                    if (index < lines.size - 1) PanelRowDivider()
                }
            }
            if (preview.removed.isNotEmpty()) {
                // Named rather than counted. This is the only outcome that destroys something
                // already here, and there is no undo anywhere in this app.
                Text(
                    "Deleted in the backup, so they'll be deleted here too: " +
                        preview.removed.joinToString(", ") { it.payload.title } + ".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            leftAsItIs(preview.newerHere, preview.deletedHere).forEach { Quiet(it) }
            DamagedAttachments(preview.attachmentsDamaged)
        },
        actions = {
            SheetCancel(model::discardImport)
            SheetConfirm("Restore", model::applyImport, destructive = preview.removed.isNotEmpty())
        },
    )
}

@Composable
private fun ImportLine(label: String, count: Int, danger: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            "$count",
            style = MaterialTheme.typography.titleMedium,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}
