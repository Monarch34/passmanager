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
 * While a computer is connected the screen stays on (R-LINK-13): going off, it would lock the vault and end
 * the session. A request vibrates once (R-LINK-14), as the owner is looking at the computer.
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
