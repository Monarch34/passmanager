package com.passmanager.link

import com.passmanager.link.qr.LinkQr
import kotlin.test.assertIs

/**
 * A desktop and a phone joined by a wire made of function calls.
 *
 * Every `Send` one machine emits is fed to the other's `receive` until neither has anything
 * left to say, so a test reads like the sequence diagram: an action, then the outputs both
 * sides produced. Nothing here is a socket, and nothing here is asynchronous; the clock is
 * a number the test advances.
 */
class LinkHarness(
    val settings: LinkSettings = LinkSettings(),
    var now: Long = 1_800_000_000_000L,
    phoneName: String? = null,
) {
    val desktop = DesktopLink("home-pc", listOf("192.168.1.20"), 48792, settings, now)
    val parsed = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(desktop.qrText, now / 1000))
    val phone = PhoneLink(parsed.qr, parsed.text, settings, now, phoneName)

    var connectionId = 0
        private set

    /** Everything the desktop said since the last [clear]. */
    val desktopOut = ArrayList<DesktopLink.Output>()

    /** Everything the phone said since the last [clear]. */
    val phoneOut = ArrayList<PhoneLink.Output>()

    private var wireUp = false

    /** Called after every call into either machine, while what the call left behind is still there. */
    var afterCall: () -> Unit = {}

    /** Opens a connection and runs the handshake, the hello and whatever follows. */
    fun connect(): LinkHarness {
        connectionId++
        wireUp = true
        desktop(desktop.accept(connectionId, now))
        phone(if (connectionId == 1) phone.start(now) else phone.reconnect(now))
        return this
    }

    /** Drops the connection on both ends without either saying goodbye. */
    fun cut(): LinkHarness {
        wireUp = false
        desktop(desktop.disconnected(connectionId, now))
        phone(phone.disconnected(now))
        return this
    }

    fun tick(ms: Long): LinkHarness {
        now += ms
        desktop(desktop.tick(now))
        phone(phone.tick(now))
        return this
    }

    /** Feeds desktop outputs into the phone until quiet. */
    fun desktop(outputs: List<DesktopLink.Output>) {
        afterCall()
        for (output in outputs) {
            desktopOut += output
            when (output) {
                is DesktopLink.Output.Send -> if (wireUp && output.connectionId == connectionId) phone(phone.receive(output.bytes, now))
                is DesktopLink.Output.Close -> if (wireUp && output.connectionId == connectionId) {
                    wireUp = false
                    phone(phone.disconnected(now))
                }
                else -> Unit
            }
        }
    }

    /** Feeds phone outputs into the desktop until quiet. */
    fun phone(outputs: List<PhoneLink.Output>) {
        afterCall()
        for (output in outputs) {
            phoneOut += output
            when (output) {
                is PhoneLink.Output.Send -> if (wireUp) desktop(desktop.receive(connectionId, output.bytes, now))
                PhoneLink.Output.Close -> if (wireUp) {
                    wireUp = false
                    desktop(desktop.disconnected(connectionId, now))
                }
                else -> Unit
            }
        }
    }

    fun clear() {
        desktopOut.clear()
        phoneOut.clear()
    }

    inline fun <reified T : DesktopLink.Output> desktopSaid(): List<T> = desktopOut.filterIsInstance<T>()

    inline fun <reified T : PhoneLink.Output> phoneSaid(): List<T> = phoneOut.filterIsInstance<T>()

    /** Runs the whole pairing: connect, code, SAS, confirm, first listing. */
    fun pair(items: List<com.passmanager.link.wire.Item>): LinkHarness {
        connect()
        val code = phoneSaid<PhoneLink.Output.ShowCode>().single().code
        desktop(desktop.enterCode(code, now))
        phone(phone.confirmSas(now))
        phone(phone.provideItems(items, now))
        return this
    }
}
