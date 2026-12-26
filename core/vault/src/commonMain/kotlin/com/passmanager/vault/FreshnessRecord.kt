package com.passmanager.vault

/**
 * The highest generation this device has seen of each vault (ADR-0014 §3), so that an older file put
 * back is noticed. Kept outside the vault file and outside backups, or it would be put back too.
 *
 * `vaultId` is [Vault.idOf] the vault's key; it stays across passphrase changes.
 *
 * Neither function may throw: a save that worked must not fail over this number, and Swift cannot
 * throw through a Kotlin interface.
 */
public interface FreshnessRecord {
    /** Null if nothing was recorded, or it cannot be read. */
    public fun highest(vaultId: String): Long?

    /** A failure leaves the old number. */
    public fun record(vaultId: String, generation: Long)
}
