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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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

    // Every sheet this screen can raise is declared at its root, outside the column it covers.
    // A sheet drawn inside that column could not silence it: `inertWhile` clears the semantics
    // of a whole subtree, and the sheet would be part of the subtree it was clearing.
    var ask by remember { mutableStateOf<Ask?>(null) }
    // A backup's passphrase is asked for by the model: whether to ask is known once its file was looked into.
    val asking = ask != null || model.asksImportPassphrase
    val covered = asking || model.importPreview != null || model.importCost != null
    val notices = notices()

    // What fails is about the question only once its answer has been tried. A restore that ends
    // badly meanwhile is said on the page, when the question is gone (R-FLOW-20).
    var tried by remember(ask) { mutableStateOf(false) }
    val problem = model.failureMessage.takeIf { tried }
    fun attempt(work: () -> Unit) {
        tried = true
        model.dismissFailure()
        work()
    }

    // A sheet that asked for a passphrase stays up until its work is done, so a mistyped one is
    // put right where it was typed instead of being asked for from the beginning. An export that
    // failed did not fail over its passphrase, and is said on the page.
    val answered = model.pendingExport != null || (ask == Ask.Export && problem != null)
    LaunchedEffect(answered) { if (answered) ask = null }
    val leave = {
        if (!model.busy) {
            if (tried) model.dismissFailure()
            ask = null
        }
    }

    val scroll = rememberScrollState()
    // What went wrong is said at the top of the page; the rows it is about can be far below. Under a
    // question too: what is not said there is said on the page once the question is gone.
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
                                        // Storing the key needs an authenticated cipher too, not just
                                        // reading it back: the keystore key is created so that it
                                        // cannot be used at all without a fresh authentication.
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
                                // Short enough to stay on one line beside a tile and a switch.
                                // "Unlock with biometrics" wrapped, and a wrapped title turns a row
                                // into a paragraph with a control floating beside it.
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

                    // What someone is entitled to know before turning it on, said next to the
                    // switch rather than in a help page nobody opens.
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
        Autofill(model)
        Transfer(
            model = model,
            working = model.busy && !asking,
            onExport = { ask = Ask.Export },
            onExported = { notices.say("Backup saved.") },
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

/**
 * A file that asks for a costlier unlock than this app's own exports (R-IMPORT-03). Nothing has
 * been derived yet; the owner decides whether to spend the time, knowing why it might be asked.
 */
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

/** What this screen is in the middle of asking for. One at a time, by construction. */
private enum class Ask { Export, Change }

/** [AutofillSection] as things stand, read again each time the application comes to the front. */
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

/** Filling in Chrome, from plain values. [state] is null on a phone that has no autofill. */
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
 * A switch another application holds: how it stands, and on a tap the page to change it. A word and
 * no `Switch`, which would promise to turn under the finger. [on] is null while it is not known;
 * without [onClick] the row only says.
 */
@Composable
private fun SwitchElsewhere(glyph: String, title: String, detail: String, on: Boolean?, onClick: (() -> Unit)?) {
    // Merged also where it can't be tapped, so that a screen reader says "Off" with what is off.
    PanelRow(onClick, Modifier.semantics(mergeDescendants = true) {}) {
        GlyphTile(glyph, MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            // The word goes under a title that leaves no room beside it, at a large text size.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    title,
                    Modifier.padding(end = Metrics.Space.S.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                // Its place is kept while an answer may come, or the row would grow with it.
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

/**
 * Taking a copy off the phone, and putting one back.
 *
 * There is no account and no server, so this is the only way a vault ever leaves this device
 * and the only way one arrives. Both sit under one heading because they are two directions of
 * the same thing, and because whoever is looking for "backup" needs to find "restore" beside
 * it rather than discover later that it was never there.
 */
@Composable
private fun Transfer(
    model: SettingsModel,
    working: Boolean,
    onExport: () -> Unit,
    onExported: () -> Unit,
) {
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

    // The bytes exist before a destination does, so where to put them is asked for the moment
    // they are ready rather than before the passphrase has even been typed.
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

/** The passphrase row, in the security group beside biometric unlock. */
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

/** One count in an import's summary. */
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

/** What the file holds otherwise than the vault, which restoring it leaves as it is (R-IMPORT-11). */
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

/** The same sheet from plain numbers, which is what the render harness can supply. */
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
                    // Named as well as counted. This is the only outcome that destroys
                    // something already here, and there is no undo anywhere in this app.
                    Text(
                        "Deleted in the backup, so they'll be deleted here too: " + removed.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            // Nothing to do, nothing left as it is and nothing damaged: only then is all of it here.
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
    /** What went wrong with the passphrase that opens something, said under that passphrase. */
    problem: String? = null,
) {
    var current by remember { mutableStateOf("") }
    val chosen = rememberChosenPassphrase()
    var asked by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val currentFocus = remember { FocusRequester() }
    // A length rule belongs on a passphrase being *chosen*, never on one being *entered*.
    // `repeated` is what distinguishes the two, and applying the minimum to both would make
    // a file whose passphrase is seven characters impossible to open — the file's passphrase
    // is whatever it already is, and this screen does not get a vote.
    val submit = submit@{
        if (busy) return@submit
        asked = true
        // Asked of both before either is acted on, so that one press names every gap; the cursor
        // ends on the first.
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
