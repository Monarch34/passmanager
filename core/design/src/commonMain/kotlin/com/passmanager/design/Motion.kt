package com.passmanager.design

/**
 * Durations, in milliseconds. Nothing animates while the screen waits for the user, and locking is never animated: a
 * transition would keep the vault on screen while it runs.
 */
public object Motion {

    /** A change in place: a glyph, a colour, a chip. */
    public const val QUICK_MS: Int = 120

    /** Something arriving: a screen, a sheet. */
    public const val STANDARD_MS: Int = 200

    /** Something leaving. */
    public const val EXIT_MS: Int = 150

    /** After a refused passphrase. */
    public const val SHAKE_MS: Int = 250

    public const val MAX_MS: Int = 250
}
