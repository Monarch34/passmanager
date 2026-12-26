package com.passmanager.settings

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.components.Sheet
import com.passmanager.ui.components.SheetCancel
import com.passmanager.ui.components.SheetConfirm
import com.passmanager.ui.components.inertWhile
import com.passmanager.ui.components.notices
import com.passmanager.ui.components.GlyphTile
import com.passmanager.ui.components.SectionHeader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelField
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.RevealAction
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.rememberChosenPassphrase
import com.passmanager.vault.ImportPreview
import com.passmanager.ui.components.promptForCipher
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.password.PassphrasePolicy
import com.passmanager.ui.components.ConfirmSheet
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.ScreenScaffold
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(model: SettingsModel, onBack: () -> Unit) {
    val activity = LocalActivity.current as? FragmentActivity
    val availability = remember { model.biometricSupport }
    var enabled by remember { mutableStateOf(model.biometricsEnabled) }

    // Every sheet is declared outside the column it covers: `inertWhile` silences a whole subtree.
    var ask by remember { mutableStateOf<Ask?>(null) }
    // The model says when a backup's passphrase is needed: only once its file was looked into.
    val asking = ask != null || model.asksImportPassphrase
    val covered = asking || model.importPreview != null || model.importCost != null
    val notices = notices()

    // A failure is about the question only once its answer was tried. A restore that ends badly meanwhile is
    // said on the page (R-FLOW-20).
    var tried by remember(ask) { mutableStateOf(false) }
    val problem = model.failureMessage.takeIf { tried }
    fun attempt(work: () -> Unit) {
        tried = true
        model.dismissFailure()
        work()
    }

    // A sheet stays up until its work is done, so that a mistyped passphrase is put right there. A failed
    // export is not about its passphrase, and is said on the page.
    val answered = model.pendingExport != null || (ask == Ask.Export && problem != null)
    LaunchedEffect(answered) { if (answered) ask = null }
    val leave = {
        if (!model.busy) {
            if (tried) model.dismissFailure()
            ask = null
        }
    }

    val scroll = rememberScrollState()
    // The failure is said at the top of the page; the rows it is about can be far below.
    LaunchedEffect(model.failures) { if (model.failureMessage != null) scroll.scrollTo(0) }

    ScreenScaffold("Settings", onBack, modifier = Modifier.inertWhile(covered), scroll = scroll) {
        if (!asking) FailureLine(model.failureMessage, onDismiss = model::dismissFailure)
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
            SectionHeader("Security")
            when (availability) {
                BiometricSupport.Ready -> {
                    PanelCard {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = enabled,
                                    role = Role.Switch,
                                    onValueChange = { wanted ->
                                        if (!wanted) {
                                            model.disableBiometrics()
                                            enabled = false
                                            return@toggleable
                                        }
                                        // The keystore key cannot be used without a fresh authentication, to store either.
                                        val cipher = model.cipherToEnableBiometrics()
                                        if (cipher == null || activity == null) return@toggleable
                                        activity.promptForCipher(
                                            cipher = cipher,
                                            title = "Turn on biometric unlock",
                                            subtitle = "Unlock without typing your passphrase",
                                            onSuccess = {
                                                model.completeEnableBiometrics(it)
                                                enabled = model.biometricsEnabled
                                            },
                                            onFailure = {
                                                model.biometricFailed(it)
                                                enabled = model.biometricsEnabled
                                            },
                                            cancel = "Cancel",
                                        )
                                    },
                                )
                                .heightIn(min = Metrics.Size.FIELD.dp)
                                .padding(horizontal = Metrics.Space.M.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlyphTile(Glyphs.FINGERPRINT, MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(Modifier.weight(1f)) {
                                Text("Biometric unlock", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Use your fingerprint or face.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = enabled, onCheckedChange = null)
                        }
                        PanelRowDivider(TileRowInset)
                        ChangePassphraseRow(model) { ask = Ask.Change }
                    }

                    SectionFootnote(
                        "The unlock key stays in this phone's secure hardware and is never backed up. " +
                            "Adding or removing a fingerprint or face turns biometric unlock off; your " +
                            "passphrase always works."
                    )
                }

                BiometricSupport.NotEnrolled -> {
                    PanelCard { ChangePassphraseRow(model) { ask = Ask.Change } }
                    SectionFootnote("Set up a fingerprint or face in system settings to use it here.")
                }
                BiometricSupport.Missing -> {
                    PanelCard { ChangePassphraseRow(model) { ask = Ask.Change } }
                    SectionFootnote("This phone doesn't support biometric unlock.")
                }
            }
        }
        LockAfter(model) { ask = Ask.LockAfter }
        Autofill(model)
        Transfer(
            model = model,
            working = model.busy && !asking,
            onExport = { ask = Ask.Export },
            onExported = { notices.say("Backup saved.") },
            onRemoveUnreadable = { ask = Ask.RemoveUnreadable },
        )
    }

    when (ask) {
        Ask.Export -> PassphraseSheet(
            title = "Protect the export",
            body = "Choose a passphrase for this file. You'll need it to restore the backup, " +
                "and it can't be recovered.",
            confirm = "Export",
            busy = model.busy,
            onCancel = leave,
            onSubmit = { _, typed -> attempt { model.export(typed) } },
        )

        Ask.Change -> PassphraseSheet(
            title = "Change passphrase",
            body = "Backups you've already exported keep their own passphrases.",
            confirm = "Change",
            busy = model.busy,
            problem = problem,
            askCurrent = true,
            onCancel = leave,
            onSubmit = { old, next ->
                attempt {
                    model.changePassphrase(old, next) {
                        ask = null
                        notices.say("Passphrase changed.")
                    }
                }
            },
        )

        Ask.RemoveUnreadable -> {
            val count = model.unreadableAttachments
            RemoveUnreadableSheet(
                count = count,
                onCancel = { ask = null },
                onRemove = {
                    ask = null
                    model.removeUnreadableAttachments { notices.say("Removed ${unreadableAttachments(count)}.") }
                },
            )
        }

        Ask.LockAfter -> LockAfterSheet(
            choices = model.lockChoices,
            chosen = model.lockAfterMinutes,
            onCancel = leave,
            onChoose = {
                model.lockAfter(it)
                ask = null
            },
        )

        null -> Unit
    }

    if (model.asksImportPassphrase) {
        PassphraseSheet(
            title = "Open backup file",
            body = "Enter the passphrase this file was exported with.",
            confirm = "Open",
            busy = model.busy,
            problem = model.importPassphraseProblem,
            repeated = false,
            onCancel = { if (!model.busy) model.discardImport() },
            onSubmit = { _, typed -> model.readImport(typed) },
        )
    }
    model.importCost?.let {
        CostlyImportSheet(
            memoryMib = it.memoryKib / 1024,
            passes = it.iterations,
            onCancel = model::refuseImportCost,
            onOpen = model::agreeToImportCost,
        )
    }
    model.importPreview?.let { ImportSheet(model, it, onRestored = { notices.say("Backup restored.") }) }
}

/** For a file costlier to open than this app's own exports (R-IMPORT-03). Nothing has been derived yet. */
@Composable
internal fun CostlyImportSheet(memoryMib: Int, passes: Int, onCancel: () -> Unit, onOpen: () -> Unit) {
    val export = Argon2Parameters.Export
    ConfirmSheet(
        title = "Open this file?",
        body = "It asks for a much slower unlock than PassManager's own backups ($memoryMib\u00A0MB and " +
            "$passes passes, instead of ${export.memoryKib / 1024}\u00A0MB and ${export.iterations}). Checking " +
            "the passphrase may take a minute or more. Only continue if you trust where it came from.",
        confirm = "Open anyway",
        onConfirm = onOpen,
        onCancel = onCancel,
    )
}

@Composable
internal fun RemoveUnreadableSheet(count: Int, onCancel: () -> Unit, onRemove: () -> Unit) {
    ConfirmSheet(
        title = "Remove ${unreadableAttachments(count)}?",
        body = if (count == 1) {
            "It is damaged or belongs to another vault, so PassManager can't open it. If a backup still holds it, " +
                "restore that instead to get it back."
        } else {
            "They are damaged or belong to another vault, so PassManager can't open them. If a backup still holds " +
                "them, restore that instead to get them back."
        },
        confirm = "Remove",
        destructive = true,
        onConfirm = onRemove,
        onCancel = onCancel,
    )
}

private fun unreadableAttachments(count: Int) = if (count == 1) "1 unreadable attachment" else "$count unreadable attachments"

private enum class Ask { Export, Change, RemoveUnreadable, LockAfter }

@Composable
private fun LockAfter(model: SettingsModel, onChange: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader("Locking")
        PanelCard {
            PanelRow(onClick = { if (!model.busy) onChange() }) {
                GlyphTile(Glyphs.LOCK, MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text("Lock when not in use", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        lockAfter(model.lockAfterMinutes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        SectionFootnote(
            "The vault always locks when you leave the app or the screen goes off. Locking also ends the " +
                "connection to a computer."
        )
    }
}

private fun lockAfter(minutes: Int): String = when (minutes) {
    0 -> "Never"
    1 -> "After 1 minute"
    else -> "After $minutes minutes"
}

@Composable
internal fun LockAfterSheet(
    choices: List<Int>,
    chosen: Int,
    onCancel: () -> Unit,
    onChoose: (Int) -> Unit,
) = Sheet(
    title = "Lock when not in use",
    onCancel = onCancel,
    content = {
        PanelCard {
            Column(Modifier.selectableGroup()) {
                choices.forEachIndexed { index, minutes ->
                    if (index > 0) PanelRowDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(minutes == chosen, role = Role.RadioButton) { onChoose(minutes) }
                            .heightIn(min = Metrics.Size.FIELD.dp)
                            .padding(horizontal = Metrics.Space.M.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = minutes == chosen, onClick = null)
                        Text(lockAfter(minutes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    },
    actions = { SheetCancel(onCancel) },
)

/** Read again each time the application comes to the front. */
@Composable
private fun Autofill(model: SettingsModel) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(model.autofillState()) }
    LifecycleResumeEffect(model) {
        val asking = model.readAutofill { state = it }
        onPauseOrDispose { asking?.cancel() }
    }
    AutofillSection(
        state,
        onAndroid = { if (!model.busy) model.openAutofillPage(context::startActivity) },
        onChrome = { if (!model.busy) model.openChromePage(context::startActivity) },
    )
}

/** [state] is null on a phone that has no autofill. */
@Composable
internal fun AutofillSection(state: AutofillState?, onAndroid: () -> Unit, onChrome: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader("Autofill")
        if (state == null) {
            SectionFootnote("This phone doesn't support autofill.")
        } else {
            PanelCard {
                SwitchElsewhere(
                    Glyphs.SHIELD,
                    "Autofill with PassManager",
                    "Opens Android's settings.",
                    state.on,
                    onAndroid,
                )
                PanelRowDivider(TileRowInset)
                SwitchElsewhere(
                    Glyphs.WEB,
                    "Use it in Chrome",
                    when {
                        !state.hasChrome -> "Chrome isn't installed."
                        !state.on -> "Turn on the row above first."
                        else -> "Opens Chrome's settings."
                    },
                    state.inChrome,
                    onChrome.takeIf { state.hasChrome && state.on },
                )
            }
            SectionFootnote(
                if (state.hasChrome) {
                    "Both have to be on. PassManager then fills in place of Google; passwords saved with " +
                        "Google stay there."
                } else {
                    "PassManager fills in Chrome only."
                }
            )
            SectionFootnote(
                "Choosing PassManager can also turn off Google's passkeys. If it does, open the first row " +
                    "and turn on Google."
            )
        }
    }
}

/**
 * A switch another application holds. No `Switch`, which would promise to turn under the finger. [on] is null
 * while it is not known; without [onClick] the row only says.
 */
@Composable
private fun SwitchElsewhere(glyph: String, title: String, detail: String, on: Boolean?, onClick: (() -> Unit)?) {
    // Merged also where it can't be tapped, so that a screen reader says "Off" with what is off.
    PanelRow(onClick, Modifier.semantics(mergeDescendants = true) {}) {
        GlyphTile(glyph, MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    title,
                    Modifier.padding(end = Metrics.Space.S.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                // Keeps the place of an answer that may come, or the row would grow with it.
                if (on != null || onClick != null) {
                    Text(
                        if (on == true) "On" else "Off",
                        if (on == null) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Transfer(
    model: SettingsModel,
    working: Boolean,
    onExport: () -> Unit,
    onExported: () -> Unit,
    onRemoveUnreadable: () -> Unit,
) {
    // A restore may have brought one back whole.
    LaunchedEffect(model.busy) { if (!model.busy) model.countUnreadableAttachments() }

    val saveTo = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        model.pickerClosed()
        if (uri == null) {
            model.discardExport()
        } else {
            model.writeExport(uri, onExported)
        }
    }

    val openFrom = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        model.pickerClosed()
        if (uri != null) model.pickImport(uri)
    }

    LaunchedEffect(model.pendingExport) {
        if (model.pendingExport != null) {
            model.pickerOpened()
            saveTo.launch("PassManager.pmvault")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader("Backup")
        PanelCard {
            PanelRow(onClick = { if (!model.busy) onExport() }) {
                GlyphTile(Glyphs.EXPORT, MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text("Export a backup", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Save an encrypted copy to a file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PanelRowDivider(TileRowInset)
            PanelRow(onClick = {
                if (!model.busy) {
                    model.pickerOpened()
                    openFrom.launch("*/*")
                }
            }) {
                GlyphTile(Glyphs.IMPORT, MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text("Restore from a backup", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Merge a backup file into this vault. You review the changes first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val unreadable = model.unreadableAttachments
            if (unreadable > 0) {
                PanelRowDivider(TileRowInset)
                PanelRow(onClick = { if (!model.busy) onRemoveUnreadable() }) {
                    GlyphTile(Glyphs.DELETE, MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text("Remove ${unreadableAttachments(unreadable)}", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Can't be opened. Left out of every backup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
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
            Row(
                Modifier.padding(horizontal = Metrics.Space.M.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), strokeWidth = 2.dp)
                SectionFootnote(
                    when {
                        model.fetchingBackup -> "Reading the file\u2026"
                        model.savingBackup -> "Saving the backup\u2026 keep the app open until it's done."
                        model.restoringBackup -> "Restoring the attachments\u2026 keep the app open until it's done."
                        else -> "Working\u2026 this can take a while."
                    },
                    inset = false,
                )
            }
        }

        SectionFootnote(
            "A backup has its own passphrase. Anyone with the file and that passphrase can read " +
                "everything in it, so keep both safe."
        )
    }
}

private const val LastingAfterMs = 300L

@Composable
private fun ChangePassphraseRow(model: SettingsModel, onChange: () -> Unit) {
    PanelRow(onClick = { if (!model.busy) onChange() }) {
        GlyphTile(Glyphs.KEY, MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text("Change passphrase", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Your entries stay as they are.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportLine(glyph: String, label: String, count: Int, danger: Boolean = false) {
    val colour = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    PanelRow {
        Glyph(glyph, label = null, size = Metrics.Size.GLYPH_INLINE, tint = colour)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colour)
        Text("$count", style = MaterialTheme.typography.titleMedium, color = colour)
    }
}

@Composable
private fun ImportSheet(model: SettingsModel, preview: ImportPreview, onRestored: () -> Unit) {
    ImportSheet(
        added = preview.added.size,
        replaced = preview.replaced.size,
        attachmentsAdded = preview.attachmentsAdded,
        attachmentsDamaged = preview.attachmentsDamaged,
        removed = preview.removed.map { it.payload.title },
        newerHere = preview.newerHere,
        deletedHere = preview.deletedHere,
        onCancel = { model.discardImport() },
        onApply = { model.applyImport(onRestored) },
    )
}

/** What restoring the file leaves as it is (R-IMPORT-11). */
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

/** From plain numbers, for the render harness. */
@Composable
internal fun ImportSheet(
    added: Int,
    replaced: Int,
    attachmentsAdded: Int,
    attachmentsDamaged: Int,
    removed: List<String>,
    newerHere: Int = 0,
    deletedHere: Int = 0,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    val isEmpty = added == 0 && replaced == 0 && attachmentsAdded == 0 && removed.isEmpty()
    val left = leftAsItIs(newerHere, deletedHere)
    Sheet(
        title = if (isEmpty) "Nothing to restore" else "Restore from this file?",
        onCancel = onCancel,
        content = {
            if (!isEmpty) {
                PanelCard {
                    listOf(
                        Triple(Glyphs.ADD, "New entries", added),
                        Triple(Glyphs.REFRESH, "Updated entries", replaced),
                        Triple(Glyphs.ATTACH, "New attachments", attachmentsAdded),
                        Triple(Glyphs.DELETE, "Entries to delete", removed.size),
                    ).filter { it.third > 0 }.forEachIndexed { index, (glyph, label, count) ->
                        if (index > 0) PanelRowDivider()
                        ImportLine(glyph, label, count, danger = glyph == Glyphs.DELETE)
                    }
                }
                if (removed.isNotEmpty()) {
                    // Named as well as counted: only this destroys something already here, and it cannot be undone.
                    Text(
                        "Deleted in the backup, so they'll be deleted here too: " + removed.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            val said = if (isEmpty && left.isEmpty() && attachmentsDamaged == 0) {
                listOf("Everything in this file is already in your vault.")
            } else {
                left
            }
            said.forEach {
                Text(
                    it,
                    style = if (isEmpty) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (attachmentsDamaged > 0) {
                Text(
                    if (attachmentsDamaged == 1) {
                        "1 attachment in this file is damaged and won't be restored."
                    } else {
                        "$attachmentsDamaged attachments in this file are damaged and won't be restored."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        actions = {
            if (!isEmpty) SheetCancel(onCancel)
            SheetConfirm(
                if (isEmpty) "Done" else "Restore",
                onApply,
                destructive = removed.isNotEmpty(),
            )
        },
    )
}

@Composable
internal fun PassphraseSheet(
    title: String,
    body: String,
    confirm: String,
    onCancel: () -> Unit,
    onSubmit: (String, String) -> Unit,
    repeated: Boolean = true,
    askCurrent: Boolean = false,
    busy: Boolean = false,
    /** Said under the passphrase that opens something. */
    problem: String? = null,
) {
    var current by remember { mutableStateOf("") }
    val chosen = rememberChosenPassphrase()
    var asked by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val currentFocus = remember { FocusRequester() }
    // The length rule is for a passphrase being chosen ([repeated]), never for one being entered: a file's
    // passphrase may be shorter.
    val submit = submit@{
        if (busy) return@submit
        asked = true
        // Checked before either is acted on, so that one press names every gap; the cursor ends on the first.
        val chosenWell = !repeated || chosen.check()
        val (entered, focus) = if (askCurrent) current to currentFocus else chosen.typed to chosen.typedFocus
        if (entered.isEmpty()) focus.requestFocus() else if (chosenWell) onSubmit(current, chosen.typed)
    }

    Sheet(
        title = title,
        onCancel = onCancel,
        content = {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (askCurrent) {
                val currentProblem = problem ?: "Enter your current passphrase.".takeIf { asked && current.isEmpty() }
                var currentRevealed by remember { mutableStateOf(false) }
                PanelField(
                    "Current passphrase", current, { current = it },
                    secret = true, revealed = currentRevealed,
                    supporting = currentProblem,
                    error = currentProblem != null,
                    focus = currentFocus,
                    trailing = { RevealAction(currentRevealed, "current passphrase") { currentRevealed = !currentRevealed } },
                )
            }
            val openProblem = problem ?: "Enter the file's passphrase.".takeIf { asked && chosen.typed.isEmpty() }
            PanelField(
                if (askCurrent) "New passphrase" else "Passphrase",
                chosen.typed,
                { chosen.typed = it },
                secret = true,
                revealed = revealed,
                supporting = if (repeated) PassphrasePolicy.rule(chosen.typed) else openProblem,
                error = if (repeated) chosen.tooShort else openProblem != null,
                focus = chosen.typedFocus,
                onDone = submit.takeUnless { repeated },
                trailing = { RevealAction(revealed, if (askCurrent) "new passphrase" else "passphrase") { revealed = !revealed } },
            )
            if (repeated) {
                PanelField(
                    "Confirm passphrase", chosen.again, { chosen.again = it },
                    secret = true, revealed = revealed,
                    supporting = chosen.againProblem,
                    error = chosen.againProblem != null,
                    focus = chosen.againFocus,
                    onDone = submit,
                )
            }
        },
        actions = {
            SheetCancel(onCancel, enabled = !busy)
            SheetConfirm(confirm, submit, busy = "Working…".takeIf { busy })
        },
    )
}
