package com.passmanager.desktop.link

import com.passmanager.crypto.Secret
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.wire.Item
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The server over real sockets on loopback, driven by a [SocketPhone]: the sequence diagram
 * again, this time with TCP, threads and the wall clock in the way.
 */
class LinkServerTest {

    private val items = listOf(
        Item("id-github", "GitHub", "ayse", "https://github.com", "login"),
        Item("id-visa", "Personal Visa", "", "", "card"),
    )

    private class Desktop(settings: LinkSettings = LinkSettings()) {
        val outputs = LinkedBlockingQueue<DesktopLink.Output>()
        val server = LinkServer.open("test-pc", InetAddress.getLoopbackAddress(), settings) { outputs.addAll(it) }

        inline fun <reified T : DesktopLink.Output> await(seconds: Long = 10): T {
            val deadline = System.nanoTime() + seconds * 1_000_000_000L
            while (System.nanoTime() < deadline) {
                val output = outputs.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (output is T) return output
                if (output is DesktopLink.Output.Ended) fail("session ended (${output.reason}) while waiting for ${T::class.simpleName}")
            }
            fail("no ${T::class.simpleName} within $seconds s")
        }
    }

    private fun pair(desktop: Desktop, phone: SocketPhone) {
        phone.connect(desktop.server.address, desktop.server.port)
        desktop.await<DesktopLink.Output.EnterCode>()
        val code = phone.await<PhoneLink.Output.ShowCode>().code
        desktop.server.submit { link, now -> link.enterCode(code, now) }
        val sas = desktop.await<DesktopLink.Output.ShowSas>().sas
        assertEquals(sas, phone.await<PhoneLink.Output.ConfirmSas>().sas)
        phone.act { link, now -> link.confirmSas(now) }
        desktop.await<DesktopLink.Output.SessionReady>()
        phone.await<PhoneLink.Output.SessionReady>()
        phone.await<PhoneLink.Output.ListRequested>()
        phone.act { link, now -> link.provideItems(items, now) }
        assertEquals(items, desktop.await<DesktopLink.Output.Items>().items)
    }

    @Test
    fun `pairs, lists and hands over a password over TCP`() {
        val desktop = Desktop()
        desktop.server.start()
        val qrText = desktop.await<DesktopLink.Output.ShowQr>().text
        val phone = SocketPhone(qrText)
        try {
            pair(desktop, phone)

            desktop.server.submit { link, now -> link.requestPassword("id-github", now) }
            val approval = phone.await<PhoneLink.Output.ApprovalRequested>()
            assertEquals("id-github", approval.itemId)
            phone.act { link, now -> link.approve(approval.req, Secret.of("hunter2".encodeToByteArray()), now) }
            val password = desktop.await<DesktopLink.Output.Password>()
            assertEquals("hunter2", password.password.toByteArray().decodeToString())
        } finally {
            desktop.server.close()
        }
    }

    @Test
    fun `a dropped socket resumes without the code`() {
        val desktop = Desktop()
        desktop.server.start()
        val qrText = desktop.await<DesktopLink.Output.ShowQr>().text
        val phone = SocketPhone(qrText)
        try {
            pair(desktop, phone)
            phone.cut()
            desktop.await<DesktopLink.Output.Suspended>()
            phone.await<PhoneLink.Output.Suspended>()

            phone.connect(desktop.server.address, desktop.server.port, reconnect = true)
            desktop.await<DesktopLink.Output.Resumed>()
            phone.await<PhoneLink.Output.Resumed>()
            phone.await<PhoneLink.Output.ListRequested>()
            phone.act { link, now -> link.provideItems(items, now) }
            assertEquals(items, desktop.await<DesktopLink.Output.Items>().items)
        } finally {
            desktop.server.close()
        }
    }

    @Test
    fun `locking the phone clears the desktop and closing the server tells the phone`() {
        val desktop = Desktop()
        desktop.server.start()
        val qrText = desktop.await<DesktopLink.Output.ShowQr>().text
        val phone = SocketPhone(qrText)
        pair(desktop, phone)
        phone.act { link, now -> link.locked(now) }
        assertEquals(DesktopLink.EndReason.Locked, desktop.await<DesktopLink.Output.Ended>().reason)
        desktop.server.close()

        val second = Desktop()
        second.server.start()
        val phone2 = SocketPhone(second.await<DesktopLink.Output.ShowQr>().text)
        pair(second, phone2)
        second.server.close()
        assertEquals(PhoneLink.EndReason.DesktopEnded, phone2.await<PhoneLink.Output.Ended>().reason)
    }

    /** A connection to [desktop] from [from], a loopback address other than the phone's. */
    private fun connectFrom(from: String, desktop: Desktop): Socket = Socket().apply {
        bind(InetSocketAddress(InetAddress.getByName(from), 0))
        connect(InetSocketAddress(desktop.server.address, desktop.server.port), 2_000)
    }

    /** True when the server closed [socket] within [millis]; false when it is still open. */
    private fun closedWithin(socket: Socket, millis: Int): Boolean {
        socket.soTimeout = millis
        return try {
            socket.getInputStream().read() == -1
        } catch (_: SocketTimeoutException) {
            false
        }
    }

    @Test
    fun `R-LINK-07 one machine holds at most two connections and the phone still gets in`() {
        // Long deadlines: the stranger's silent connections stay pending for the whole test.
        val settings = LinkSettings(handshakeDeadlineMs = 30_000, helloDeadlineMs = 30_000)
        val desktop = Desktop(settings)
        desktop.server.start()
        val qrText = desktop.await<DesktopLink.Output.ShowQr>().text
        val stranger = (1..3).map { connectFrom("127.0.0.2", desktop) }
        try {
            assertTrue(closedWithin(stranger[2], 2_000), "a third connection from one address is closed")
            assertTrue(!closedWithin(stranger[0], 300) && !closedWithin(stranger[1], 300), "the first two stay")

            // The phone, on its own address, finds a slot and pairs.
            val phone = SocketPhone(qrText, settings)
            pair(desktop, phone)
        } finally {
            stranger.forEach { runCatching { it.close() } }
            desktop.server.close()
        }
    }

    @Test
    fun `a client that connects and says nothing is closed, and garbage is closed`() {
        val settings = LinkSettings(handshakeDeadlineMs = 1_000)
        val desktop = Desktop(settings)
        desktop.server.start()
        try {
            val idle = Socket(desktop.server.address, desktop.server.port)
            val started = System.nanoTime()
            val eof = idle.getInputStream().read()
            assertEquals(-1, eof, "the server closes an idle connection")
            assertTrue(System.nanoTime() - started < 6_000_000_000L, "…within the deadline plus a tick")

            val garbage = Socket(desktop.server.address, desktop.server.port)
            garbage.getOutputStream().apply { write(byteArrayOf(0, 1, 2, 3)); flush() }
            assertEquals(-1, garbage.getInputStream().read(), "the server closes on a bad frame")

            // The QR is still live: a real phone pairs afterwards.
            val qrText = desktop.await<DesktopLink.Output.ShowQr>().text
            val phone = SocketPhone(qrText, settings)
            pair(desktop, phone)
        } finally {
            desktop.server.close()
        }
    }

    @Test
    fun `too many pending connections are refused without disturbing the rest`() {
        val desktop = Desktop()
        desktop.server.start()
        try {
            val pending = (1..LinkSettings().maxPendingConnections).map { Socket(desktop.server.address, desktop.server.port) }
            val extra = Socket(desktop.server.address, desktop.server.port)
            assertEquals(-1, extra.getInputStream().read(), "the fifth is closed at once")
            pending.forEach { runCatching { it.close() } }
        } finally {
            desktop.server.close()
        }
    }
}
