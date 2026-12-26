package com.passmanager.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// ADR-0002 Budgets ("List"): at most 15 rows composed on a 360x640 dp screen for a 1,000-entry vault.
private const val VaultSize = 1_000
private const val MaxComposedRows = 15
private const val TitlePadWidth = 4
private const val RowTitlePrefix = "Entry "
private const val TestPassphrase = "correct horse battery staple"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListBudgetTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `R-PERF-04 the list composes at most 15 rows when the vault holds 1,000 entries`() {
        val app = AppHost(rule)
        app.model.create(TestPassphrase)
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)

        for (index in 1..VaultSize) {
            val number = index.toString().padStart(TitlePadWidth, '0')
            app.model.save(
                VaultItem(
                    id = ItemId.random(),
                    createdAt = index.toLong(),
                    updatedAt = index.toLong(),
                    payload = ItemPayload.Login(
                        title = "$RowTitlePrefix$number",
                        username = "user-$number",
                        password = SecretText.of("test-pass-$number"),
                    ),
                ),
            )
        }

        app.launch()
        rule.waitForIdle()

        val rowMatcher = hasClickAction() and SemanticsMatcher("text starts with '$RowTitlePrefix'") { node ->
            node.config.getOrNull(SemanticsProperties.Text)
                ?.any { it.text.startsWith(RowTitlePrefix) } == true
        }
        val composedRows = rule.onAllNodes(rowMatcher).fetchSemanticsNodes().size

        assertTrue(
            composedRows >= 1,
            "Expected at least 1 composed entry row on the first frame, but found $composedRows",
        )
        assertTrue(
            composedRows <= MaxComposedRows,
            "Expected at most $MaxComposedRows composed entry rows for $VaultSize entries, but found $composedRows",
        )
    }
}
