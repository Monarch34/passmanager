package com.passmanager.link

/** Every timer and cap of the two state machines; ADR-0001 argues for the defaults. */
public data class LinkSettings(
    public val heartbeatMs: Long = 10_000,
    /**
     * How long one ping may go unanswered. Android may cut a sleeping phone's network before it can say it locked, so
     * `heartbeatMs + pongTimeoutMs` bounds how long the desktop shows a locked phone's entries.
     */
    public val pongTimeoutMs: Long = 5_000,
    /** Pings the phone misses before it takes the connection for lost, by the time between them that the desktop gave. */
    public val missedHeartbeats: Int = 5,
    public val idleMs: Long = 10 * 60_000,
    public val absoluteMs: Long = 8 * 3_600_000,
    /** The phone's page size, and the most the desktop accepts in a page. */
    public val itemsPerPage: Int = 100,
    public val maxItems: Int = 10_000,
    /** From accept to a complete handshake. */
    public val handshakeDeadlineMs: Long = 2_000,
    /** From a complete handshake to `Hello`. */
    public val helloDeadlineMs: Long = 5_000,
    /** How long the phone's code stays valid. */
    public val codeValidityMs: Long = 60_000,
    public val codeAttempts: Int = 3,
    public val confirmDeadlineMs: Long = 60_000,
    /** Connections without a session that the desktop holds at once. */
    public val maxPendingConnections: Int = 4,
    /** Handshakes one QR may serve before it is replaced. */
    public val maxHandshakesPerQr: Int = 16,
    public val qrLifetimeMs: Long = 5 * 60_000,
    public val resumeWindowMs: Long = 60_000,
    /** Whole entries count too. */
    public val maxPasswordsPerSession: Int = 20,
    public val passwordCooldownMs: Long = 10_000,
    public val listCooldownMs: Long = 2_000,
    public val approvalTimeoutMs: Long = 30_000,
)
