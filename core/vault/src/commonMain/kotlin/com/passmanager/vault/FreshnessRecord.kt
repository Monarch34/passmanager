package com.passmanager.vault

/**
 * What this device remembers about each vault it has opened: the highest generation it saw
 * (ADR-0014 §3). Kept outside the vault file, so a vault file put back from an older copy
 * cannot also put back what the device remembers, unless whoever did it can roll back the
 * application's own files too, which no application-level record can detect.
 *
 * [vaultId] is [Vault.idOf] the vault's key, hex: stable across passphrase changes, and
 * revealing nothing about the key.
 *
 * A platform keeps it where a backup does not carry it: Android's no-backup directory, a
 * file only its owner can read on the desktop.
 *
 * Neither function throws. The record is a check on top of the vault, not part of it: one
 * that cannot be read answers null, and one that cannot be written stays as it was. A save
 * the vault kept must not be reported as lost because the number beside it was not updated,
 * and Swift, which implements this in F7, cannot throw through a Kotlin interface.
 */
public interface FreshnessRecord {
    /** The generation last recorded for [vaultId], or null if none was, or it cannot be read. */
    public fun highest(vaultId: String): Long?

    /** Replaces what is remembered for [vaultId], if it can; a failure leaves the old number. */
    public fun record(vaultId: String, generation: Long)
}
