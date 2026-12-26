package com.passmanager.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.passmanager.R
import com.passmanager.design.Logo

/**
 * The mark: the shield, centred on its fixed mint plate.
 *
 * The same drawing the launcher icon places, framed by the same fraction, so the tile on the home
 * screen and the mark on the lock screen are one lockup rather than two that resemble each other.
 * The desktop packs the same XML file and draws it itself (`design/ShieldArt.kt`).
 *
 * The plate is `@color/logo_plate` and deliberately not the running scheme's
 * `primaryContainer`: the art is fixed light-scheme colour, and on the dark scheme's container the
 * outer shield measures 1.22:1 — the mark disappears at night. `ColourTokenTest` keeps the plate
 * legible; the shield itself is drawn in its own six colours and is never tinted.
 *
 * It says nothing to a screen reader. A logo beside a title the reader already announces is one
 * more thing between a blind owner and their passwords.
 */
@Composable
fun AppShieldLogo(size: Dp, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(Logo.PLATE_RADIUS_PERCENT),
        color = colorResource(R.color.logo_plate),
        modifier = modifier.size(size).clearAndSetSemantics {},
    ) {
        Box(contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(R.drawable.ic_vault_shield),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(Logo.FILL_FRACTION),
            )
        }
    }
}
