package com.passmanager.flows

import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import kotlin.test.Test

private const val TestPassphrase = "correct horse battery staple"
private const val WrongPassphrase = "wrong horse battery staple"

abstract class VaultFlows {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun R_FLOW_01_an_item_added_to_a_new_vault_is_there_after_lock_and_unlock() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("GitHub")
        app.edit.username("ayse")
        app.edit.password("test-pass-01")
        app.edit.save()

        app.list.showsItem("GitHub")
        app.list.lock()
        app.unlock.unlock(TestPassphrase)
        app.list.showsItem("GitHub")
    }

    @Test
    fun R_FLOW_02_a_wrong_passphrase_leaves_the_vault_locked_and_says_so() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.lock()
        app.unlock.unlockFails(WrongPassphrase)
        app.unlock.saysWrongPassphrase()
    }

    @Test
    fun R_FLOW_03_a_deleted_item_is_still_gone_after_lock_and_unlock() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("GitHub")
        app.edit.password("test-pass-01")
        app.edit.save()
        app.list.showsItem("GitHub")

        app.list.open("GitHub")
        app.detail.delete()
        app.list.showsNoItem("GitHub")

        app.list.lock()
        app.unlock.unlock(TestPassphrase)
        app.list.showsNoItem("GitHub")
    }

    @Test
    fun R_VAULT_01_only_the_right_passphrase_opens_the_vault_from_the_lock_screen() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("GitHub")
        app.edit.password("test-pass-01")
        app.edit.save()
        app.list.lock()

        app.unlock.unlockFails(WrongPassphrase)
        app.unlock.saysWrongPassphrase()
        app.list.showsNoItem("GitHub")

        app.unlock.unlock(TestPassphrase)
        app.list.showsItem("GitHub")
    }

    @Test
    fun R_VAULT_19_a_damaged_vault_file_opens_from_its_second_copy_and_says_so_once() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("GitHub")
        app.edit.password("test-pass-01")
        app.edit.save()
        app.list.showsItem("GitHub")
        app.list.lock()

        app.damageVaultFile()
        app.unlock.unlockFails(WrongPassphrase)
        app.unlock.unlock(TestPassphrase)
        app.list.showsItem("GitHub")
        app.list.saysSecondCopyWasOpened()

        app.list.lock()
        app.unlock.unlock(TestPassphrase)
        app.list.showsItem("GitHub")
        app.list.saysNothingOfTheSecondCopy()
    }

    @Test
    fun R_SEARCH_01_searching_sisli_on_the_list_finds_Sisli() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.title("Şişli")
        app.edit.password("test-pass-01")
        app.edit.save()
        app.list.add()
        app.edit.title("Kadıköy")
        app.edit.password("test-pass-02")
        app.edit.save()

        app.list.search("sisli")
        app.list.showsItem("Şişli")
        app.list.showsNoItem("Kadıköy")
    }

    @Test
    fun R_CARD_01_a_card_edited_on_screen_keeps_its_colour_and_apps() {
        val app = AppHost(rule).apply { launch() }

        app.unlock.create(TestPassphrase)
        app.list.add()
        app.edit.kind("Card")
        app.edit.title("Personal Visa")
        app.edit.cardholder("AYSE YILMAZ")
        app.edit.cardNumber("4111111111111111")
        app.edit.cardExpiry("1229")
        app.edit.cardColour(4)
        app.edit.linkApp("Netflix")
        app.edit.linkApp("Spotify")
        app.edit.save()

        app.list.open("Personal Visa")
        app.detail.edit()
        app.edit.cardholder("AYSE KAYA")
        app.edit.save()
        app.detail.back()

        app.list.lock()
        app.unlock.unlock(TestPassphrase)
        app.list.open("Personal Visa")
        app.detail.edit()
        app.edit.showsCardholder("AYSE KAYA")
        app.edit.showsCardColour(4)
        app.edit.showsLinkedApp("Netflix")
        app.edit.showsLinkedApp("Spotify")
    }
}
