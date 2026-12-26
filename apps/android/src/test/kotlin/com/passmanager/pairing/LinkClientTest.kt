package com.passmanager.pairing

import com.passmanager.crypto.Secret
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.wire.Item
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The phone's sockets against the desktop's real machine, over TCP on loopback: the sequence
 * diagram of ADR-0001 with threads, a wall clock and a network stack in the way.
 */
class LinkClientTest {

    private val items = listOf(
        Item("id-github", "GitHub", "ayse", "https://github.com", "login"),
        Item("id-bank", "Demo Bank", "", "", "bank"),
    )

    private val opened = ArrayList<() -> Unit>()

    @AfterTest
    fun releaseEverything() = opened.forEach { runCatching(it) }

    private inner class Phone(desktop: SocketDesktop, settings: LinkSettings = LinkSettings()) {
        val outputs = LinkedBlockingQueue<PhoneLink.Output>()
        val unreachable = CountDownLatch(1)
        val client = LinkClient(
            qr = desktop.qr,
            qrText = desktop.qrText,
            settings = settings,
            dial = desktop.dialler(),
            onOutputs = { outputs.addAll(it) },
            onUnreachable = { unreachable.countDown() },
        )

        init {
            opened += { client.close() }
            opened += { desktop.close() }
        }

        inline fun <reified T : PhoneLink.Output> await(seconds: Long = 10): T {
            val deadline = System.nanoTime() + seconds * 1_000_000_000L
            while (System.nanoTime() < deadline) {
                val output = outputs.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (output is T) return output
                if (output is PhoneLink.Output.Ended) fail("phone ended (${output.reason}) while waiting for ${T::class.simpleName}")
            }
            fail("no ${T::class.simpleName} from the phone within $seconds s")
        }
    }

    private fun pair(desktop: SocketDesktop, phone: Phone) {
        phone.client.start()
        desktop.await<DesktopLink.Output.EnterCode>()
        val code = phone.await<PhoneLink.Output.ShowCode>().code
        desktop.act { link, now -> link.enterCode(code, now) }
        val sas = desktop.await<DesktopLink.Output.ShowSas>().sas
        assertEquals(sas, phone.await<PhoneLink.Output.ConfirmSas>().sas)
        phone.client.submit { link, now -> link.confirmSas(now) }
        desktop.await<DesktopLink.Output.SessionReady>()
        phone.await<PhoneLink.Output.SessionReady>()
        list(desktop, phone)
    }

    private fun list(desktop: SocketDesktop, phone: Phone) {
        phone.await<PhoneLink.Output.ListRequested>()
        phone.client.submit { link, now -> link.provideItems(items, now) }
        assertEquals(items, desktop.await<DesktopLink.Output.Items>().items)
    }

    @Test
    fun `pairs lists and hands over an approved password`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        desktop.act { link, now -> link.requestPassword("id-github", now) }
        val asked = phone.await<PhoneLink.Output.ApprovalRequested>()
        assertEquals("id-github", asked.itemId)
        assertEquals("test-pc", asked.desktopName)

        val password = Secret.of("hunter2".encodeToByteArray())
        phone.client.approve(asked.req, password)
        val arrived = desktop.await<DesktopLink.Output.Password>()
        assertEquals("hunter2", arrived.password.toByteArray().decodeToString())
        assertTrue(password.isDestroyed, "the phone's copy is gone once it is sealed")
    }

    @Test
    fun `a denied request reaches the desktop as a refusal by the user`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        desktop.act { link, now -> link.requestPassword("id-bank", now) }
        val asked = phone.await<PhoneLink.Output.ApprovalRequested>()
        phone.client.submit { link, now -> link.deny(asked.req, now) }
        assertEquals("user", desktop.await<DesktopLink.Output.Denied>().code)
    }

    @Test
    fun `a dropped socket is redialled and the session resumes without the code`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        desktop.cut()
        phone.await<PhoneLink.Output.Suspended>()
        // Nobody calls anything: the client redials on its own.
        desktop.await<DesktopLink.Output.Resumed>()
        phone.await<PhoneLink.Output.Resumed>()
        list(desktop, phone)
    }

    @Test
    fun `a desktop that stays away is given up on after the resume window`() {
        val settings = LinkSettings(resumeWindowMs = 2_000)
        val desktop = SocketDesktop(settings)
        val phone = Phone(desktop, settings)
        pair(desktop, phone)

        desktop.refusing = true
        desktop.cut()
        phone.await<PhoneLink.Output.Suspended>()
        val deadline = System.nanoTime() + 15_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = phone.outputs.poll(200, TimeUnit.MILLISECONDS)
            if (output is PhoneLink.Output.Ended) {
                assertEquals(PhoneLink.EndReason.Lost, output.reason)
                return
            }
        }
        fail("the phone never gave up")
    }

    @Test
    fun `an unreachable desktop is reported and the machine is never started`() {
        val desktop = SocketDesktop()
        desktop.refusing = true
        val phone = Phone(desktop)
        phone.client.start()
        assertTrue(phone.unreachable.await(10, TimeUnit.SECONDS), "onUnreachable was not called")
        assertTrue(phone.outputs.isEmpty(), "nothing else is said: there was never a session")
    }

    @Test
    fun `locking tells the desktop to forget and ends both sides`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        phone.client.submit { link, now -> link.locked(now) }
        assertEquals(DesktopLink.EndReason.Locked, awaitDesktopEnd(desktop))
        assertEquals(PhoneLink.EndReason.Locked, awaitPhoneEnd(phone))
    }

    @Test
    fun `closing the client says goodbye`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        phone.client.close()
        assertEquals(DesktopLink.EndReason.PhoneEnded, awaitDesktopEnd(desktop))
    }

    @Test
    fun `the desktop ending the session ends the client`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)

        desktop.close()
        assertEquals(PhoneLink.EndReason.DesktopEnded, awaitPhoneEnd(phone))
    }

    @Test
    fun `a password approved into a closed client is destroyed rather than lost track of`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        pair(desktop, phone)
        phone.client.close()

        val late = Secret.of("hunter2".encodeToByteArray())
        phone.client.approve(1, late)
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!late.isDestroyed && System.nanoTime() < deadline) Thread.sleep(20)
        assertTrue(late.isDestroyed)
    }

    @Test
    fun `actions before the first connection are ignored and do not throw`() {
        val desktop = SocketDesktop()
        val phone = Phone(desktop)
        phone.client.submit { link, now -> link.confirmSas(now) }
        phone.client.close()
        phone.client.close()
        phone.client.submit { link, now -> link.end(now) }
    }

    private fun awaitDesktopEnd(desktop: SocketDesktop): DesktopLink.EndReason {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = desktop.outputs.poll(200, TimeUnit.MILLISECONDS)
            if (output is DesktopLink.Output.Ended) return output.reason
        }
        fail("the desktop never ended")
    }

    private fun awaitPhoneEnd(phone: Phone): PhoneLink.EndReason {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = phone.outputs.poll(200, TimeUnit.MILLISECONDS)
            if (output is PhoneLink.Output.Ended) return output.reason
        }
        fail("the phone never ended")
    }
}
