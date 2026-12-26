package com.passmanager.desktop.data

import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * Creates [file] readable and writable by its owner alone (`rw-------`) where the filesystem
 * has POSIX permissions. Throws [FileAlreadyExistsException] when it exists.
 */
internal fun createOwnerOnly(file: File) {
    val path = file.toPath()
    try {
        val permissions = PosixFilePermissions.fromString("rw-------")
        Files.createFile(path, PosixFilePermissions.asFileAttribute(permissions))
    } catch (_: UnsupportedOperationException) {
        // Not a POSIX filesystem (Windows). The user's profile directory is already private.
        Files.createFile(path)
    }
}

/** As [createOwnerOnly], for a file that is never deleted and normally already exists. */
internal fun createOwnerOnlyIfMissing(file: File) {
    try {
        createOwnerOnly(file)
    } catch (_: FileAlreadyExistsException) {
        // An existing one is the normal case.
    }
}
