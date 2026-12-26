package com.passmanager.data

import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * Forces [directory]'s entries, so a rename in it survives a power failure and not just the
 * renamed file's contents.
 *
 * Through `Os.open`, because Java cannot do it: a directory opened as a `FileInputStream`
 * or `FileOutputStream` throws "Is a directory" on every Android filesystem, so the
 * obvious-looking version of this method would be a durability guarantee that never once
 * executed.
 *
 * Failures are swallowed deliberately. The file has already been written and renamed by
 * this point; refusing the whole save because a durability hint was rejected would turn
 * a weaker guarantee into no save at all.
 */
internal fun syncDirectory(directory: File) {
    runCatching {
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    }
}
