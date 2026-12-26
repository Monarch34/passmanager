package com.passmanager.kit

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

/**
 * Copies bytes between Kotlin and Swift whole. Indexing a `KotlinByteArray` from Swift is one
 * Objective-C call per byte, millions for an attachment.
 */
@OptIn(ExperimentalForeignApi::class)
object Bytes {

    /** A copy Swift owns. It has to be a copy: the array may move once the pin ends. */
    fun toData(bytes: ByteArray): NSData {
        if (bytes.isEmpty()) return NSData()
        return bytes.usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
        }
    }

    /** A copy Kotlin owns. */
    fun fromData(data: NSData): ByteArray {
        val size = data.length.toInt()
        if (size == 0) return ByteArray(0)
        val out = ByteArray(size)
        out.usePinned { pinned -> memcpy(pinned.addressOf(0), data.bytes, data.length) }
        return out
    }
}
