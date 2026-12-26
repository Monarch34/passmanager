package com.passmanager.design

/**
 * How long anything is allowed to move, in milliseconds.
 *
 * Short on purpose. Motion here is for continuity — this screen came from that one, this value
 * just changed — and never for decoration. Three rules go with these numbers and matter more
 * than the numbers do:
 *
 * - **Nothing animates at rest.** No shimmer, no pulse, no looping progress on a screen that is
 *   waiting for the user rather than for work. An animation with no last frame is a frame drawn
 *   every sixteen milliseconds for as long as the vault is open.
 * - **Locking is never animated.** The lock screen cuts in. A transition would leave the vault
 *   on screen, half-faded, for exactly as long as the transition lasts.
 * - **One at a time.** Two things moving at once read as one thing stuttering.
 */
public object Motion {

    /** A glyph swapping for another, a colour changing, a chip selecting. */
    public const val QUICK_MS: Int = 120

    /** A screen replacing another, a sheet arriving. */
    public const val STANDARD_MS: Int = 200

    /** Anything leaving. Shorter than its arrival, so the screen never looks empty. */
    public const val EXIT_MS: Int = 150

    /** The shake after a passphrase is refused. */
    public const val SHAKE_MS: Int = 250

    /** Nothing may take longer than this. */
    public const val MAX_MS: Int = 250
}
