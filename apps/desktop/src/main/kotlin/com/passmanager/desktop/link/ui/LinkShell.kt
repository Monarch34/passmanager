package com.passmanager.desktop.link.ui

import androidx.compose.runtime.Composable
import com.passmanager.desktop.link.LinkSessionModel

/** Maps the session model's screen to the pane that shows it. */
@Composable
fun LinkShell(model: LinkSessionModel) {
    when (val screen = model.screen) {
        LinkSessionModel.Screen.NoNetwork -> NoNetworkPane(onRetry = model::start)
        is LinkSessionModel.Screen.Pair -> PairPane(screen.qrText, model.name, screen.address, screen.port, model.status)
        is LinkSessionModel.Screen.EnterCode -> EnterCodePane(model.status, onSubmit = model::enterCode, onCancel = model::stop)
        is LinkSessionModel.Screen.ConfirmSas -> ConfirmSasPane(screen.sas, onMismatch = model::stop)
        LinkSessionModel.Screen.Browsing -> AgentBrowser(
            AgentSession(
                model.items.takeIf { model.listed },
                model.status?.let { AgentNotice(it, model.refused) },
                model.awaiting,
                model.wholeEntries,
                model.fetched,
            ),
            AgentActions(model::copyPassword, model::showAll, model::open, model::copy, model::refresh, model::dismissStatus),
            brands = model.brands::of,
        )
        is LinkSessionModel.Screen.Suspended -> SuspendedPane(screen.endsAt)
        is LinkSessionModel.Screen.Ended -> EndedPane(screen.reason, screen.lockedBy, onPairAgain = model::start)
    }
}
