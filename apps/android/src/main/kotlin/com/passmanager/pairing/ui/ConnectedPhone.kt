package com.passmanager.pairing.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalHapticFeedback
import com.passmanager.pairing.PairingModel

/**
 * What the phone itself does while a computer is connected.
 *
 * - **Its screen stays on** (R-LINK-13). The screen going off locks the vault, and the lock ends
 *   the session: at a thirty second timeout the computer would be sent away between two
 *   passwords. The power button still locks at once, and the timeout is back as soon as the
 *   computer is gone.
 * - **It vibrates once for a request** (R-LINK-14), also when it is turned while one waits: the
 *   owner is looking at the computer then, not at the phone beside it.
 */
@Composable
fun ConnectedPhone(model: PairingModel) {
    if (model.isConnected) Box(Modifier.keepScreenOn())

    val request = model.approval?.req ?: return
    val haptics = LocalHapticFeedback.current
    var felt by rememberSaveable(request) { mutableStateOf(false) }
    LaunchedEffect(request) {
        if (!felt) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        felt = true
    }
}
