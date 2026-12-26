package com.passmanager.design

/**
 * A size as a person reads one: `1 byte`, `4.5 KB`, `12 MB`.
 *
 * A tenth is written below ten and only when there is one. It is rounded down, as a limit has to be:
 * a file refused for being over 5 MB is not said to be 5 MB. The unit never starts a line of its own.
 */
public fun readableSize(bytes: Long): String {
    if (bytes < Step) return "$bytes\u00A0${if (bytes == 1L) "byte" else "bytes"}"
    val mega = bytes >= Step * Step
    val tenths = bytes * 10 / if (mega) Step * Step else Step
    val tenth = tenths % 10
    val number = if (tenths < 100 && tenth != 0L) "${tenths / 10}.$tenth" else "${tenths / 10}"
    return "$number\u00A0${if (mega) "MB" else "KB"}"
}

private const val Step = 1024L
