package com.passmanager.items

import com.passmanager.ui.components.sidesPadding
import com.passmanager.ui.components.sideInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.AppShieldLogo
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.theme.ButtonShape
import com.passmanager.ui.theme.FabShape
import kotlinx.coroutines.launch

/**
 * The vault list, inside the two things that reach everything else: a drawer, and the bar and
 * button the list carries itself.
 *
 * The split between them is the decision worth stating. The drawer holds the places you visit —
 * the generator, settings, what this is. Locking, adding and the desktop link are **not** in
 * it: locking is the safety action and sits in the list's own bar, one tap from anywhere on the
 * list; adding is the reason the application is open and is the one raised button; and whether
 * a computer is connected is a fact about the vault right now, so the bar's desktop button
 * carries a dot and the list a status line while it is. A drawer entry with a badge is a fact
 * nobody sees.
 */
/** Where the drawer and the list's actions lead. The application decides what each one opens. */
class ShellActions(
    val onEntry: (VaultItem) -> Unit = {},
    /** Adds an entry, with a title when one is known already. */
    val onAdd: (String) -> Unit = {},
    val onGenerator: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onAbout: () -> Unit = {},
    val onLock: () -> Unit = {},
    val onDesktop: () -> Unit = {},
)

/**
 * What the list shows about a paired computer: whether there is one, whether it is [connected] or
 * a lost connection is being tried again, and the status line that says so. The banner is passed
 * in rather than built here, so the list does not depend on the pairing package.
 */
class DesktopSlot(
    val live: Boolean = false,
    val connected: Boolean = live,
    val banner: @Composable () -> Unit = {},
)

/**
 * [selected] is the entry open beside the list when the window is wide enough for both; its
 * row is marked so the two panes read as one screen. [initialDrawer] is how the drawer starts,
 * which is closed everywhere but in a picture of the drawer itself.
 */
@Composable
fun VaultShell(
    model: ItemsModel,
    list: LazyListState = rememberLazyListState(),
    actions: ShellActions = ShellActions(),
    desktop: DesktopSlot = DesktopSlot(),
    selected: ItemId? = null,
    modifier: Modifier = Modifier,
    initialDrawer: DrawerValue = DrawerValue.Closed,
) {
    val drawer = rememberDrawerState(initialDrawer)
    val scope = rememberCoroutineScope()
    fun close() = scope.launch { drawer.close() }
    BackHandler(enabled = drawer.isOpen) { close() }

    ModalNavigationDrawer(
        drawerState = drawer,
        modifier = modifier,
        drawerContent = {
            // Never the whole width: a strip of the list stays in view, and tapping it closes
            // the drawer. On a 360dp phone the sheet's own 360dp cap would cover everything.
            val widest = (LocalConfiguration.current.screenWidthDp - DrawerEdgeDp).coerceAtMost(DrawerMaxDp)
            ModalDrawerSheet(
                modifier = Modifier.widthIn(max = widest.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Vertical)
                    .add(sideInsets.only(WindowInsetsSides.Start)),
            ) {
                DrawerContents(
                    count = model.items.size,
                    onGenerator = {
                        close()
                        actions.onGenerator()
                    },
                    onSettings = {
                        close()
                        actions.onSettings()
                    },
                    onAbout = {
                        close()
                        actions.onAbout()
                    },
                )
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            VaultListScreen(
                model = model,
                list = list,
                onOpen = actions.onEntry,
                onMenu = { scope.launch { drawer.open() } },
                onLock = actions.onLock,
                onDesktop = actions.onDesktop,
                onAdd = actions.onAdd,
                desktop = desktop,
                selected = selected,
            )
            // The empty vault has a button of its own in the middle of the page, and so has a
            // search that found nothing: that one adds what was looked for (R-SEARCH-03).
            val offered = model.items.isEmpty() || model.search.offersToAdd
            if (!offered) {
                NewEntryButton(
                    list = list,
                    onAdd = { actions.onAdd("") },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .sidesPadding()
                        .padding(Metrics.Space.M.dp),
                )
            }
        }
    }
}

@Composable
private fun DrawerContents(count: Int, onGenerator: () -> Unit, onSettings: () -> Unit, onAbout: () -> Unit) {
    Column(
        Modifier
            .statusBarsPadding()
            .padding(horizontal = Metrics.Space.S.dp, vertical = Metrics.Space.M.dp),
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
    ) {
        Row(
            Modifier.padding(horizontal = Metrics.Space.S.dp, vertical = Metrics.Space.XS.dp),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppShieldLogo(Metrics.Size.TILE.dp)
            Column {
                Text("PassManager", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$count ${if (count == 1) "entry" else "entries"} · Unlocked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(
            Modifier.padding(vertical = Metrics.Space.XS.dp),
            thickness = Metrics.Stroke.HAIRLINE.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        DrawerRow(Glyphs.GENERATE, "Password generator", onGenerator)
        DrawerRow(Glyphs.SETTINGS, "Settings", onSettings)
        DrawerRow(Glyphs.INFO, "About", onAbout)
    }
}

@Composable
private fun DrawerRow(glyph: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.Size.FIELD.dp)
            .clip(ButtonShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Metrics.Space.S.dp),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // As wide as the logo above, so that every name in the drawer starts on one line.
        Box(Modifier.width(Metrics.Size.TILE.dp), contentAlignment = Alignment.Center) {
            Glyph(glyph, label = null, size = Metrics.Size.GLYPH, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * The one raised action: an extended button, glyph and words, because "+" alone in a vault that
 * holds five kinds of thing does not say what it adds. The words go once the list is scrolled,
 * where they would lie over the names being read; the sign is recognised by then.
 */
@Composable
private fun NewEntryButton(list: LazyListState, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val scrolled by remember(list) { derivedStateOf { list.canScrollBackward } }
    // Beside another application the list may be four rows tall, and a labelled button would sit over one.
    val compact = scrolled || LocalConfiguration.current.screenHeightDp < CompactHeightDp
    Row(
        modifier
            .heightIn(min = Metrics.Size.FAB.dp)
            .then(if (compact) Modifier.widthIn(min = Metrics.Size.FAB.dp) else Modifier)
            .clip(FabShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onAdd)
            .semantics { contentDescription = "Add an entry" }
            .padding(
                start = if (compact) 0.dp else Metrics.Space.M.dp,
                end = if (compact) 0.dp else Metrics.Space.L.dp,
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Glyphs.ADD, label = null, tint = MaterialTheme.colorScheme.onPrimary)
        if (!compact) {
            Spacer(Modifier.width(Metrics.Space.XS.dp))
            Text("New entry", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** Below this a window has only part of the screen, whatever its width. */
private const val CompactHeightDp = 480

/** The drawer's own cap, and the strip of the screen it always leaves showing. */
private const val DrawerMaxDp = 360
private const val DrawerEdgeDp = 56
