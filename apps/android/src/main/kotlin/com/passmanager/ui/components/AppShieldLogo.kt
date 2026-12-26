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
 * The plate is the fixed `logo_plate` and not the scheme's `primaryContainer`: on that the shield
 * cannot be seen in the dark theme.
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
