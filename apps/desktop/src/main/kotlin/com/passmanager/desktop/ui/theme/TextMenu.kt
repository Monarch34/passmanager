package com.passmanager.desktop.ui.theme

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberPopupPositionProviderAtPosition
import com.passmanager.design.Metrics

/**
 * Cut, copy and paste under a right click, in the application's own colours and letters: the
 * library's menu is a white box in the dark theme too.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal object TextMenu : ContextMenuRepresentation {

    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        val open = state.status as? ContextMenuState.Status.Open ?: return
        val close = { state.status = ContextMenuState.Status.Closed }
        // The menu's own, once it is drawn. After a click nothing but a field takes the keyboard until it is used.
        var move by remember { mutableStateOf<(FocusDirection) -> Unit>({}) }
        Popup(
            popupPositionProvider = rememberPopupPositionProviderAtPosition(open.rect.center),
            onDismissRequest = close,
            properties = PopupProperties(focusable = true),
            onKeyEvent = {
                val way = when (it.key) {
                    Key.DirectionDown -> FocusDirection.Next
                    Key.DirectionUp -> FocusDirection.Previous
                    else -> null
                }
                if (way != null && it.type == KeyEventType.KeyDown) move(way)
                way != null
            },
        ) {
            val colours = MaterialTheme.colorScheme
            val focus = LocalFocusManager.current
            val input = LocalInputModeManager.current
            SideEffect { move = { if (input.requestInputMode(InputMode.Keyboard)) focus.moveFocus(it) } }
            Column(
                Modifier
                    .background(colours.surfaceContainerHighest, FieldShape)
                    .border(Metrics.Stroke.HAIRLINE.dp, colours.outlineVariant, FieldShape)
                    .padding(Metrics.Space.XXS.dp)
                    .width(IntrinsicSize.Max),
            ) {
                items().forEach { item ->
                    Text(
                        item.label,
                        Modifier
                            .fillMaxWidth()
                            .clip(ChipShape)
                            .clickable(item.enabled, role = Role.Button) {
                                close()
                                item.onClick()
                            }
                            .padding(horizontal = Metrics.Space.S.dp, vertical = Metrics.Space.XS.dp)
                            .alpha(if (item.enabled) 1f else Metrics.Alpha.DISABLED / 100f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colours.onSurface,
                    )
                }
            }
        }
    }
}
