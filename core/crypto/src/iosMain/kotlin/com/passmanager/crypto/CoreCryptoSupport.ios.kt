package com.passmanager.crypto

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

/**
 * Pins the array while C code uses it. An empty array has no address to take, so a placeholder
 * stands in; the length passed with it is zero.
 */
@OptIn(ExperimentalForeignApi::class)
internal inline fun <R> ByteArray.usePointer(block: (CPointer<ByteVar>) -> R): R {
    val storage = if (isEmpty()) EmptyPlaceholder else this
    return storage.usePinned { block(it.addressOf(0)) }
}

/** Only ever passed with a length of zero. */
@PublishedApi
internal val EmptyPlaceholder: ByteArray = ByteArray(1)
