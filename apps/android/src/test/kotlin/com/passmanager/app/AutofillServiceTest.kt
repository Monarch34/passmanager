package com.passmanager.app

import android.app.Activity
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Looper
import android.service.autofill.Dataset
import android.service.autofill.FillContext
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewStructure
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.Typed
import com.passmanager.data.AndroidVaultFileStore
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.SignedPackages
import java.lang.reflect.Proxy
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboIntentSender
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.xmlpull.v1.XmlPullParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Android is answered when a field takes focus, before the owner has unlocked anything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], shadows = [SignedPackages::class])
class AutofillServiceTest {

    private val application = RuntimeEnvironment.getApplication()
    private val service = Robolectric.buildService(PassManagerAutofillService::class.java).create().get()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private var username: AutofillId? = null
    private var password: AutofillId? = null

    init {
        SignedPackages.signers.clear()
        SignedPackages.signers[Chrome] = SignedPackages.ChromeRelease
    }

    /** A field as a browser reports one of a web page. */
    private class WebField(
        context: Context,
        private val type: String,
        private val focus: Boolean,
        private val maxLength: Int = -1,
        private val host: String = "example.com",
        private val hint: String? = null,
        private val typed: String? = null,
        /** 0 is what Chrome says of a box under the edge of the screen. */
        val tall: Int = FieldHeight,
    ) : View(context) {
        override fun onProvideAutofillStructure(structure: ViewStructure, flags: Int) {
            super.onProvideAutofillStructure(structure, flags)
            structure.setWebDomain("https://$host")
            val html = structure.newHtmlInfoBuilder("input")
                .addAttribute("type", type)
                .addAttribute("maxlength", "$maxLength")
                .build()
            structure.setHtmlInfo(html)
            structure.setFocused(focus)
            if (hint != null) structure.setAutofillHints(arrayOf(hint))
            // Only a save request carries one.
            if (typed != null) structure.setAutofillValue(AutofillValue.forText(typed))
        }
    }

    /** The service only asks whether a vault is there, so any bytes make one. */
    private fun vault() = AndroidVaultFileStore(application).write(byteArrayOf(1))

    /** The screen as Chrome would hand it over, holding [fields]. [request] counts up from page to page. */
    private fun screen(vararg fields: View, request: Int = 1): FillContext {
        val page = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fields.forEach {
            it.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            page.addView(it, FrameLayout.LayoutParams.MATCH_PARENT, if (it is WebField) it.tall else FieldHeight)
        }
        activity.setContentView(page)
        shadowOf(Looper.getMainLooper()).idle()
        // Android builds it for a service and gives nobody else a way to.
        val structure = AssistStructure::class.java
            .getDeclaredConstructor(Activity::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(activity, true, 0)
        ReflectionHelpers.setField(structure, "mActivityComponent", ComponentName(Chrome, "$Chrome.Main"))
        return ReflectionHelpers.callConstructor(
            FillContext::class.java,
            ClassParameter.from(Int::class.java, request),
            ClassParameter.from(AssistStructure::class.java, structure),
            ClassParameter.from(AutofillId::class.java, fields.first().autofillId),
        )
    }

    private fun loginScreen(): FillContext {
        val name = WebField(activity, "text", focus = true)
        val secret = WebField(activity, "password", focus = false, maxLength = 16)
        return screen(name, secret).also {
            username = name.autofillId
            password = secret.autofillId
        }
    }

    private fun answer(vararg contexts: FillContext): FillResponse? = service.fillResponse(contexts.toList())

    private fun FillResponse.row(): Dataset =
        ReflectionHelpers.callInstanceMethod<List<Dataset>>(this, "getDatasets").single()

    private fun Dataset.fieldIds(): List<AutofillId> = ReflectionHelpers.callInstanceMethod(this, "getFieldIds")

    private fun Dataset.unlockIntent(): PendingIntent =
        (ReflectionHelpers.callInstanceMethod<Any>(this, "getAuthentication") as RoboIntentSender).pendingIntent

    private fun rowForLogin(): Dataset {
        vault()
        return requireNotNull(answer(loginScreen())) { "no row" }.row()
    }

    @Test
    fun `R-AUTOFILL-01 the row carries no value for any field`() {
        val row = rowForLogin()

        assertEquals(listOf(username, password), row.fieldIds())
        val values = ReflectionHelpers.callInstanceMethod<List<AutofillValue?>>(row, "getFieldValues")
        assertEquals(listOf(null, null), values)
    }

    @Test
    fun `R-AUTOFILL-01 the row reads Fill with PassManager`() {
        val drawn = ReflectionHelpers.getField<RemoteViews>(rowForLogin(), "mPresentation")
            .apply(application, FrameLayout(application))

        assertEquals("Fill with PassManager", (drawn as TextView).text.toString())
    }

    @Test
    fun `R-AUTOFILL-17 the row comes when the password box is still under the edge of the screen`() {
        vault()
        val name = WebField(activity, "text", focus = true)
        val secret = WebField(activity, "password", focus = false, tall = 0)

        assertEquals(listOf(name.autofillId, secret.autofillId), assertNotNull(answer(screen(name, secret))).row().fieldIds())
    }

    @Test
    fun `R-AUTOFILL-16 the row can be read on a popup of any colour`() {
        val row = ReflectionHelpers.getField<RemoteViews>(rowForLogin(), "mPresentation")

        // The system's theme is the other one than the phone's, as on a Samsung.
        for ((night, popup) in listOf(
            Configuration.UI_MODE_NIGHT_YES to android.R.style.Theme_DeviceDefault_Light,
            Configuration.UI_MODE_NIGHT_NO to android.R.style.Theme_DeviceDefault,
        )) {
            val phone = Configuration(application.resources.configuration).apply { uiMode = night }
            val system = ContextThemeWrapper(application.createConfigurationContext(phone), popup)
            val drawn = row.apply(system, FrameLayout(system)) as TextView
            val ground = assertIs<ColorDrawable>(drawn.background).color

            assertEquals(255, Color.alpha(ground))
            assertTrue(ColorUtils.calculateContrast(drawn.currentTextColor, ground) >= 4.5, "night: $night")
        }
    }

    @Test
    fun `R-AUTOFILL-01 the row's intent holds only the host, the field ids, the kind and the limit`() {
        val intent = shadowOf(rowForLogin().unlockIntent()).savedIntent
        val extras = requireNotNull(intent.extras)

        assertEquals(ComponentName(application, AutofillActivity::class.java), intent.component)
        assertNull(intent.data)
        assertNull(intent.clipData)
        assertEquals(
            setOf(
                AutofillActivity.ExtraHost,
                AutofillActivity.ExtraUsername,
                AutofillActivity.ExtraPasswords,
                AutofillActivity.ExtraKind,
                AutofillActivity.ExtraLimit,
                AutofillActivity.ExtraToken,
            ),
            extras.keySet(),
        )
        assertNull(intent.getStringExtra(AutofillActivity.ExtraToken))
        assertEquals("example.com", intent.getStringExtra(AutofillActivity.ExtraHost))
        assertEquals("SignIn", intent.getStringExtra(AutofillActivity.ExtraKind))
        assertEquals(16, intent.getIntExtra(AutofillActivity.ExtraLimit, 0))
        assertEquals(username, intent.getParcelableExtra(AutofillActivity.ExtraUsername, AutofillId::class.java))
        assertEquals<List<AutofillId?>?>(
            listOf(password),
            intent.getParcelableArrayListExtra(AutofillActivity.ExtraPasswords, AutofillId::class.java),
        )
    }

    @Test
    fun `R-AUTOFILL-06 whoever sends the row's intent cannot change what it says about the form`() {
        vault()
        val secret = WebField(activity, "password", focus = true)
        val row = requireNotNull(answer(screen(secret))) { "no row" }.row()
        val filled = Intent(shadowOf(row.unlockIntent()).savedIntent)
        val other = View(activity).autofillId

        filled.fillIn(
            Intent()
                .putExtra(AutofillActivity.ExtraHost, "other.example")
                .putExtra(AutofillActivity.ExtraKind, "SignUp")
                .putParcelableArrayListExtra(AutofillActivity.ExtraPasswords, arrayListOf(other))
                .putExtra(AutofillActivity.ExtraUsername, other)
                .putExtra(AutofillActivity.ExtraLimit, 8)
                .putExtra(AutofillActivity.ExtraToken, "a token of the sender's")
                .putExtra(Added, true),
            0,
        )

        assertTrue(filled.getBooleanExtra(Added, false), "nothing was filled in")
        assertEquals("example.com", filled.getStringExtra(AutofillActivity.ExtraHost))
        assertEquals("SignIn", filled.getStringExtra(AutofillActivity.ExtraKind))
        assertEquals<List<AutofillId?>?>(
            listOf(secret.autofillId),
            filled.getParcelableArrayListExtra(AutofillActivity.ExtraPasswords, AutofillId::class.java),
        )
        assertNull(filled.getParcelableExtra(AutofillActivity.ExtraUsername, AutofillId::class.java))
        assertEquals(0, filled.getIntExtra(AutofillActivity.ExtraLimit, -1))
        assertNull(filled.getStringExtra(AutofillActivity.ExtraToken))
    }

    // Mutable for Android to send it at all, and not one-shot: a refused unlock leaves the row to tap again.
    @Test
    fun `R-AUTOFILL-01 the row's intent has no flag but mutable`() {
        assertEquals(PendingIntent.FLAG_MUTABLE, shadowOf(rowForLogin().unlockIntent()).flags)
    }

    @Test
    fun `R-AUTOFILL-06 a second row has an intent of its own`() {
        vault()
        val screen = loginScreen()
        val first = requireNotNull(answer(screen)).row().unlockIntent()
        val second = requireNotNull(answer(screen)).row().unlockIntent()

        assertNotEquals(shadowOf(first).requestCode, shadowOf(second).requestCode)
    }

    @Test
    fun `R-AUTOFILL-05 there is no row when the phone has no vault`() {
        assertNull(answer(loginScreen()))
    }

    @Test
    fun `R-AUTOFILL-05 there is no row when the browser is signed by another key`() {
        vault()
        SignedPackages.signers[Chrome] = ByteArray(32)

        assertNull(answer(loginScreen()))
    }

    @Test
    fun `R-AUTOFILL-05 there is no row when only an earlier screen of the request holds a form`() {
        vault()
        val login = loginScreen()
        // A search box: a page with a field in focus and nothing to sign in to.
        val now = screen(WebField(activity, "text", focus = true))

        assertNull(answer(login, now))
    }

    @Test
    fun `R-AUTOFILL-01 the screen behind the row is closed to other applications`() {
        val screen = ComponentName(application, AutofillActivity::class.java)

        assertFalse(application.packageManager.getActivityInfo(screen, 0).exported)
    }

    @Test
    fun `R-AUTOFILL-01 the service answers only to Android`() {
        val asked = Intent("android.service.autofill.AutofillService").setPackage(application.packageName)
        val declared = application.packageManager.queryIntentServices(asked, PackageManager.MATCH_ALL).single()

        assertEquals("android.permission.BIND_AUTOFILL_SERVICE", declared.serviceInfo.permission)
    }

    private fun saveInfo(vararg fields: View): SaveInfo {
        vault()
        val response = requireNotNull(answer(screen(*fields))) { "no row" }
        return ReflectionHelpers.callInstanceMethod(response, "getSaveInfo")
    }

    private fun SaveInfo.required(): List<AutofillId> =
        ReflectionHelpers.callInstanceMethod<Array<AutofillId>>(this, "getRequiredIds").toList()

    private fun SaveInfo.optional(): List<AutofillId> =
        ReflectionHelpers.callInstanceMethod<Array<AutofillId>?>(this, "getOptionalIds").orEmpty().toList()

    private fun SaveInfo.isDelayed(): Boolean =
        ReflectionHelpers.callInstanceMethod<Int>(this, "getFlags") and SaveInfo.FLAG_DELAY_SAVE != 0

    @Test
    fun `R-AUTOFILL-10 Android asks to save once the password of a sign-in page is typed`() {
        val name = WebField(activity, "text", focus = true)
        val secret = WebField(activity, "password", focus = false)

        val info = saveInfo(name, secret)

        assertEquals(listOf(secret.autofillId), info.required())
        assertEquals(listOf(name.autofillId, secret.autofillId), info.optional())
        assertFalse(info.isDelayed())
    }

    @Test
    fun `R-AUTOFILL-10 a password box alone on its page is both required and optional`() {
        val secret = WebField(activity, "password", focus = true)

        val info = saveInfo(secret)

        assertEquals(listOf(secret.autofillId), info.required())
        assertEquals(listOf(secret.autofillId), info.optional())
    }

    @Test
    fun `R-AUTOFILL-10 Android asks to save once the new password of a change-password page is typed`() {
        val old = WebField(activity, "password", focus = true, hint = "current-password")
        val new = WebField(activity, "password", focus = false, hint = "new-password")
        val again = WebField(activity, "password", focus = false, hint = "new-password")

        val info = saveInfo(old, new, again)

        assertEquals(listOf(new.autofillId, again.autofillId), info.required())
        assertEquals(listOf(old.autofillId, new.autofillId, again.autofillId), info.optional())
    }

    @Test
    fun `R-AUTOFILL-10 a page that asks for the username only delays the question`() {
        val name = WebField(activity, "text", focus = true, hint = "username")

        val info = saveInfo(name)

        assertEquals(listOf(name.autofillId), info.required())
        assertTrue(info.isDelayed())
    }

    /** A sign-up form whose phone number, under the password, is what the owner touched last. */
    private fun signUpLeftAtThePhone(): Pair<FillContext, List<AutofillId>> {
        val email = WebField(activity, "email", focus = false, typed = "ayse@example.com")
        val secret = WebField(activity, "password", focus = false, hint = "new-password", typed = "plum-orbit-candle")
        val phone = WebField(activity, "tel", focus = true, typed = "555 0100")
        return screen(email, secret, phone) to listOf(email.autofillId, secret.autofillId)
    }

    @Test
    fun `R-AUTOFILL-10 Android is told what to save also when a phone number under the password takes the focus`() {
        vault()
        val (page, login) = signUpLeftAtThePhone()

        val info: SaveInfo = ReflectionHelpers.callInstanceMethod(assertNotNull(answer(page)), "getSaveInfo")

        assertEquals(login.takeLast(1), info.required())
        assertEquals(login, info.optional())
    }

    @Test
    fun `R-AUTOFILL-06 a phone number that takes the focus gets no row of its own`() {
        vault()
        val (page, login) = signUpLeftAtThePhone()

        assertEquals(login, assertNotNull(answer(page)).row().fieldIds())
    }

    @Test
    fun `R-AUTOFILL-10 a password is saved when a phone number under it was touched last`() {
        val (page, _) = signUpLeftAtThePhone()

        assertEquals(listOf("example.com", "ayse@example.com", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 the username of the page before is saved when a field under the password was touched last`() {
        val page = screen(
            WebField(activity, "password", focus = false, typed = "plum-orbit-candle"),
            WebField(activity, "tel", focus = true, typed = "555 0100"),
            request = 3,
        )

        assertEquals("ayse", saved(typedName("ayse", request = 2), page)?.username)
    }

    /** What Android is told to open once the owner has agreed to save the pages in [contexts]; null for nothing. */
    private fun saveIntent(vararg contexts: FillContext): PendingIntent? {
        val opened = mutableListOf<IntentSender?>()
        // The two are Android's to make, and the callback answers to an interface it keeps to itself.
        val asked = Class.forName("android.service.autofill.ISaveCallback")
        val listener = Proxy.newProxyInstance(asked.classLoader, arrayOf(asked)) { _, method, args ->
            if (method.name == "onSuccess") opened += args[0] as IntentSender?
            null
        }
        val callback = ReflectionHelpers.callConstructor(SaveCallback::class.java, ClassParameter.from(asked, listener))
        val request = ReflectionHelpers.callConstructor(
            SaveRequest::class.java,
            ClassParameter.from(ArrayList::class.java, ArrayList(contexts.toList())),
            ClassParameter.from(Bundle::class.java, null),
            ClassParameter.from(ArrayList::class.java, null),
        )
        service.onSaveRequest(request, callback)
        return (opened.single() as RoboIntentSender?)?.pendingIntent
    }

    /** What waits for the unlock after the owner has agreed to save the pages in [contexts]. */
    private fun saved(vararg contexts: FillContext): Typed? =
        saveIntent(*contexts)?.let { shadowOf(it).savedIntent.getStringExtra(AutofillActivity.ExtraToken) }
            ?.let(PendingSave::take)

    private fun savedPassword(page: FillContext): String? = saved(page)?.password?.reveal { it }

    private fun Typed.texts() = listOf(host, username, password.reveal { it }, old.reveal { it })

    private fun typedLogin(name: String = "ayse", secret: String = "plum-orbit-candle") = screen(
        WebField(activity, "text", focus = true, typed = name),
        WebField(activity, "password", focus = false, typed = secret),
        request = 3,
    )

    /** The first page of a sign-in split in two. */
    private fun typedName(name: String, host: String = "example.com", request: Int = 1) =
        screen(WebField(activity, "text", focus = true, host = host, hint = "username", typed = name), request = request)

    private fun typedPassword() =
        screen(WebField(activity, "password", focus = true, typed = "plum-orbit-candle"), request = 3)

    /** A page with password boxes alone, each a marking and what was typed into it. */
    private fun typedPasswords(vararg boxes: Pair<String?, String>, name: String? = null): FillContext {
        val above = listOfNotNull(name?.let { WebField(activity, "text", focus = false, typed = it) })
        val secrets = boxes.mapIndexed { place, (hint, text) ->
            WebField(activity, "password", focus = place == 0, hint = hint, typed = text)
        }
        return screen(*(above + secrets).toTypedArray())
    }

    @Test
    fun `R-AUTOFILL-10 the username and the password of a page are what is saved`() {
        assertEquals(listOf("example.com", "ayşe", "şifre 🔑 ", ""), saved(typedLogin(" ayşe ", "şifre 🔑 "))?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 the intent carries a token and nothing that was typed`() {
        val pending = assertNotNull(saveIntent(typedLogin()))
        val intent = shadowOf(pending).savedIntent

        assertEquals(ComponentName(application, AutofillActivity::class.java), intent.component)
        assertEquals(PendingIntent.FLAG_IMMUTABLE, shadowOf(pending).flags)
        assertEquals(setOf(AutofillActivity.ExtraToken), intent.extras?.keySet())
        val token = assertNotNull(intent.getStringExtra(AutofillActivity.ExtraToken))
        assertEquals(emptyList(), listOf("example.com", "ayse", "plum-orbit-candle").filter { it in token })
        assertNull(intent.data)
        assertNull(intent.clipData)
    }

    @Test
    fun `R-AUTOFILL-10 a page of an unknown browser is not saved`() {
        SignedPackages.signers[Chrome] = ByteArray(32)

        assertNull(saveIntent(typedLogin()))
    }

    @Test
    fun `R-AUTOFILL-10 a page whose password is empty is not saved`() {
        assertNull(saveIntent(typedLogin(secret = "")))
    }

    @Test
    fun `R-AUTOFILL-10 a page that asks for the username only is not saved`() {
        assertNull(saveIntent(typedName("ayse")))
    }

    @Test
    fun `R-AUTOFILL-10 a username typed on the page before is saved with the password`() {
        assertEquals("ayse", saved(typedName("mehmet"), typedName(" ayse ", request = 2), typedPassword())?.username)
    }

    @Test
    fun `R-AUTOFILL-10 the username of the latest page before is the one saved`() {
        // Android puts the pages of earlier sign-ins in no order of time.
        val pages = arrayOf(typedName("ayse", request = 2), typedName("mehmet", request = 1))

        assertEquals("ayse", saved(*pages, typedPassword())?.username)
    }

    @Test
    fun `R-AUTOFILL-10 a username typed on another site is not saved with the password`() {
        assertEquals("", saved(typedName("ayse", host = "bank.example"), typedPassword())?.username)
    }

    @Test
    fun `R-AUTOFILL-10 a username typed on the page before is used where the box beside the password is empty`() {
        assertEquals("ayse", saved(typedName("ayse"), typedLogin(name = " "))?.username)
    }

    @Test
    fun `R-AUTOFILL-10 the username beside the password is saved and not the one of the page before`() {
        // Also where Android asked about that page again, later than about this one.
        assertEquals("ayse", saved(typedName("mehmet", request = 4), typedLogin())?.username)
    }

    @Test
    fun `R-AUTOFILL-10 the new password of a change-password page is the one saved`() {
        val page = typedPasswords(
            "current-password" to "hunter2",
            "new-password" to "plum-orbit-candle",
            "new-password" to "plum-orbit-candle",
        )

        assertEquals(listOf("example.com", "", "plum-orbit-candle", "hunter2"), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 the new password of a change-password page is the one saved where neither box is marked`() {
        val page = typedPasswords(null to "hunter2", null to "plum-orbit-candle")

        assertEquals(listOf("example.com", "", "plum-orbit-candle", "hunter2"), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a password typed twice into unmarked boxes replaces none`() {
        val page = typedPasswords(null to "plum-orbit-candle", null to "plum-orbit-candle")

        assertEquals(listOf("example.com", "", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a mistyped repeat of a marked new password is not saved`() {
        val page = typedPasswords("new-password" to "plum-orbit-candle", null to "plum-orbit-candel")

        assertEquals(listOf("example.com", "", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under the password is not saved as the password`() {
        val page = typedPasswords("current-password" to "plum-orbit-candle", null to "123456", name = "ayse")

        assertEquals(listOf("example.com", "ayse", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under the password is not saved as the password where neither is marked`() {
        val page = typedPasswords(null to "plum-orbit-candle", null to "k7px2m", name = "ayse")

        assertEquals(listOf("example.com", "ayse", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under the current password is not saved on a page without a username`() {
        val page = typedPasswords("current-password" to "plum-orbit-candle", null to "123456")

        assertEquals(listOf("example.com", "", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under an unmarked password is not saved on a page without a username`() {
        val page = typedPasswords(null to "plum-orbit-candle", null to "123456")

        assertEquals(listOf("example.com", "", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed in groups under a password is not saved`() {
        val spaced = typedPasswords(null to "plum-orbit-candle", null to " 123 456")
        val dashed = typedPasswords("current-password" to "plum-orbit-candle", null to "123-456")

        assertEquals("plum-orbit-candle" to "plum-orbit-candle", savedPassword(spaced) to savedPassword(dashed))
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under a password written like a date is not saved`() {
        val page = typedPasswords(null to "1990-05-12", null to "123456")

        assertEquals(listOf("example.com", "", "1990-05-12", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a code typed under an empty password is not saved`() {
        assertNull(saveIntent(typedPasswords("current-password" to "", null to "123456")))
    }

    @Test
    fun `R-AUTOFILL-10 a new password of dashes alone is no code`() {
        assertEquals("- - -", savedPassword(typedPasswords(null to "plum-orbit-candle", null to "- - -")))
    }

    @Test
    fun `R-AUTOFILL-10 a new password of digits alone is saved where its box is marked`() {
        val page = typedPasswords("current-password" to "plum-orbit-candle", "new-password" to "123456")

        assertEquals(listOf("example.com", "", "123456", "plum-orbit-candle"), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 a new PIN is saved in place of the old one where neither box is marked`() {
        val page = typedPasswords(null to "4711", null to "123456")

        assertEquals(listOf("example.com", "", "123456", "4711"), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-10 the password of a sign-up form replaces none`() {
        val page = typedPasswords(null to "plum-orbit-candle", null to "plum-orbit-candle", name = "ayse")

        assertEquals(listOf("example.com", "ayse", "plum-orbit-candle", ""), saved(page)?.texts())
    }

    @Test
    fun `R-AUTOFILL-13 Android's page about the service opens the application as its launcher does`() {
        val packages = application.packageManager
        val itself = ComponentName(application, PassManagerAutofillService::class.java)
        val about = packages.getServiceInfo(itself, PackageManager.GET_META_DATA).loadXmlMetaData(packages, "android.autofill")
        while (about.next() != XmlPullParser.START_TAG) continue
        val named = assertNotNull(about.getAttributeValue("http://schemas.android.com/apk/res/android", "settingsActivity"))

        // As Android's settings put it together: the application's id, and the name as it stands.
        val opened = packages.getActivityInfo(ComponentName(application.packageName, named), 0)

        assertTrue(opened.exported)
        assertEquals(MainActivity::class.java.name, opened.targetActivity)
    }

    private companion object {
        const val Chrome = "com.android.chrome"
        const val Added = "added by the sender"
        const val FieldHeight = 100
    }
}
