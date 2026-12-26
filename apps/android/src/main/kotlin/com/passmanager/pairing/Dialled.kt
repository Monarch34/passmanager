package com.passmanager.pairing

import java.net.Socket

/** How one attempt to reach the desktop turned out. */
internal sealed interface Dialled {

    /** [socket] is connected and belongs to whoever receives this. */
    class Connected(val socket: Socket) : Dialled

    /** There is no socket, and what is known about why. */
    enum class Failed : Dialled {
        /** No network the desktop is on, or nothing there that answered. */
        NoAnswer,

        /** A VPN on this phone that applications may not go around. */
        Vpn,

        /** Android's "Block connections without VPN": only the VPN's own traffic leaves this phone, even while the VPN is off. */
        OnlyThroughVpn,
    }
}
