package com.passmanager.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.passmanager.design.CardFaces
import com.passmanager.items.BrandMarks
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** The drawn card on its own; what a page does with it is `EntryScreenTest`'s. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VirtualCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val look = CardLook(Color.Black, emblem = null, network = "VISA", networkMark = null)

    /** Turns the card over and looks at it two frames later: long before a turn that is drawn is done. */
    private fun turnedAtOnce(animationsOff: Boolean) = rule.run {
        var back by mutableStateOf(false)
        val print = CardPrint("Bonus", List(4) { "••••" }, "12/29", "", "•••", codeOnFront = false)
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides animationsOff) {
                PassManagerTheme { VirtualCard(look, print, back, onTurn = {}) }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        runOnUiThread { back = true }
        waitForIdle()
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNode(hasText("Security code (CVC)"), useUnmergedTree = true)
    }

    @Test
    fun `R-CARD-04 the back is there at once when animations are off`() {
        turnedAtOnce(animationsOff = true).assertExists()
    }

    @Test
    fun `R-CARD-04 the card turns to its back when animations are on`() {
        turnedAtOnce(animationsOff = false).assertDoesNotExist()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNode(hasText("Security code (CVC)"), useUnmergedTree = true).assertExists()
    }

    private fun printed(vararg number: String, direction: LayoutDirection = LayoutDirection.Ltr) = rule.setContent {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            PassManagerTheme { VirtualCard(look, CardPrint("Bonus", number.toList(), "", "", "", codeOnFront = false), back = false, onTurn = null) }
        }
    }

    @Test
    fun `R-CARD-04 the number runs left to right in a right-to-left language too`() {
        val number = arrayOf("4111", "2222", "3333", "4444")
        printed(*number, direction = LayoutDirection.Rtl)
        val across = number.map { rule.onNode(hasText(it), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x }
        assertEquals(across.sorted(), across)
    }

    @Test
    fun `R-CARD-04 a closed card says its last four digits when its last group is shorter`() {
        printed("6•••", "••••", "••••", "•••4", "567")
        rule.onNode(hasContentDescription("Card number ending in 4567"), useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun `R-CARD-08 the small card's number stays on one line at every width the form gives it`() {
        val print = CardPrint("Bonus", List(4) { "4111" }, "12/29", "", "", codeOnFront = false)
        var width by mutableStateOf(132)
        rule.setContent { PassManagerTheme { SmallVirtualCard(look, print, back = false, width = width.dp) } }
        for (each in 132..152) {
            rule.runOnUiThread { width = each }
            rule.waitForIdle()
            val lines = rule.onAllNodes(hasText("4111"), useUnmergedTree = true).fetchSemanticsNodes().map { it.positionInRoot.y }
            assertEquals(4, lines.size)
            assertEquals(1, lines.distinct().size, "the number is on two lines when the card is $each dp wide")
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun `R-CARD-11 a Mastercard's mark is in its own colours on the card and in the list`() {
        val brands = BrandMarks { "" }.apply { show(match(emptyList())) }
        val look = brands.look(colour = 1, digits = "5555555555554444", bank = null)
        var small by mutableStateOf(false)
        rule.setContent {
            PassManagerTheme {
                if (small) CardTile(look)
                else VirtualCard(look, CardPrint("", emptyList(), "", "", "", codeOnFront = false), back = false, onTurn = null)
            }
        }
        for (each in listOf(false, true)) {
            rule.runOnUiThread { small = each }
            rule.waitForIdle()
            val pixels = rule.onRoot().captureToImage().toPixelMap()
            val drawn = (0 until pixels.width).flatMapTo(HashSet()) { x -> (0 until pixels.height).map { y -> pixels[x, y] } }
            for (part in listOf(CardFaces.MASTERCARD_RED, CardFaces.MASTERCARD_YELLOW, CardFaces.MASTERCARD_BOTH, CardFaces.ON_FACE)) {
                assertContains(drawn, Color(part), "in the list: $each")
            }
        }
    }
}
