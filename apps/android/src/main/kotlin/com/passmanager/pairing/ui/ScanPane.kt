package com.passmanager.pairing.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.passmanager.pairing.AdbQr
import com.passmanager.pairing.QrScanner
import com.passmanager.design.Glyphs
import com.passmanager.ui.components.GlyphTile
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.SecondaryButton
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.theme.CardShape

/** Where the two permissions pairing needs stand, as far as this screen has seen. */
private enum class Access { NotAsked, Granted, CameraRefused, NetworkRefused, NoCamera, CameraFailed }

/**
 * The scanner, and the asking that comes before it.
 *
 * Pairing needs two things Android will not give without the owner's word, and both are asked
 * for here, on the screen that says what they are for, and not at install or at launch — a
 * password manager that wants the camera before it has said why deserves the refusal it gets.
 *
 * - **The camera**, to read the code on the computer's screen. The preview is a viewfinder
 *   and nothing else: one frame at a time is looked at for a QR code, in memory, by a decoder
 *   that ships inside the application; no frame is kept, and the camera is released the moment
 *   a desktop's code is read or this screen is left.
 * - **The local network**, from Android 17 on. An application that targets it may not open a
 *   connection to an address on the Wi-Fi it is on until the owner allows it; without that the
 *   connection to the computer does not fail, it simply never completes. Older versions have
 *   no such permission and nothing is asked.
 *
 * Both are asked before the camera starts, so that a scanned code can be dialled at once: a
 * desktop's code is only good for a few minutes, and a permission dialog is a poor thing to meet
 * after the scan has already succeeded. One after the other, and the second only when the first
 * was given: how each was answered is then known, and a refusal is not met with another question.
 */
@Composable
internal fun ScanPane(hint: String?, onText: (String) -> Boolean, onCancel: () -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(context.currentAccess(asked = false)) }
    // A QR text over adb, debug builds only (AdbQr), whatever the camera's state: only the camera
    // is skipped, not the local network permission, without which the connection never completes.
    // A shipped build's AdbQr takes nothing.
    val currentOnText by rememberUpdatedState(onText)
    LaunchedEffect(Unit) { AdbQr.serve { text -> context.mayReachLan() && currentOnText(text) } }
    // Refused twice, a permission is not asked for again: Android answers for the owner, without a word.
    // A question closed without an answer looks the same afterwards, and is told apart by how long it
    // took: Android is quicker than anyone who had to read it.
    val activity = LocalActivity.current
    var asksAgain by remember { mutableStateOf(false) }
    var refusedBefore by remember { mutableStateOf(false) }
    var askedAt by remember { mutableLongStateOf(0) }
    var asking by remember { mutableStateOf<String?>(null) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { given ->
        asking = if (given) context.missingPermission() else null
        if (asking == null) {
            access = context.currentAccess(asked = true)
            val unanswered = !refusedBefore && SystemClock.elapsedRealtime() - askedAt > AndroidAnswersWithinMs
            asksAgain = activity?.wasRefusedOnce() == true || unanswered
        }
    }
    LaunchedEffect(asking) {
        val permission = asking ?: return@LaunchedEffect
        refusedBefore = activity?.wasRefusedOnce() == true
        askedAt = SystemClock.elapsedRealtime()
        question.launch(permission)
    }
    val askForThem = {
        asking = context.missingPermission()
        // Given meanwhile in the settings, on a divided screen: there is nothing left to ask.
        if (asking == null) access = context.currentAccess(asked = true)
    }

    val subtitle = when (access) {
        Access.Granted -> "Open PassManager on your computer and point the camera at the code it shows."
        Access.NotAsked -> "Your phone reads a code on the computer's screen, then connects to it over Wi-Fi."
        Access.CameraRefused -> "Without the camera there is no way to read the computer's code. $AllowInSettings"
        Access.NetworkRefused ->
            "Without this permission the phone can't reach the computer. $AllowInSettings"
        Access.NoCamera -> "This device can't read the code on the computer. Pair from a phone that has a camera."
        Access.CameraFailed -> "Close any other app that's using it and try again."
    }

    PairingFrame(
        when (access) {
            Access.NoCamera -> "No camera to scan with"
            Access.CameraFailed -> "The camera didn't start"
            Access.CameraRefused -> "Allow the camera"
            Access.NetworkRefused -> "Allow nearby devices"
            else -> "Scan the code on your computer"
        },
        back = "Cancel",
        onBack = onCancel,
        subtitle = subtitle,
        glyph = Glyphs.SCAN,
    ) {
        when (access) {
            Access.Granted -> {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(CardShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    QrScanner(
                        onText = onText,
                        onUnavailable = { access = Access.CameraFailed },
                        modifier = Modifier.matchParentSize(),
                    )
                }
                if (hint != null) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SectionFootnote(
                    "Both devices need to be on the same Wi-Fi. The camera only reads the code; " +
                        "nothing is photographed or saved."
                )
            }

            Access.NotAsked -> {
                PanelCard {
                    Need(Glyphs.SCAN, "Camera", "Reads the code. Nothing is saved.")
                    if (needsLocalNetworkPermission) {
                        PanelRowDivider(TileRowInset)
                        Need(
                            Glyphs.DESKTOP,
                            "Nearby devices",
                            "Reaches your computer over Wi-Fi. No other device is contacted.",
                        )
                    }
                }
                PrimaryButton("Continue", askForThem)
            }

            Access.CameraRefused, Access.NetworkRefused -> Refused(onAskAgain = askForThem.takeIf { asksAgain })

            Access.CameraFailed -> PrimaryButton("Try again", { access = context.currentAccess(asked = true) })

            Access.NoCamera -> Unit
        }
    }
}

/** The ways on from a refusal: the question once more, while Android still puts it, and its settings. */
@Composable
private fun Refused(onAskAgain: (() -> Unit)?) {
    val context = LocalContext.current
    val openSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
    if (onAskAgain == null) {
        PrimaryButton("Open settings", openSettings, glyph = Glyphs.SETTINGS)
    } else {
        PrimaryButton("Ask again", onAskAgain)
        SecondaryButton("Open settings", openSettings, Modifier.fillMaxWidth(), glyph = Glyphs.SETTINGS)
    }
}

/** One permission, what it is for, and nothing it is not for. */
@Composable
private fun Need(glyph: String, name: String, why: String) {
    PanelRow {
        GlyphTile(glyph, MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(
                why,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val AllowInSettings = "You can allow it in system settings. PassManager locks while you're there."

/**
 * Android 17. Named by its number: the permission below did not exist before it, and asking an
 * older system for a permission it has never heard of is answered with an instant refusal.
 */
private const val LocalNetworkPermissionFromApi = 37

private val needsLocalNetworkPermission: Boolean
    get() = Build.VERSION.SDK_INT >= LocalNetworkPermissionFromApi

private val neededPermissions: Array<String>
    get() = if (needsLocalNetworkPermission) {
        arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_LOCAL_NETWORK)
    } else {
        arrayOf(Manifest.permission.CAMERA)
    }

private fun Context.isGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** The first of them the owner has not given, or null when nothing is missing. */
private fun Context.missingPermission(): String? = neededPermissions.firstOrNull { !isGranted(it) }

/** Whether what is missing was refused once, so that Android puts the question one more time. */
private fun Activity.wasRefusedOnce(): Boolean =
    missingPermission()?.let { ActivityCompat.shouldShowRequestPermissionRationale(this, it) } == true

private const val AndroidAnswersWithinMs = 500L

private fun Context.mayReachLan(): Boolean =
    !needsLocalNetworkPermission || isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)

/**
 * Read from the system rather than from the dialog's answer, so that it is also right when the
 * owner comes back from the settings screen. [asked] tells "not yet asked" from "refused",
 * which the system does not.
 */
private fun Context.currentAccess(asked: Boolean): Access {
    if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return Access.NoCamera
    val camera = isGranted(Manifest.permission.CAMERA)
    val network = mayReachLan()
    return when {
        camera && network -> Access.Granted
        !asked -> Access.NotAsked
        !camera -> Access.CameraRefused
        else -> Access.NetworkRefused
    }
}
