package com.passmanager.data

import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * Makes a rename in [directory] survive a power failure. Through `Os.open`, because a Java stream cannot
 * open a directory. A failure is ignored: the file is in place already, and refusing the save would be worse.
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
