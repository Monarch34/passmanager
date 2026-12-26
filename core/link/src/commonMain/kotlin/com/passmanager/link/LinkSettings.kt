package com.passmanager.link

/**
 * Every timer and cap the two state machines apply, in one place, with defaults that are
 * the ones ADR-0001 argues for. Tests shorten them; the desktop sets the idle timeout from its
 * auto-lock setting and leaves the rest.
 *
 * Milliseconds throughout, because the machines are driven by a clock the application
 * passes in and `System.currentTimeMillis` is what both platforms have.
 */
public data class LinkSettings(
    /** How often the desktop pings while a session is ready. */
    public val heartbeatMs: Long = 10_000,
    /**
     * How long the desktop waits for the `Pong` to one ping before it treats the connection
     * as dead, forgets the list and waits for a resume. A phone whose screen goes off often
     * cannot say it locked — Android cuts its network first — so this bounds how long the
     * desktop shows a locked phone's entries: `heartbeatMs + pongTimeoutMs` at most.
     */
    public val pongTimeoutMs: Long = 5_000,
    /** A session with no request ends after this long. */
    public val idleMs: Long = 10 * 60_000,
    /** A session ends after this long regardless. */
    public val absoluteMs: Long = 8 * 3_600_000,
    /** Items per page of the entry list, and the desktop's cap on what it accepts. */
    public val itemsPerPage: Int = 100,
    /** The most entries a phone may send in one listing. */
    public val maxItems: Int = 10_000,
    /** From accept to a complete handshake. */
    public val handshakeDeadlineMs: Long = 2_000,
    /** From a complete handshake to `Hello`. */
    public val helloDeadlineMs: Long = 5_000,
    /** How long the phone's code stays valid, and how long the desktop waits for it to be typed. */
    public val codeValidityMs: Long = 60_000,
    public val codeAttempts: Int = 3,
    /** How long the phone waits for the user to confirm the SAS. */
    public val confirmDeadlineMs: Long = 60_000,
    /** Unauthenticated connections the desktop holds at once. */
    public val maxPendingConnections: Int = 4,
    /** Handshakes one QR may serve before it is rotated. */
    public val maxHandshakesPerQr: Int = 16,
    public val qrLifetimeMs: Long = 5 * 60_000,
    /** After a drop, how long a session may be resumed. */
    public val resumeWindowMs: Long = 60_000,
    /** Passwords one session may hand over. */
    public val maxPasswordsPerSession: Int = 20,
    /** The phone refuses a second password sooner than this after the last. */
    public val passwordCooldownMs: Long = 10_000,
    /** The phone refuses a second listing sooner than this after the last. */
    public val listCooldownMs: Long = 2_000,
    /** How long an approval sheet waits before the request is denied. */
    public val approvalTimeoutMs: Long = 30_000,
)
