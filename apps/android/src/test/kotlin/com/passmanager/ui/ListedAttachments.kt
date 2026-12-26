package com.passmanager.ui

import com.passmanager.app.AppModel
import com.passmanager.app.attachments
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.Attachment

/** The attachments the model lists for [item]; for a model whose worker runs at once. */
internal fun AppModel.listedAttachments(item: VaultItem): List<Attachment> {
    var listed = emptyList<Attachment>()
    attachments(item) { listed = it }
    return listed
}
