package com.passmanager.desktop.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset

/** [by] wider at each side than the room it is given, into its container's margin. */
internal fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placed = measurable.measure(constraints.offset(horizontal = 2 * extra))
    layout(placed.width - 2 * extra, placed.height) { placed.place(-extra, 0) }
}
