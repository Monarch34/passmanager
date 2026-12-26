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

private enum class Access { NotAsked, Granted, CameraRefused, NetworkRefused, NoCamera, CameraFailed }

/**
 * The scanner, and the permissions before it: the camera, and from Android 17 the local network, without
 * which the connection never completes. Both are asked for before the scan, because a scanned code must be
 * dialled within minutes, and one after the other, so that it is known how each was answered.
 */
@Composable
internal fun ScanPane(hint: String?, onText: (String) -> Boolean, onCancel: () -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(context.currentAccess(asked = false)) }
    // A QR text over adb, in debug builds only (AdbQr). It skips the camera, not the network permission.
    val currentOnText by rememberUpdatedState(onText)
    LaunchedEffect(Unit) { AdbQr.serve { text -> context.mayReachLan() && currentOnText(text) } }
    // Refused twice, a permission is refused by Android at once, without a dialog. A dialog closed without an
    // answer looks the same afterwards, and is told apart by how long it took.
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
        // Given meanwhile in the settings, on a divided screen.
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

/** [onAskAgain] is null once Android no longer shows the question. */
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

/** Android 17. An older system answers a request for a permission it does not know with a refusal. */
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

private fun Context.missingPermission(): String? = neededPermissions.firstOrNull { !isGranted(it) }

/** Whether what is missing was refused once, so that Android shows the question one more time. */
private fun Activity.wasRefusedOnce(): Boolean =
    missingPermission()?.let { ActivityCompat.shouldShowRequestPermissionRationale(this, it) } == true

private const val AndroidAnswersWithinMs = 500L

private fun Context.mayReachLan(): Boolean =
    !needsLocalNetworkPermission || isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)

/**
 * Read from the system and not from the dialog's answer, so that it is right after a visit to the settings.
 * [asked] tells "not yet asked" from "refused", which the system does not.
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
