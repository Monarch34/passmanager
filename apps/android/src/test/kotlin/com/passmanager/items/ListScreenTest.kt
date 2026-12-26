package com.passmanager.items

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.passmanager.app.AppModel
import com.passmanager.app.Root
import com.passmanager.app.create
import com.passmanager.app.query
import com.passmanager.app.save
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.CategoryOrder
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.ui.theme.label
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The list as a hand uses it: Back, the search that stays in reach, and a password copied from its row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun entry(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload)

    private fun listOf(vararg payloads: ItemPayload): AppHost {
        val app = AppHost(rule)
        app.model.create("correct horse battery staple")
        payloads.forEach { app.model.save(entry(it)) }
        app.launch()
        return app
    }

    private val github = ItemPayload.Login("GitHub", username = "ayse", password = SecretText.of("hunter2"))
    private val netflix = ItemPayload.Login("Netflix", password = SecretText.of("hunter3"))
    private val wifi = ItemPayload.Note("Home Wi-Fi", notes = SecretText.of("Router label, back side."))

    private fun pressBack() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `R-FLOW-16 Back empties the search when the list is searched`() {
        val app = listOf(github, netflix)
        app.list.search("net")
        app.list.showsNoItem("GitHub")

        pressBack()

        app.list.showsItem("GitHub")
        assertEquals("", app.model.query)
    }

    @Test
    fun `R-FLOW-16 Back shows every kind when the list is narrowed to one`() {
        val app = listOf(github, wifi)
        rule.onNode(buttonNamed("Note") and isSelectable()).performClick()
        app.list.showsNoItem("GitHub")

        pressBack()

        app.list.showsItem("GitHub")
    }

    @Test
    fun `R-FLOW-16 Back leaves the application when the whole list is shown`() {
        listOf(github)
        assertFalse(rule.runOnUiThread { rule.activity.onBackPressedDispatcher.hasEnabledCallbacks() })
    }

    @Test
    fun `R-FLOW-16 Back returns to the search when an entry was opened from it`() {
        val app = listOf(github, netflix)
        app.list.search("git")
        app.list.open("GitHub")

        pressBack()
        rule.waitForIdle()

        app.list.showsNoItem("Netflix")
    }

    @Test
    fun `R-SEARCH-02 the search field is in sight when the list is scrolled to its end`() {
        listOf(*Array(40) { ItemPayload.Login("Entry $it", password = SecretText.of("hunter2")) })

        rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Entry 0"))).performScrollToIndex(40)

        rule.onNode(textFieldNamed("Search the vault")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-25 the last row stands clear of the raised button when the phone has three navigation buttons`() {
        listOf(*Array(40) { ItemPayload.Login("Entry $it", password = SecretText.of("hunter2")) })
        val bar = Insets.of(0, 0, 0, with(rule.density) { 48.dp.roundToPx() })
        rule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                rule.activity.window.decorView,
                WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), bar).build(),
            )
        }
        rule.waitForIdle()

        rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Entry 0"))).performScrollToIndex(40)

        val row = rule.onNode(buttonNamed("Copy password for Entry 39")).getUnclippedBoundsInRoot()
        val button = rule.onNode(buttonNamed("Add an entry")).getUnclippedBoundsInRoot()
        assertTrue(row.bottom <= button.top, "the last row ends at ${row.bottom}, under the button at ${button.top}")
    }

    @Test
    fun `R-CLIPBOARD-05 a password copied from its row is marked secret`() {
        listOf(github, netflix)

        rule.onNode(buttonNamed("Copy password for Netflix")).performClick()

        val clip = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals("hunter3", clip.getItemAt(0).text)
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test
    fun `R-CLIPBOARD-05 a row has no copy button when its entry has no password`() {
        listOf(wifi, ItemPayload.Login("Old forum"))
        rule.onNode(hasText("Copy password", substring = true)).assertDoesNotExist()
        rule.onNode(buttonNamed("Copy password for Home Wi-Fi")).assertDoesNotExist()
        rule.onNode(buttonNamed("Copy password for Old forum")).assertDoesNotExist()
    }

    @Test
    fun `R-SEARCH-03 a search that finds nothing offers a new entry with its words as the title`() {
        val app = listOf(github)
        app.list.search(" Spotify ")

        rule.onNode(buttonNamed("Add “Spotify”")).performClick()
        rule.waitForIdle()

        rule.onNode(textFieldNamed("Title")).assert(hasText("Spotify"))
    }

    @Test
    fun `R-SEARCH-03 the button that offers the words is the only way to add there`() {
        val app = listOf(github)
        app.list.search("Spotify")
        rule.waitForIdle()

        rule.onNode(buttonNamed("Add an entry")).assertDoesNotExist()
    }

    @Test
    fun `R-SEARCH-03 a new entry is offered only when the search for its words has ended`() {
        val worker = HeldWorker()
        val application = RuntimeEnvironment.getApplication()
        resetAppStorage(application)
        val floorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
        val model = AppModel(application, worker, createCost = floorCost)
        model.create("correct horse battery staple")
        worker.runAll()
        model.save(entry(github))
        worker.runAll()
        rule.setContent { PassManagerTheme { Root(model) } }
        model.query = "Spotify"
        worker.runAll()
        rule.onNode(buttonNamed("Add “Spotify”")).assertIsDisplayed()

        model.query = "git"

        rule.onNode(buttonNamed("Add “git”")).assertDoesNotExist()
        // What the search before it came to stands until then, or the page would flicker at every key.
        rule.onNode(buttonNamed("Add “Spotify”")).assertIsDisplayed()
        rule.onNode(buttonNamed("Add an entry")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-37 the chosen kind is whole on the screen when the edge had cut it`() {
        listOf(github)
        val last = rule.onNode(buttonNamed(CategoryOrder.last().label) and isSelectable())
        last.performScrollTo()

        last.performClick()
        rule.waitForIdle()

        val chip = last.getUnclippedBoundsInRoot()
        val edge = rule.onRoot().getUnclippedBoundsInRoot().right - Metrics.Space.GUTTER.dp
        assertTrue(chip.right <= edge + 1.dp, "the chip ends at ${chip.right}, past $edge")
    }
}
