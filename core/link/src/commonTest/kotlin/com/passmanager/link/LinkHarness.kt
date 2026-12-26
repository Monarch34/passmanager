package com.passmanager.link

import com.passmanager.link.qr.LinkQr
import kotlin.test.assertIs

/** A desktop and a phone joined by function calls: what one sends, the other receives at once, until both are quiet. */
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

    val desktopOut = ArrayList<DesktopLink.Output>()

    val phoneOut = ArrayList<PhoneLink.Output>()

    private var wireUp = false

    /** Called after every call into either machine, before its outputs are delivered. */
    var afterCall: () -> Unit = {}

    fun connect(): LinkHarness {
        connectionId++
        wireUp = true
        desktop(desktop.accept(connectionId, now))
        phone(if (connectionId == 1) phone.start(now) else phone.reconnect(now))
        return this
    }

    /** Drops the connection without a goodbye. */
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

    /** Runs the whole pairing, to the first listing. */
    fun pair(items: List<com.passmanager.link.wire.Item>): LinkHarness {
        connect()
        val code = phoneSaid<PhoneLink.Output.ShowCode>().single().code
        desktop(desktop.enterCode(code, now))
        phone(phone.confirmSas(now))
        phone(phone.provideItems(items, now))
        return this
    }
}
