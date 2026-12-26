package com.passmanager.desktop.safe

import com.passmanager.desktop.tools.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * R-VAULT-13 on the desktop. The create and change prompts read the core's rule; a passphrase
 * that gets past a prompt anyway is refused by the core, and the vault stays as it was.
 */
class PassphraseFloorTest {

    private val fourteen = "fourteen chars"

    @Test
    fun `R-VAULT-13 create leaves the desktop vault empty when the passphrase has 14 characters`() {
        val store = Fixtures.MemoryVaultStore()
        val vault = Fixtures.holder(store)
        vault.unlocking.create(fourteen)
        assertEquals(SafeModel.Phase.Empty, vault.phase)
    }

    @Test
    fun `R-VAULT-13 create writes no file when the passphrase has 14 characters`() {
        val store = Fixtures.MemoryVaultStore()
        Fixtures.holder(store).unlocking.create(fourteen)
        assertNull(store.bytes)
    }
}
