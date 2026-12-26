package com.passmanager.autofill

import android.view.View
import android.view.autofill.AutofillId
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Which fields of a page a login may be written into. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class LoginFormTest {

    private fun id(): AutofillId = requireNotNull(View(RuntimeEnvironment.getApplication()).autofillId)

    /** A field as Chrome sends one: its markings are hints, and its address is its own. */
    private fun field(
        type: String? = "text",
        vararg hints: String,
        maxLength: Int? = null,
        domain: String? = "example.com",
        scheme: String? = "https",
        visible: Boolean = true,
        focused: Boolean = false,
    ) = FormNode(id(), hints.toList(), type, maxLength, domain, scheme, visible, focused, emptyList())

    private fun password(
        vararg hints: String,
        maxLength: Int? = null,
        domain: String? = "example.com",
        scheme: String? = "https",
        visible: Boolean = true,
        focused: Boolean = false,
    ) = field("password", *hints, maxLength = maxLength, domain = domain, scheme = scheme, visible = visible, focused = focused)

    /** A node that is no field. Chrome marks its own, the one around the fields, as focused too. */
    private fun node(vararg children: FormNode, visible: Boolean = true) =
        FormNode(null, emptyList(), null, null, "example.com", "https", visible, focused = true, children.toList())

    private fun page(vararg children: FormNode) = listOf(node(*children))

    private fun assertForm(form: LoginForm?, username: FormNode?, vararg passwords: FormNode, kind: LoginForm.Kind) {
        assertNotNull(form)
        assertEquals("example.com", form.host)
        assertEquals(username?.id, form.username)
        assertEquals(passwords.map { it.id }, form.passwords)
        assertEquals(kind, form.kind)
    }

    @Test
    fun `R-AUTOFILL-06 a hidden password field is left out`() {
        val user = field(focused = true)
        val hidden = password(visible = false)
        val shown = password()
        assertForm(findLoginForm(page(user, hidden, shown)), user, shown, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-06 a field inside a hidden part of the page is left out`() {
        val user = field(focused = true)
        val shown = password()
        val roots = page(user, node(password(), visible = false), shown)
        assertForm(findLoginForm(roots), user, shown, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-06 a field of another site's frame is left out`() {
        val user = field(focused = true)
        val own = password()
        val frame = password("current-password", domain = "evil.example.net")
        assertForm(findLoginForm(page(user, frame, own)), user, own, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-06 a password box in a sandboxed frame gets no form`() {
        val framed = password(domain = null, scheme = null, focused = true)
        assertNull(findLoginForm(page(field(domain = null, scheme = null), framed)))
    }

    @Test
    fun `R-AUTOFILL-06 a sandboxed frame's password box beside the page's own is left out`() {
        val user = field(focused = true)
        val own = password()
        val framed = password("current-password", domain = null, scheme = null)
        assertForm(findLoginForm(page(user, framed, own)), user, own, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-06 a field without an html type is left out`() {
        val shown = password(focused = true)
        assertForm(findLoginForm(page(field(null, "username"), shown)), null, shown, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-06 a card security code gets no form`() {
        assertNull(findLoginForm(page(field(), password("cc-csc", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-06 a one-time code gets no form`() {
        assertNull(findLoginForm(page(field(), password("one-time-code", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-06 a field of type hidden is left out`() {
        val hidden = field("hidden", "username")
        val shown = password(focused = true)
        assertForm(findLoginForm(page(hidden, shown)), null, shown, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-05 a page without https has no form`() {
        val user = field(scheme = "http", focused = true)
        assertNull(findLoginForm(page(user, password(scheme = "http"))))
    }

    @Test
    fun `R-AUTOFILL-05 a frame without https is left out of an https page`() {
        val user = field(focused = true)
        val own = password()
        val frame = password("current-password", scheme = "http")
        assertForm(findLoginForm(page(user, frame, own)), user, own, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-05 a field without a scheme of its own is left out`() {
        assertNull(findLoginForm(page(field(), password(scheme = null, focused = true))))
    }

    @Test
    fun `R-AUTOFILL-05 an address that is not a host has no form`() {
        val roots = page(field(domain = "localhost", focused = true), password(domain = "localhost"))
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-05 a marked username on a page without https has no form`() {
        val user = field("text", "username", scheme = "http", focused = true)
        assertNull(findLoginForm(page(user)))
    }

    @Test
    fun `R-AUTOFILL-05 a marked username beside a password on a page without https has no form`() {
        val user = field("text", "username", scheme = "http", focused = true)
        assertNull(findLoginForm(page(user, password(scheme = "http"))))
    }

    @Test
    fun `R-AUTOFILL-09 only the current password is filled when the page also asks for a new one`() {
        val old = password("current-password", focused = true)
        val roots = page(password("new-password"), old, password("new-password"))
        assertForm(findLoginForm(roots), null, old, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-09 only the first of three unmarked passwords is filled`() {
        val old = password(focused = true)
        assertForm(findLoginForm(page(old, password(), password())), null, old, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-09 only the current password is filled when the new one has the focus`() {
        val old = password("current-password")
        val roots = page(old, password("new-password", focused = true))
        assertForm(findLoginForm(roots), null, old, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-09 an unmarked old password above a new one gets no form`() {
        val roots = page(password(), password("new-password", focused = true), password("new-password"))
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-09 a login beside a registration gets no form`() {
        val roots = page(field(), password(focused = true), field("email"), password())
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-09 a page with more than six password boxes gets no form`() {
        fun boxes(count: Int) = Array(count) { password(if (it == 0) "current-password" else "new-password", focused = it == 0) }
        val six = boxes(6)
        assertForm(findLoginForm(page(*six)), null, six.first(), kind = LoginForm.Kind.SignIn)
        assertNull(findLoginForm(page(*boxes(7))))
    }

    @Test
    fun `R-AUTOFILL-09 a text field marked new-password gets no form`() {
        val roots = page(field("text", "new-password", focused = true), password())
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-09 an email field marked as a password gets no form`() {
        val roots = page(field("email", "current-password", focused = true), password())
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-09 only the old password is filled when hints mark old and new`() {
        val old = password("Current-Password", focused = true)
        val new = password("NEW-PASSWORD")
        assertForm(findLoginForm(page(old, new)), null, old, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-09 a registration above a login gets no form when nothing is marked`() {
        val email = field("email", focused = true)
        val roots = page(email, password(), password(), field(), password())
        assertNull(findLoginForm(roots))
    }

    @Test
    fun `R-AUTOFILL-12 a shown password is still the password`() {
        val shown = field("text", "current-password", focused = true)
        assertForm(findLoginForm(page(shown)), null, shown, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 a page with only a username is a sign-in form`() {
        val user = field("text", "section-a", "Username", "webauthn", focused = true)
        assertForm(findLoginForm(page(user)), user, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 a page with only a password is a sign-in form`() {
        val only = password(focused = true)
        assertForm(findLoginForm(page(only)), null, only, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 a marked username wins over a nearer text field`() {
        val user = field("text", "Email")
        val secret = password(focused = true)
        assertForm(findLoginForm(page(user, field(), secret)), user, secret, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 a field marked username wins over a nearer email field`() {
        val user = field("text", "username")
        val secret = password(focused = true)
        assertForm(findLoginForm(page(user, field("email"), secret)), user, secret, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 an email field below the password is not the username`() {
        val user = field()
        val secret = password(focused = true)
        assertForm(findLoginForm(page(user, secret, field("email"))), user, secret, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 the username of a login below a registration is the login's own`() {
        val user = field()
        val secret = password("current-password", focused = true)
        val roots = page(field("email"), password("new-password"), user, secret)
        assertForm(findLoginForm(roots), user, secret, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-12 a search box beside a login is not part of the form`() {
        val user = field()
        val secret = password()
        val roots = page(field("search", focused = true), user, secret)
        assertForm(findLoginForm(roots), user, secret, kind = LoginForm.Kind.SignIn)
    }

    /** The sign-up form of a page whose [last] field, under the password, has the focus. */
    private fun assertFoundFrom(last: FormNode) {
        val user = field("email")
        val secret = password("new-password")
        assertForm(findLoginForm(page(user, secret, last)), user, secret, kind = LoginForm.Kind.SignUp)
    }

    @Test
    fun `R-AUTOFILL-10 the form is found from a phone number under the password`() =
        assertFoundFrom(field("tel", focused = true))

    @Test
    fun `R-AUTOFILL-10 the form is found from a list under the password`() =
        assertFoundFrom(field("select-one", focused = true))

    @Test
    fun `R-AUTOFILL-10 the form is found from a texted code under the password`() =
        assertFoundFrom(password("one-time-code", focused = true))

    @Test
    fun `R-AUTOFILL-12 a marked username is no form while another field has the focus`() {
        assertNull(findLoginForm(page(field("text", "username"), field("email", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-12 a list marked username is no form`() {
        assertNull(findLoginForm(page(field("select-one", "username", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-06 a login is no form while a field of another site's frame has the focus`() {
        val frame = field("email", domain = "news.example.net", focused = true)
        assertNull(findLoginForm(page(field(), password(), frame)))
    }

    @Test
    fun `R-AUTOFILL-05 a login is no form while a field without https has the focus`() {
        assertNull(findLoginForm(page(field(), password(), field("tel", scheme = "http", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-06 two focused fields do not say which page is meant`() {
        assertNull(findLoginForm(page(field(focused = true), password()) + page(field("search", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-12 a newsletter's email field is not a form`() {
        assertNull(findLoginForm(page(field("email", "email", focused = true))))
    }

    @Test
    fun `R-AUTOFILL-12 a page with no focused field has no form`() {
        assertNull(findLoginForm(page(field(), password())))
    }

    @Test
    fun `R-AUTOFILL-12 a form is found some thousand levels deep`() {
        val user = field()
        val secret = password(focused = true)
        var deep = node(user, secret)
        repeat(20_000) { deep = node(deep) }
        assertForm(findLoginForm(page(deep)), user, secret, kind = LoginForm.Kind.SignIn)
    }

    @Test
    fun `R-AUTOFILL-07 a new password and its confirmation make a sign-up form`() {
        val user = field("email")
        val first = password("new-password", focused = true)
        val again = password("new-password")
        assertForm(findLoginForm(page(user, first, again)), user, first, again, kind = LoginForm.Kind.SignUp)
    }

    @Test
    fun `R-AUTOFILL-07 two unmarked passwords make a sign-up form`() {
        val user = field()
        val first = password(focused = true)
        val again = password()
        assertForm(findLoginForm(page(user, first, again)), user, first, again, kind = LoginForm.Kind.SignUp)
    }

    @Test
    fun `R-AUTOFILL-07 an unmarked repeat under a marked new password is filled with it`() {
        val first = password("new-password", focused = true)
        val again = password()
        assertForm(findLoginForm(page(first, again)), null, first, again, kind = LoginForm.Kind.SignUp)
    }

    @Test
    fun `R-AUTOFILL-07 an unmarked third password box is left alone`() {
        val first = password("new-password", focused = true)
        val again = password("new-password")
        assertForm(findLoginForm(page(first, again, password())), null, first, again, kind = LoginForm.Kind.SignUp)
    }

    private fun chosenOn(vararg fields: FormNode) = assertNotNull(findLoginForm(page(*fields))).chosen

    @Test
    fun `R-AUTOFILL-10 the new password of a page that marks old and new is the chosen one`() {
        val old = password("current-password", focused = true)
        val new = password("new-password")
        val again = password("new-password")
        assertEquals(listOf(new.id, again.id), chosenOn(field(), old, new, again))
    }

    @Test
    fun `R-AUTOFILL-10 the second and third of three unmarked passwords are chosen`() {
        val new = password()
        val again = password()
        assertEquals(listOf(new.id, again.id), chosenOn(password(focused = true), new, again))
    }

    @Test
    fun `R-AUTOFILL-10 both boxes of a sign-up form are chosen`() {
        val first = password(focused = true)
        val again = password()
        assertEquals(listOf(first.id, again.id), chosenOn(field(), first, again))
    }

    @Test
    fun `R-AUTOFILL-10 no password is chosen on a sign-in page`() {
        assertEquals(emptyList(), chosenOn(password(focused = true)))
    }

    @Test
    fun `R-AUTOFILL-10 an unmarked box under the current password is chosen where no username is asked for`() {
        val new = password()
        assertEquals(listOf(new.id), chosenOn(password("current-password", focused = true), new))
    }

    @Test
    fun `R-AUTOFILL-10 an unmarked box under a username and the current password is not chosen`() {
        assertEquals(emptyList(), chosenOn(field(), password("current-password", focused = true), password()))
    }

    @Test
    fun `R-AUTOFILL-10 a marked new password under a username and the current one is chosen`() {
        val new = password("new-password")
        assertEquals(listOf(new.id), chosenOn(field(), password("current-password", focused = true), new))
    }

    @Test
    fun `R-AUTOFILL-10 the password of a registration below a login is not chosen in the login`() {
        val roots = arrayOf(field(), password("current-password", focused = true), field("email"), password("new-password"))
        assertEquals(emptyList(), chosenOn(*roots))
    }

    @Test
    fun `R-AUTOFILL-15 the smallest limit of the password boxes is the form's`() {
        val first = password("new-password", maxLength = 16, focused = true)
        val again = password("new-password", maxLength = 12)
        assertEquals(12, assertNotNull(findLoginForm(page(first, again))).limit)
    }

    @Test
    fun `R-AUTOFILL-15 a form has the limit of the one password box that has any`() {
        val first = password("new-password", focused = true)
        val again = password("new-password", maxLength = 12)
        assertEquals(12, assertNotNull(findLoginForm(page(first, again))).limit)
    }

    @Test
    fun `R-AUTOFILL-15 the limit of a box that is given no password is not the form's`() {
        val roots = page(
            field(maxLength = 5),
            password("current-password", focused = true),
            password("new-password", maxLength = 8),
        )
        assertNull(assertNotNull(findLoginForm(roots)).limit)
    }
}
