package com.passmanager.desktop.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.passmanager.design.BrandQuery
import com.passmanager.desktop.app.AppMode
import com.passmanager.desktop.app.AppShell
import com.passmanager.desktop.app.ShellState
import com.passmanager.desktop.app.Standing
import com.passmanager.desktop.app.TopBar
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.link.Asked
import com.passmanager.desktop.link.Fetched
import com.passmanager.desktop.link.LinkSessionModel
import com.passmanager.desktop.link.ui.AgentActions
import com.passmanager.desktop.link.ui.AgentBrowser
import com.passmanager.desktop.link.ui.AgentNotice
import com.passmanager.desktop.link.ui.AgentSession
import com.passmanager.desktop.link.ui.ConfirmSasPane
import com.passmanager.desktop.link.ui.EndedPane
import com.passmanager.desktop.link.ui.EnterCodePane
import com.passmanager.desktop.link.ui.NoNetworkPane
import com.passmanager.desktop.link.ui.PairPane
import com.passmanager.desktop.link.ui.SuspendedPane
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.safe.SafeRoute
import com.passmanager.desktop.safe.SafeSettingsSection
import com.passmanager.desktop.safe.SafeShell
import com.passmanager.desktop.safe.settings.CostlyImportSheet
import com.passmanager.desktop.safe.settings.PassphraseSheet
import com.passmanager.desktop.safe.unlock.CreateVaultScreen
import com.passmanager.desktop.safe.unlock.LockScreen
import com.passmanager.desktop.settings.AppSettings
import com.passmanager.desktop.settings.SettingsPane
import com.passmanager.desktop.ui.components.BrandMarks
import com.passmanager.desktop.ui.components.ConfirmSheet
import com.passmanager.desktop.ui.components.DrawnPasswordWell
import com.passmanager.desktop.ui.components.GeneratorSheet
import com.passmanager.desktop.ui.components.SheetHost
import com.passmanager.desktop.ui.theme.PassManagerDesktopTheme
import com.passmanager.domain.item.SecretText
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import java.io.File
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skiko.MainUIDispatcher

/** A window size the renderer draws at, in logical pixels, and the density it draws with. */
class Viewport(val name: String, val width: Int, val height: Int, val density: Float)

/** A wide window and a narrow one at the 1.5x scaling a modern laptop uses, and the one the app opens with. */
val Viewports = listOf(
    Viewport("wide", 1200, 760, 1.5f),
    Viewport("default", DesktopPreferences.DefaultWindowWidth, DesktopPreferences.DefaultWindowHeight, 1f),
    Viewport("narrow", 480, 760, 1.5f),
)

/** One state of the application worth looking at, drawn from plain values. */
class Scenario(
    val name: String,
    /** What is clicked before the picture is taken, in order. */
    val click: List<String> = emptyList(),
    val content: @Composable () -> Unit,
)

private val agentItems = listOf(
    Item("id-5", "Demo Bank", "", "", "bank"),
    Item("id-4", "Electricity", "10203040", "", "login"),
    Item("id-1", "GitHub", "ayse", "https://github.com", "login"),
    Item("id-7", "ID card", "", "", "identity", hasPassword = false),
    Item("id-2", "Netflix", "ayse.yilmaz@example.com", "https://netflix.com", "login"),
    Item("id-8", "Personal Visa", "", "", "card", hasPassword = false),
    Item("id-9", "Server recovery codes", "", "", "note", hasPassword = false),
    Item("id-3", "Wi-Fi", "", "", "login"),
    Item("id-6", "Wikipedia", "ayse.y", "https://wikipedia.org", "login"),
)

/** The logos the agent's list wears, matched at once from the bundle on the classpath. */
private val agentBrands = BrandMarks(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined).apply {
    present(agentItems.map { it.id to BrandQuery(it.url, it.title) })
}

private const val PreviewQr =
    """{"v":2,"ips":["192.168.1.20"],"port":48792,"spk":"BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc","name":"home-pc","exp":1800000240}"""

@Composable
private fun agentList(session: AgentSession = AgentSession(agentItems)) =
    AgentBrowser(session, AgentActions({}, {}, {}, { _, _, _ -> }, {}, {}), brands = agentBrands::of)

/** The agent after the owner clicked the entry called [open]. */
private fun agentPage(name: String, open: String, session: AgentSession) =
    Scenario("link-entry-$name", click = listOf(open)) { agentList(session) }

private fun fetched(id: String, vararg values: Pair<EntryField, String>, previousPasswords: Int = 0, attachments: Int = 0) =
    Fetched(id, EntryFields(values.map { (field, text) -> EntryFields.Value(field, SecretText.of(text)) }, previousPasswords, attachments))

fun scenarios(): List<Scenario> {
    val settings = AppSettings(DesktopPreferences.inMemory())
    // Remembered, so a recomposition draws the same vault rather than a fresh one.
    fun safe(prepare: (SafeModel) -> Unit): @Composable () -> Unit = {
        SafeShell(remember { Fixtures.openVault().also(prepare) })
    }
    // The whole window with the local safe in it, or the settings over it.
    fun window(settingsOpen: Boolean = false, prepare: (SafeModel) -> Unit): @Composable () -> Unit = {
        val link = remember {
            LinkSessionModel(Fixtures.clipboard(), { LinkSettings() }, addresses = { emptyList() }, main = Dispatchers.Unconfined)
        }
        AppShell(
            link,
            remember { Fixtures.openVault().also(prepare) },
            remember { AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true } },
            Fixtures.About,
            onLock = {},
            remember { ShellState(AppMode.Safe).also { it.settingsOpen = settingsOpen } },
        )
    }
    return listOf(
        // The agent, every screen.
        Scenario("link-no-network") { NoNetworkPane(onRetry = {}) },
        Scenario("link-pair") { PairPane(PreviewQr, "home-pc", "192.168.1.20", 48792) },
        Scenario("link-code") { EnterCodePane(status = "That wasn't the code. 2 tries left.", onSubmit = {}, onCancel = {}) },
        Scenario("link-sas") { ConfirmSasPane("27 49 13", onMismatch = {}) },
        Scenario("link-browser") { agentList() },
        Scenario("link-browser-listing") { agentList(AgentSession(null)) },
        Scenario("link-browser-waiting") { agentList(AgentSession(agentItems, awaiting = Asked("id-1", whole = false))) },
        Scenario("link-browser-copied") {
            agentList(AgentSession(agentItems, AgentNotice("Password copied. Paste it within 30 seconds.", refused = false)))
        },
        Scenario("link-browser-denied") { agentList(AgentSession(agentItems, AgentNotice("Denied on the phone.", refused = true))) },
        Scenario("link-browser-empty") { agentList(AgentSession(emptyList())) },
        agentPage("known", "GitHub", AgentSession(agentItems)),
        agentPage("waiting", "GitHub", AgentSession(agentItems, awaiting = Asked("id-1", whole = true))),
        agentPage("password-waiting", "GitHub", AgentSession(agentItems, awaiting = Asked("id-1", whole = false))),
        agentPage("nothing-known", "Personal Visa", AgentSession(agentItems)),
        agentPage("old-phone", "GitHub", AgentSession(agentItems.filter { it.hasPassword }, wholeEntries = false)),
        agentPage(
            "login", "GitHub",
            AgentSession(
                agentItems,
                fetched = fetched(
                    "id-1", EntryField.Username to "ayse", EntryField.Password to "T)~[Wi/pIiAmvY%4w3vM",
                    EntryField.Address to "https://github.com", EntryField.Notes to "Kurtarma kodları",
                ),
            ),
        ),
        agentPage(
            "bank", "Demo Bank",
            AgentSession(
                agentItems,
                fetched = fetched(
                    "id-5", EntryField.BankName to "Demo Bank A.Ş.", EntryField.AccountNumber to "TR000000",
                    EntryField.Password to "demo", previousPasswords = 2, attachments = 2,
                ),
            ),
        ),
        Scenario("link-entry-card", click = listOf("Personal Visa", "Show the number")) {
            agentList(
                AgentSession(
                    agentItems,
                    fetched = fetched(
                        "id-8", EntryField.CardNumber to "4111111111111111", EntryField.CardExpiry to "1229", EntryField.CardCode to "123",
                        EntryField.Cardholder to "AYSE YILMAZ", EntryField.UsedWith to "Netflix, Spotify",
                    ),
                ),
            )
        },
        Scenario("link-suspended") { SuspendedPane(TimeSource.Monotonic.markNow() + 47.seconds) },
        Scenario("link-ended") { EndedPane(DesktopLink.EndReason.Idle, lockedBy = null, onPairAgain = {}) },
        Scenario("link-ended-minimised") { EndedPane(DesktopLink.EndReason.Closed, LinkSessionModel.LockCause.Minimised, onPairAgain = {}) },
        // The top row, over the list it names.
        Scenario("shell-agent") {
            Column {
                TopBar(remember { ShellState() }, safeAvailable = true, standing = Standing("Pixel 9", "Check number 54 41 61"), onLock = {})
                agentList()
            }
        },
        // The optional local safe.
        Scenario("safe-create") { CreateVaultScreen(remember { Fixtures.openVault().also { it.unlocking.startOver() } }.unlocking) },
        Scenario("safe-locked") { LockScreen(remember { Fixtures.openVault().also { it.lock() } }.unlocking) },
        Scenario("sheet-forgotten", click = listOf("Forgot your passphrase?")) {
            LockScreen(remember { Fixtures.openVault().also { it.lock() } }.unlocking)
        },
        Scenario("safe-locked-older-copy") { LockScreen(remember { Fixtures.olderCopy() }.unlocking) },
        Scenario("safe-list", content = safe {}),
        Scenario("safe-detail-login", content = safe { vault -> vault.navigation.open(vault.idOf("GitHub")) }),
        Scenario("safe-detail-bank", content = safe { vault -> vault.navigation.open(vault.idOf("Demo Bank")) }),
        Scenario("safe-edit-new", content = safe { it.navigation.route = SafeRoute.Edit(null) }),
        Scenario(
            "safe-edit-bank",
            content = safe { vault -> vault.navigation.route = SafeRoute.Edit(vault.entries.item(vault.idOf("Demo Bank"))) },
        ),
        Scenario("safe-empty", content = safe { vault -> vault.entries.items.map { it.id }.forEach(vault.entries::delete) }),
        Scenario("safe-detail-card", content = safe { vault -> vault.navigation.open(vault.idOf("Personal Visa")) }),
        Scenario("safe-search-nothing", content = safe { vault -> vault.entries.query = "zzz" }),
        Scenario("shell-safe", content = window { vault -> vault.navigation.open(vault.idOf("GitHub")) }),
        Scenario("shell-settings", content = window(settingsOpen = true) {}),
        Scenario("shell-notice", content = window { it.outcome.tell("Exported to /home/ayse/Belgeler/PassManager.pmvault.") }),
        Scenario(
            "shell-failure",
            content = window {
                it.outcome.refuse("This entry couldn't be saved. Check that the disk has free space, then try again.")
            },
        ),
        // The questions, each over the pane that asks it.
        Scenario("sheet-generator") {
            safe { it.navigation.route = SafeRoute.Edit(null) }()
            GeneratorSheet(onCancel = {}, onUse = {})
        },
        // The generator's well at fixed lengths, as wide as the generator sheet makes it. The
        // generator draws a new password every time; this is where a wrap is seen the same way twice.
        Scenario("drawn-passwords") {
            Column(
                Modifier.padding(24.dp).widthIn(max = 432.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (drawn in DrawnSamples) {
                    Text(
                        "${drawn.length} characters",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DrawnPasswordWell(drawn, bits = (drawn.length * 6.5).roundToInt(), onRedraw = {})
                }
            }
        },
        Scenario(
            "sheet-discard",
            content = safe { it.navigation.route = SafeRoute.Edit(null).also { editor -> editor.leaving = {} } },
        ),
        Scenario("sheet-delete") {
            safe { vault -> vault.navigation.open(vault.idOf("GitHub")) }()
            ConfirmSheet(
                title = "Delete “GitHub”?",
                body = "The entry and its attachments are removed from this safe.\nThis can't be undone.",
                confirm = "Delete",
                onConfirm = {},
                onCancel = {},
                destructive = true,
            )
        },
        Scenario("sheet-passphrase") {
            val enabled = remember { AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true } }
            val vault = remember { Fixtures.openVault() }
            SettingsPane(enabled, Fixtures.About, onBack = {}) { SafeSettingsSection(vault) }
            PassphraseSheet(
                title = "Protect the export",
                body = "Choose a passphrase for this file. You'll need it to restore the backup, and it " +
                    "can't be recovered.",
                confirm = "Export",
                onCancel = {},
                onSubmit = { _, _ -> },
            )
        },
        Scenario("sheet-passphrase-wrong") {
            val enabled = remember { AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true } }
            val vault = remember { Fixtures.openVault() }
            SettingsPane(enabled, Fixtures.About, onBack = {}) { SafeSettingsSection(vault) }
            PassphraseSheet(
                title = "Open backup file",
                body = "Enter the passphrase for PassManager.pmvault.",
                confirm = "Open",
                repeated = false,
                problem = "That passphrase doesn't open this file.",
                onCancel = {},
                onSubmit = { _, _ -> },
            )
        },
        // Settings, with and without the safe switched on.
        Scenario("settings") {
            SettingsPane(settings, Fixtures.About, onBack = {}) {}
        },
        Scenario("settings-safe") {
            val enabled = remember { AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true } }
            val vault = remember { Fixtures.openVault() }
            SettingsPane(enabled, Fixtures.About, onBack = {}) { SafeSettingsSection(vault) }
        },
        Scenario("sheet-import-costly") {
            SettingsPane(settings, Fixtures.About, onBack = {}) {}
            CostlyImportSheet(memoryMib = 256, passes = 16, onCancel = {}, onOpen = {})
        },
    )
}

/**
 * Renders every screen of the desktop, both themes, both window widths, to PNGs — without a
 * window, a display, a phone, a passphrase typed or a vault on disk.
 *
 * Every pane is drawn from plain values through the same composables the window uses, so
 * nothing can be shown here that the application does not show. Run with `renderUiPreviews`.
 */
fun main(args: Array<String>) {
    val outDir = File(args.firstOrNull() ?: "build/ui-previews")
    outDir.mkdirs()

    for (dark in listOf(true, false)) {
        for (viewport in Viewports) {
            for (scenario in scenarios()) {
                val name = "${scenario.name}-${viewport.name}-${if (dark) "dark" else "light"}"
                val image = renderScenario(scenario, viewport, dark)
                val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encode failed for $name")
                File(outDir, "$name.png").writeBytes(png.bytes)
            }
        }
    }
    println("previews written to ${outDir.absolutePath}")
}

/** Draws one scenario into an off-screen image. Shared with the screen tests. */
fun renderScenario(scenario: Scenario, viewport: Viewport, dark: Boolean): Image =
    renderComposable(viewport, dark, scenario.click) { scenario.content() }

@OptIn(ExperimentalComposeUiApi::class)
fun renderComposable(viewport: Viewport, dark: Boolean, click: List<String> = emptyList(), content: @Composable () -> Unit): Image = onUi {
    ImageComposeScene(
        width = (viewport.width * viewport.density).toInt(),
        height = (viewport.height * viewport.density).toInt(),
        density = Density(viewport.density),
        coroutineContext = MainUIDispatcher,
    ).use { scene ->
        scene.setContent {
            PassManagerDesktopTheme(dark) {
                // The same background Surface Main.kt paints. Without it the scene renders on
                // the harness default white and a dark preview lies about the backdrop.
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SheetHost { content() }
                }
            }
        }
        // Twice: a sheet is handed to the window's host after the first composition, and a
        // focus move into it happens after the first frame. The second frame is what a person sees.
        var now = 1_000_000_000L
        fun draw() = scene.render(now).also { now += 1_000_000_000L }
        draw()
        for (name in click) {
            draw()
            scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
                .first { SemanticsActions.OnClick in it.config && it.isCalled(name) }
                .config[SemanticsActions.OnClick].action?.invoke()
            draw()
        }
        draw()
    }
}

// Written with "!" and "-" where the text layout would rather break a line, and runs without
// any, so that a line cut by the layout instead of by count shows up here.
private val DrawnSamples = listOf(
    "T)~[Wi/pIiAmvY%4w3vM",
    "/e^]x<*!qqU-!7CsUlHXa9#kLm2Qw",
    "A]f~n^XX+kMct_CZo(+rc2x8MuwGvP3&hJ!e-Lq7^Wz@9dK",
    "q8%Lr!-Vx2{Mb^Tn7&Hc(Wd*3Js_Ke9]Pf+Ya4~Gu1>Nz6<Ro@Ql5|Si0=Vm!-Xt",
)

/** The id of the fixture entry with this title, as the navigation state takes it. */
fun SafeModel.idOf(title: String): String = entries.items.first { it.payload.title == title }.id.value
