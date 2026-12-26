package com.passmanager.ui.screens

import androidx.compose.runtime.Composable
import com.passmanager.app.AppModel
import com.passmanager.app.Root
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.WideWindows
import com.passmanager.ui.SemanticsAudit
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The application as a whole, in windows wider than a phone held upright.
 *
 * Drawn from [Root] rather than screen by screen, because what changes with the width is how
 * the screens are put together: past a certain width the list stays on the left and the entry
 * opens beside it. A picture of one screen would not show that.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class WideWindowRenderTest {

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private fun openVault(): Pair<AppModel, VaultItem> {
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val github = item(
            ItemPayload.Login(
                "GitHub",
                username = "ayse",
                address = "https://github.com",
                password = SecretText.of("hunter2"),
            ),
        )
        model.save(github)
        model.save(item(ItemPayload.Card(
            "Personal Visa",
            cardholderName = "AYSE YILMAZ",
            cardNumber = SecretText.of("4111111111111111"),
            cardExpiry = "0428",
            colour = 1,
        )))
        model.save(item(ItemPayload.Bank("Demo Bank", bankName = "Demo", password = SecretText.of("1234-abcd"))))
        model.save(item(ItemPayload.Note("Wi-Fi", notes = SecretText.of("the router password"))))
        model.save(
            item(ItemPayload.Login("Spotify", username = "ayse@example.com", password = SecretText.of("hunter3"))),
        )
        return model to github
    }

    /** Drawn in every wide window, and read in each as a screen reader reads it: the layouts differ. */
    private fun drawAndAudit(name: String, content: @Composable () -> Unit) {
        ScreenRenderer.drawEverywhere(name, phones = WideWindows, content = content)
        for (window in WideWindows) SemanticsAudit.assertAccessible("$name-${window.name}", window, content)
    }

    @Test
    fun `R-ACCESS-01 the vault in every wide window has a name and a role on every control`() {
        val (model, github) = openVault()
        drawAndAudit("wide-vault") { Root(model) }

        model.open(Route.Entry(github.id.value))
        drawAndAudit("wide-entry") { Root(model) }

        model.open(Route.Editor(null))
        drawAndAudit("wide-editor") { Root(model) }
    }

    @Test
    fun `R-ACCESS-01 the screens that take the whole window have a name and a role on every control`() {
        val (model, _) = openVault()
        model.open(Route.Settings)
        drawAndAudit("wide-settings") { Root(model) }

        model.back()
        model.open(Route.Generator)
        drawAndAudit("wide-generator") { Root(model) }

        model.lockByOwner()
        drawAndAudit("wide-locked") { Root(model) }
    }
}
