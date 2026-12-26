package com.passmanager.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.draws
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a new login fills in by itself, or with one tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorLoginOffersTest {

    @get:Rule
    val rule = createComposeRule()

    private fun newLogin(vararg usernames: String): AppHost {
        val app = AppHost(rule).apply { launch() }
        app.model.create("correct horse battery staple")
        usernames.forEachIndexed { i, name ->
            app.model.save(
                VaultItem(
                    ItemId.random(),
                    createdAt = 1,
                    updatedAt = 1,
                    payload = ItemPayload.Login("Site $i", username = name, password = SecretText.of("hunter2")),
                ),
            )
        }
        app.model.open(Route.Editor(id = null))
        rule.waitForIdle()
        return app
    }

    private fun address(value: String) {
        rule.onNode(textFieldNamed("Address")).performScrollTo().performTextReplacement(value)
        rule.waitForIdle()
    }

    private fun shows(field: String, text: String) = rule.onNode(textFieldNamed(field)).assert(draws(text))

    @Test
    fun `R-FLOW-22 the three usernames used most are offered under an empty field, and one tap fills it`() {
        newLogin("b@x.tr", "a@x.tr", "a@x.tr", "c@x.tr", "c@x.tr", "b@x.tr", "a@x.tr", "seldom", "")
        rule.onNode(buttonNamed("seldom")).assertDoesNotExist()
        rule.onNode(buttonNamed("b@x.tr")).assertExists()

        rule.onNode(buttonNamed("a@x.tr")).performScrollTo().performClick()

        shows("Username", "a@x.tr")
        rule.onNode(buttonNamed("b@x.tr")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-23 an empty password is filled with a strong one that can be read`() {
        val app = newLogin()
        app.edit.title("GitHub")

        rule.onNode(buttonNamed("Use a strong password")).performScrollTo().performClick()
        val shown = rule.onNode(textFieldNamed("Password")).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        app.edit.save()

        assertEquals(PasswordRecipe().length, shown.length)
        assertEquals(shown, (app.model.items.single().payload as ItemPayload.Login).password.reveal { it })
    }

    @Test
    fun `R-FLOW-24 an empty title follows the address, and a typed one stays`() {
        val app = newLogin()
        address("ornek.com.tr/giris")
        shows("Title", "ornek.com.tr")
        address("https://github.com/login")
        shows("Title", "GitHub")

        app.edit.title("İş hesabı")
        address("netflix.com")

        shows("Title", "İş hesabı")
    }
}
