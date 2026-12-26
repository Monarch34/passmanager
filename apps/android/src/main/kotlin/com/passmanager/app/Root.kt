package com.passmanager.app

import androidx.activity.compose.BackHandler
import com.passmanager.ui.components.PanelEmptyState
import com.passmanager.design.Glyphs
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemCategory
import com.passmanager.items.AddEditItemScreen
import com.passmanager.items.DesktopSlot
import com.passmanager.items.ItemDetailScreen
import com.passmanager.items.ShellActions
import com.passmanager.items.VaultShell
import com.passmanager.pairing.PairingModel
import com.passmanager.pairing.ui.ApprovalSheet
import com.passmanager.pairing.ui.ConnectedPhone
import com.passmanager.pairing.ui.DesktopBanner
import com.passmanager.pairing.ui.PairingScreen
import com.passmanager.settings.SettingsScreen
import com.passmanager.ui.components.LocalNotices
import com.passmanager.ui.components.NoticeHost
import com.passmanager.ui.components.LocalReducedMotion
import com.passmanager.ui.components.rememberNotices
import com.passmanager.ui.components.rememberReducedMotion
import com.passmanager.ui.components.routeChange
import com.passmanager.ui.components.sideInsets
import com.passmanager.ui.components.sidesPadding
import com.passmanager.ui.screens.AboutScreen
import com.passmanager.ui.screens.GeneratorScreen
import com.passmanager.unlock.CreateVaultScreen
import com.passmanager.unlock.LockScreen

/**
 * Navigation (ADR-0005 M6): which screen is drawn, and the one holder each is given. The only
 * composable that sees [AppModel]; every screen below it takes its own feature's holder.
 */
@Composable
internal fun Root(model: AppModel = viewModel()) {
    when (model.phase) {
        AppModel.Phase.Empty -> CreateVaultScreen(model.unlockModel)
        AppModel.Phase.Locked -> LockScreen(model.unlockModel)
        AppModel.Phase.Unlocked -> Unlocked(model)
    }
}

/**
 * The open vault: one screen at a time, and one answer to Back.
 *
 * Where the owner is lives in the view model rather than here, so that a rotation does not
 * throw them out of an entry and so that locking can clear it in the same breath as the key.
 * This composable only reads it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Unlocked(model: AppModel) {
    // The single Back in the application. Disabled on the whole list, where the system's own
    // meaning — leave the application — is the right one, and leaving locks the vault. A list
    // narrowed by a search or a kind is made whole first (R-FLOW-16), but not from under the
    // keyboard: Back there puts the keyboard away, to see what was found.
    val focus = LocalFocusManager.current
    BackHandler(enabled = model.canGoBack || (model.itemsModel.search.isNarrowed && !WindowInsets.isImeVisible)) {
        if (!model.back()) {
            focus.clearFocus()
            model.itemsModel.search.showAll()
        }
    }

    // Remembered out here, above the switch, so that opening an entry and coming back returns
    // to where the list was rather than to its top. Inside the list it would be a new state
    // every time the route changed, which is what the owner would feel as "it jumped".
    val list = rememberLazyListState()

    // Also here, and deliberately not above this function: a line saying a password has been
    // copied must not survive the vault being locked, and the surest way to arrange that is
    // for the thing that shows it to leave the composition when the phase does.
    val notices = rememberNotices()

    val still = rememberReducedMotion()

    CompositionLocalProvider(
        LocalNotices provides notices,
        LocalReducedMotion provides still,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val route = model.route
    // Wide enough for the list and an entry side by side, as on a tablet. The list then stays
    // where it is and only the pane beside it changes; the screens that are not about one entry
    // still take the whole window.
    val twoPane = maxWidth >= Metrics.Layout.EXPANDED.dp
    if (twoPane && route.isPaned) {
        // Each pane clears only the edge of the phone it lies along.
        val sides = sideInsets
        val start = sides.asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .width(Metrics.Layout.LIST_PANE.dp + start)
                    .fillMaxHeight()
                    .consumeWindowInsets(sides.only(WindowInsetsSides.End)),
            ) {
                VaultShell(
                    model.itemsModel,
                    list,
                    shellActions(model),
                    desktopSlot(model.pairing) { model.open(Route.Desktop) },
                    selected = (route as? Route.Entry)?.let { model.itemsModel.item(it.id)?.id },
                )
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(sides.only(WindowInsetsSides.Start))) {
                AnimatedContent(
                    targetState = route,
                    transitionSpec = { routeChange(still) },
                    label = "pane",
                ) { shown ->
                    if (shown == Route.Vault) NothingOpen() else RouteContent(shown, model, list)
                }
            }
        }
    } else {
        // One screen fades out as the next fades in. Each route is a screen of its own: what was
        // shown or scrolled in one entry or form is not carried to the next.
        AnimatedContent(
            targetState = route,
            transitionSpec = { routeChange(still) },
            label = "route",
        ) { shown -> RouteContent(shown, model, list) }
    }

    NoticeHost(
        notices.shown,
        Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .sidesPadding()
            .padding(horizontal = Metrics.Space.GUTTER.dp),
    )
    }
    }

    ConnectedPhone(model.pairing)

    // Last, so it is drawn over whichever screen the request found the owner on — and outside
    // the notice host, so that nothing can be drawn over the approval itself.
    ApprovalSheet(model.pairing)
}

/** Whether a route is about the vault's entries, and so shares a wide window with the list. */
private val Route.isPaned: Boolean
    get() = this == Route.Vault || this is Route.Entry || this is Route.Editor

/** One route's screen, wherever it is drawn: the whole window, or the pane beside the list. */
@Composable
private fun RouteContent(route: Route, model: AppModel, list: LazyListState) {
    when (route) {
        Route.Vault -> VaultShell(
            model.itemsModel,
            list,
            shellActions(model),
            desktopSlot(model.pairing) { model.open(Route.Desktop) },
        )

        is Route.Entry -> {
            val item = model.itemsModel.item(route.id)
            if (item == null) {
                // The entry was deleted, here or by an import. Nothing to show, so the stack
                // unwinds — in an effect, because composition must not have side effects, and
                // only while this really is where the owner is: a screen on its way out is
                // still composed for the length of the fade, and would otherwise pop the stack
                // a second time on its way off the screen.
                LaunchedEffect(route.id) { if (model.route == route) model.back() }
            } else {
                ItemDetailScreen(
                    model = model.itemsModel,
                    item = item,
                    onEdit = { model.open(Route.Editor(item.id.value)) },
                    onOpen = { model.open(Route.Entry(it.id.value)) },
                    onBack = { model.back() },
                    onAddCard = { model.open(Route.Editor(null, ItemCategory.CARD, item.id.value)) },
                )
            }
        }

        is Route.Editor -> AddEditItemScreen(
            model = model.itemsModel,
            existing = route.id?.let(model.itemsModel::item),
            onDone = { model.back() },
            startAs = route.startAs,
            forBank = route.forBank,
            title = route.title,
        )

        Route.Settings -> SettingsScreen(model.settingsModel) { model.back() }

        Route.Generator -> GeneratorScreen(
            onBack = { model.back() },
            clearAfterSeconds = model.clipboard.clearAfterSeconds,
            onCopy = { model.clipboard.copy(it, sensitive = true) },
        )

        Route.About -> AboutScreen(onBack = { model.back() })

        Route.Desktop -> PairingScreen(model.pairing) { model.back() }
    }
}

/** The pane beside the list before an entry is chosen: where it will appear, said once. */
@Composable
internal fun NothingOpen() {
    Box(Modifier.fillMaxSize().statusBarsPadding().sidesPadding(), contentAlignment = Alignment.Center) {
        PanelEmptyState(
            glyph = Glyphs.SHIELD,
            title = "No entry selected",
            body = "Choose an entry from the list to see it here.",
        )
    }
}

/** Where the list's drawer and bottom actions lead. */
private fun shellActions(model: AppModel) = ShellActions(
    onEntry = { model.open(Route.Entry(it.id.value)) },
    onAdd = { model.open(Route.Editor(null, title = it)) },
    onGenerator = { model.open(Route.Generator) },
    onSettings = { model.open(Route.Settings) },
    onAbout = { model.open(Route.About) },
    onLock = model::lockByOwner,
    onDesktop = {
        model.pairing.open()
        model.open(Route.Desktop)
    },
)

/** The desktop link's banner on the list, drawn from the pairing feature's own state. */
internal fun desktopSlot(pairing: PairingModel, onOpen: () -> Unit) = DesktopSlot(
    live = pairing.isLive,
    connected = pairing.isConnected,
    banner = {
        DesktopBanner(
            sending = pairing.sendsWithoutAsking,
            reconnecting = !pairing.isConnected,
            sent = pairing.sent,
            onOpen = onOpen,
        )
    },
)
