package com.passmanager.unlock

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.passmanager.ui.components.FieldInput
import com.passmanager.ui.components.Sheet
import com.passmanager.ui.components.SheetCancel
import com.passmanager.ui.components.SheetConfirm
import com.passmanager.ui.components.inertWhile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.Motion
import com.passmanager.ui.components.AppShieldLogo
import com.passmanager.ui.components.BarHeight
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.components.PanelField
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.RevealAction
import com.passmanager.ui.components.TopBar
import com.passmanager.ui.components.promptForCipher
import com.passmanager.ui.components.rememberChosenPassphrase
import com.passmanager.ui.theme.PillShape
import com.passmanager.domain.password.PassphrasePolicy
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import com.passmanager.ui.components.QuietButton
import com.passmanager.ui.components.SecondaryButton

@Composable
private fun UnlockScaffold(
    title: String,
    subtitle: String,
    shake: Int,
    covered: Boolean = false,
    onClose: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().inertWhile(covered)) {
        // The logo gives way first, so that the field and the button stay on screen with the keyboard up.
        val hero = if (maxHeight < 560.dp) 48 else if (maxHeight < 720.dp) Metrics.Size.SHIELD_COMPACT else 88
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(top = if (onClose == null) 0.dp else BarHeight.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Metrics.Space.XL.dp, vertical = Metrics.Space.XL.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = Metrics.Layout.FORM.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppShieldLogo(hero.dp)
                Spacer(Modifier.height(Metrics.Space.XL.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(Metrics.Space.XS.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Metrics.Space.XXL.dp))
                Column(
                    Modifier.fillMaxWidth().shake(shake),
                    verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
                ) { content() }
            }
        }
        // The large title is the heading; the bar's copy is neither drawn nor read out.
        onClose?.let { TopBar(title, it, backGlyph = Glyphs.CLOSE, backLabel = "Close", titleAlpha = 0f) }
    }
}

/** Shakes when [refusals] goes up, but not on the first composition: re-entering a screen is no refusal. */
@Composable
private fun Modifier.shake(refusals: Int): Modifier {
    val displacement = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    var seen by remember { mutableIntStateOf(refusals) }
    LaunchedEffect(refusals) {
        if (refusals == seen) return@LaunchedEffect
        seen = refusals
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val step = Motion.SHAKE_MS / SHAKE.size
        for (dx in SHAKE) displacement.animateTo(dx, tween(durationMillis = step))
    }
    return this.offset { IntOffset(displacement.value.roundToInt(), 0) }
}

/** In pixels. */
private val SHAKE = listOf(-12f, 10f, -7f, 4f, 0f)

@Composable
private fun CreateOrUnlockFailure(message: String?) {
    message ?: return
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Metrics.Space.M.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
fun CreateVaultScreen(model: UnlockModel) {
    val chosen = rememberChosenPassphrase()
    var revealed by remember { mutableStateOf(false) }
    val create = { if (!model.busy && chosen.check()) model.create(chosen.typed) }

    UnlockScaffold(
        title = "Create your vault",
        subtitle = "Your vault is encrypted and kept only on this phone. No account, no cloud.",
        shake = model.refusals,
    ) {
        PanelField(
            "Passphrase", chosen.typed, { chosen.typed = it },
            secret = true, revealed = revealed,
            supporting = PassphrasePolicy.rule(chosen.typed),
            error = chosen.tooShort,
            focus = chosen.typedFocus,
            trailing = { RevealAction(revealed, "passphrase") { revealed = !revealed } },
        )
        PanelField(
            "Confirm passphrase", chosen.again, { chosen.again = it },
            secret = true, revealed = revealed,
            supporting = chosen.againProblem,
            error = chosen.againProblem != null,
            focus = chosen.againFocus,
            onDone = create,
        )
        Hint("If you forget it, the vault can't be opened. There is no reset.")
        CreateOrUnlockFailure(model.failureMessage)

        PrimaryButton(
            "Create vault",
            create,
            busy = "Creating…".takeIf { model.busy },
        )
        Hint("Have a backup? Restore it in Settings once the vault is created.", align = TextAlign.Center)
    }
}

/**
 * An older copy than this phone last opened (ADR-0014 §3). Keeping it locked comes first: one that the owner
 * did not restore was put there by somebody. [onClose] is [LockScreen]'s.
 */
@Composable
fun OlderCopyScreen(model: UnlockModel, onClose: (() -> Unit)?) {
    val older = model.olderCopy ?: return
    UnlockScaffold(
        title = "This is an older copy",
        subtitle = "This phone has opened a newer one.",
        shake = model.refusals,
        onClose = onClose,
    ) {
        Text(
            "Entries saved since then are missing from it. If you didn't restore a backup " +
                "yourself, keep it locked: someone may have replaced it. Nothing changes until " +
                "you choose.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Hint(
            "This copy has been saved ${times(older.generation)}, the newer one ${times(older.remembered)}.",
            align = TextAlign.Center,
        )
        PrimaryButton("Keep it locked", model::keepOlderCopyLocked)
        SecondaryButton("Open this older copy", model::openOlderCopy, Modifier.fillMaxWidth())
    }
}

private fun times(n: Long): String = if (n == 1L) "once" else "$n times"

/**
 * [onClose] leads back to the browser's page this stands over, where the vault cannot be deleted; null in
 * the application.
 */
@Composable
fun LockScreen(model: UnlockModel, onClose: (() -> Unit)? = null) {
    var passphrase by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    var confirmingReset by remember { mutableStateOf(false) }
    val activity = LocalActivity.current as? FragmentActivity
    val biometrics = model.biometricsEnabled

    fun unlockWithBiometrics() {
        val cipher = model.cipherToUnlock() ?: return
        activity?.promptForCipher(
            cipher = cipher,
            title = "Unlock your vault",
            subtitle = "",
            onSuccess = model::completeUnlockWithBiometrics,
            onFailure = model::biometricFailed,
        )
    }

    val unlock = {
        if (passphrase.isNotEmpty() && !model.busy) {
            model.unlock(passphrase)
            passphrase = ""
            revealed = false
        }
    }

    OnEachArrival { if (model.asksAtOnce) unlockWithBiometrics() }

    if (model.olderCopy != null) {
        OlderCopyScreen(model, onClose)
        return
    }

    UnlockScaffold(
        title = "Vault locked",
        subtitle = "Enter your passphrase to unlock.",
        shake = model.refusals,
        covered = confirmingReset,
        onClose = onClose,
    ) {
        PanelField(
            "Passphrase", passphrase, { passphrase = it },
            secret = true, revealed = revealed,
            supporting = model.passphraseProblem,
            error = model.passphraseProblem != null,
            onDone = unlock,
            trailing = { RevealAction(revealed, "passphrase") { revealed = !revealed } },
        )
        if (model.passphraseProblem == null) CreateOrUnlockFailure(model.failureMessage)

        PrimaryButton(
            "Unlock",
            unlock,
            enabled = passphrase.isNotEmpty(),
            busy = "Unlocking…".takeIf { model.busy },
        )

        if (biometrics) {
            SecondaryButton(
                "Unlock with biometrics",
                { unlockWithBiometrics() },
                Modifier.fillMaxWidth(),
                glyph = Glyphs.FINGERPRINT,
            )
        }

        if (onClose == null) {
            QuietButton("Forgot your passphrase?", { confirmingReset = true }, Modifier.fillMaxWidth())
        }
    }

    if (confirmingReset) {
        ForgottenSheet(
            biometrics = biometrics,
            onDelete = {
                confirmingReset = false
                model.startOver()
            },
            onCancel = { confirmingReset = false },
        )
    }
}

/**
 * Runs [action] each time the application comes to the front with this on screen (R-FLOW-17). Not when it is
 * composed, since the vault locks as the application leaves and Android refuses a prompt then. Not again
 * after a cancel either, which would trap someone who wants to type.
 */
@Composable
internal fun OnEachArrival(action: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(action)
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { lifecycle.withResumed { latest() } }
    }
}

/** Asks for a typed word, as no other question does: it deletes everything, on a screen anyone can reach. */
@Composable
internal fun ForgottenSheet(biometrics: Boolean, onDelete: () -> Unit, onCancel: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val sure = typed.trim().equals(DeleteWord, ignoreCase = true)
    val focus = LocalFocusManager.current
    Sheet(
        title = "Forgot your passphrase?",
        onCancel = onCancel,
        content = {
            Text(
                if (biometrics) {
                    "Your fingerprint or face still opens this vault. Unlock with it and export a " +
                        "backup under a new passphrase; you can restore that into a new vault."
                } else {
                    "Nobody can reset it. If you have exported a backup, its own passphrase still opens it."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Deleting this vault removes every entry and file in it from this phone, for good.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // The keyboard's own key only closes it: deleting is the button's alone.
            PanelField(
                "Type “$DeleteWord” to delete it", typed, { typed = it },
                input = FieldInput.Search,
                onDone = focus::clearFocus,
            )
        },
        actions = {
            SheetCancel(onCancel)
            SheetConfirm("Delete vault", onDelete, destructive = true, enabled = sure)
        },
    )
}

private const val DeleteWord = "delete"

@Composable
private fun Hint(text: String, align: TextAlign = TextAlign.Start) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        // Where a field's own helper text starts.
        modifier = Modifier.fillMaxWidth().padding(horizontal = Metrics.Space.M.dp),
    )
}
