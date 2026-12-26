package com.passmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.domain.item.ItemCategory
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.SemanticsAudit
import com.passmanager.ui.components.CardField
import com.passmanager.ui.components.CardFieldDivider
import com.passmanager.ui.components.CategoryChip
import com.passmanager.ui.components.CategoryTile
import com.passmanager.ui.components.DrawnPasswordWell
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.GlyphTile
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelField
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.PasswordField
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.QuietButton
import com.passmanager.ui.components.SearchPill
import com.passmanager.ui.components.SecondaryButton
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.SectionHeader
import com.passmanager.ui.components.SheetCancel
import com.passmanager.ui.components.SheetConfirm
import com.passmanager.ui.components.TileRowInset
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt
import kotlin.test.Test

/** Every shared component in every state side by side, so that the states can be compared. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ComponentSheetRenderTest {

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }

    @Composable
    private fun Label(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    @Test
    fun `R-ACCESS-01 every input in every state has a name and a role`() {
        ScreenRenderer.drawEverywhere("sheet-inputs") { Inputs() }
        SemanticsAudit.assertAccessible("sheet-inputs") { Inputs() }
    }

    @Composable
    private fun Inputs() {
        Page {
            Label("Field · empty, filled, focused")
            PanelField("Title", "", {})
            PanelField("Username", "ada@example.com", {})
            val focus = remember { FocusRequester() }
            PanelField("Website", "github.com", {}, Modifier.focusRequester(focus))
            LaunchedEffect(Unit) { focus.requestFocus() }
            Label("Field · with a hint, with an error")
            PanelField(
                "Passphrase",
                "correct horse battery",
                {},
                secret = true,
                supporting = "At least 15 characters.",
            )
            PanelField(
                "Confirm passphrase",
                "correct horse",
                {},
                secret = true,
                supporting = "The passphrases don't match.",
                error = true,
            )
            Label("Card field · empty, filled, with a hint, several lines")
            PanelCard {
                CardField(Glyphs.LABEL, "Title", "", {})
                CardFieldDivider()
                CardField(Glyphs.PERSON, "Username", "ada@example.com", {})
                CardFieldDivider()
                CardField(
                    Glyphs.LOCK, "Security code (CVC)", "12", {},
                    secret = true,
                    supporting = "Security codes are 3 or 4 digits.",
                )
                CardFieldDivider()
                CardField(null, "Address", "", {}, singleLine = false)
            }
            Label("Password · with its strength")
            PanelCard { PasswordField("Password", "Tr0ub4dor&3-staple", {}, onGenerate = {}) }
            Label("Search · empty, typed")
            SearchPill("", {})
            SearchPill("git", {})
        }
    }

    @Test
    fun `R-ACCESS-01 every control in every state has a name and a role`() {
        ScreenRenderer.drawEverywhere("sheet-controls") { Controls() }
        ScreenRenderer.drawEverywhere("sheet-drawn") { DrawnPasswords() }
        SemanticsAudit.assertAccessible("sheet-controls") { Controls() }
        SemanticsAudit.assertAccessible("sheet-drawn") { DrawnPasswords() }
    }

    /** At fixed lengths, because the generator draws a new password every time. */
    @Composable
    private fun DrawnPasswords() {
        Page {
            for (drawn in DrawnSamples) {
                Label("${drawn.length} characters")
                DrawnPasswordWell(drawn, bits = (drawn.length * BitsPerCharacter).roundToInt(), onRedraw = {})
            }
        }
    }

    @Composable
    private fun Controls() {
        Page {
            Label("Buttons · primary, disabled, secondary, destructive, quiet")
            PrimaryButton("Unlock", {}, glyph = Glyphs.UNLOCK)
            PrimaryButton("Create vault", {}, enabled = false)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Export", {}, Modifier.weight(1f), glyph = Glyphs.EXPORT)
                SecondaryButton("Delete", {}, Modifier.weight(1f), destructive = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                QuietButton("Forgot your passphrase?", {})
                QuietButton("Add", {}, glyph = Glyphs.ADD)
            }
            Label("Sheet answers · plain, destructive")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetCancel({})
                SheetConfirm("Save", {})
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetCancel({})
                SheetConfirm("Delete", {}, destructive = true)
            }
            Label("Chips · selected, not")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryChip("All", selected = true) {}
                CategoryChip("Logins", selected = false) {}
                CategoryChip("Cards", selected = false) {}
            }
            Label("Rows in a card, a section, a footnote")
            SectionHeader("Security")
            PanelCard {
                PanelRow(onClick = {}) {
                    CategoryTile(ItemCategory.entries.first(), "GitHub")
                    Column(Modifier.weight(1f)) {
                        Text("GitHub", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "ada@example.com",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                PanelRowDivider(TileRowInset)
                PanelRow {
                    GlyphTile(Glyphs.FINGERPRINT, MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Biometric unlock", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = true, onCheckedChange = null)
                }
            }
            SectionFootnote("A footnote says what a section can't say in its rows.")
            Label("Failure")
            FailureLine("The backup could not be read. Check the passphrase and try again.", onDismiss = {})
        }
    }
}

// With "!" and "-", where the text layout would rather break a line, so that a cut by the layout shows.
private val DrawnSamples = listOf(
    "T)~[Wi/pIiAmvY%4w3vM",
    "/e^]x<*!qqU-!7CsUlHXa9#kLm2Qw",
    "A]f~n^XX+kMct_CZo(+rc2x8MuwGvP3&hJ!e-Lq7^Wz@9dK",
    "q8%Lr!-Vx2{Mb^Tn7&Hc(Wd*3Js_Ke9]Pf+Ya4~Gu1>Nz6<Ro@Ql5|Si0=Vm!-Xt",
)

private const val BitsPerCharacter = 6.5
