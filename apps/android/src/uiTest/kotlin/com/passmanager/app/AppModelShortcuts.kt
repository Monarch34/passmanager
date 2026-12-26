package com.passmanager.app

import android.net.Uri
import com.passmanager.crypto.Secret
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.Attachment

// What the tests read and do, said once, through the feature that owns it. The application
// reaches these through the holder [Root] gives each screen; a test drives the whole wiring.

internal val AppModel.items: List<VaultItem> get() = itemsModel.items

internal var AppModel.query: String
    get() = itemsModel.search.query
    set(value) {
        itemsModel.search.query = value
    }

/** The one failure line: every feature's holder reads the same one. */
internal val AppModel.failure: String? get() = itemsModel.failureMessage

internal val AppModel.busy: Boolean get() = unlockModel.busy || settingsModel.busy

internal fun AppModel.create(passphrase: String) = unlockModel.create(passphrase)
internal fun AppModel.unlock(passphrase: String) = unlockModel.unlock(passphrase)
internal fun AppModel.save(item: VaultItem) = itemsModel.save(item)
internal fun AppModel.delete(id: ItemId) = itemsModel.delete(id)
internal fun AppModel.item(id: String): VaultItem? = itemsModel.item(id)

internal fun AppModel.attachments(item: VaultItem, show: (List<Attachment>) -> Unit) =
    itemsModel.attachments(item, show)

internal fun AppModel.attach(item: VaultItem, uri: Uri, onDone: () -> Unit = {}) =
    itemsModel.attach(item, uri, onDone)

internal fun AppModel.openAttachment(id: String): Secret? = itemsModel.openAttachment(id)

internal fun AppModel.attachBytes(item: VaultItem, filename: String, mimeType: String, bytes: ByteArray) =
    itemsModel.attachBytes(item, filename, mimeType, bytes)
