package com.passmanager.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.passmanager.design.CardFaces

/**
 * Mastercard's mark in its own colours, to be drawn untinted: the bundle has its shape in one
 * colour, as it has every brand's. The two discs stand on a thin edge of the card's ink, without
 * which the red one is lost on a red card (Ziraat, Akbank, HSBC).
 */
val MastercardMark: ImageVector = ImageVector.Builder("mastercard", 24.dp, 24.dp, viewportWidth = 174f, viewportHeight = 174f)
    .part(CardFaces.ON_FACE, "M56 31a56 56 0 1 0 0 112a56 56 0 1 0 0-112z")
    .part(CardFaces.ON_FACE, "M118 31a56 56 0 1 0 0 112a56 56 0 1 0 0-112z")
    .part(CardFaces.MASTERCARD_RED, "M56 37a50 50 0 1 0 0 100a50 50 0 1 0 0-100z")
    .part(CardFaces.MASTERCARD_YELLOW, "M118 37a50 50 0 1 0 0 100a50 50 0 1 0 0-100z")
    .part(CardFaces.MASTERCARD_BOTH, "M87 47.8a50 50 0 0 1 0 78.4a50 50 0 0 1 0-78.4z")
    .build()

private fun ImageVector.Builder.part(colour: Long, path: String) =
    addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color(colour)))
