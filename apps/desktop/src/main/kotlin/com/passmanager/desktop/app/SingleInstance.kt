package com.passmanager.desktop.app

import com.passmanager.desktop.data.createOwnerOnlyIfMissing
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds
import kotlin.concurrent.thread

/** Whether this launch is the one that runs (ADR-0006 §5). */
sealed interface InstanceClaim {
    class First(val instance: SingleInstance) : InstanceClaim

    /** Another launch holds the data directory; it has been asked to show its window. */
    data object AlreadyRunning : InstanceClaim
}

/**
 * The desktop runs once per data directory, as most desktop applications do. A second launch
 * opens no window: it asks the running one to come to the front, and exits.
 *
 * The claim is an OS lock on `instance.lock`, held for the life of the process; the OS drops
 * it when the process dies, so a crash never leaves the application unable to start. The ask
 * is an empty `req-show` file the running instance watches for — a file, not a socket,
 * because only `link/` opens anything on the network.
 */
class SingleInstance private constructor(
    private val directory: File,
    private val channel: FileChannel,
    private val held: FileLock,
) : AutoCloseable {

    /**
     * Calls [onShow] on a background thread each time a later launch asks for the window, and
     * once now if one asked while this instance was starting. Close the result to stop.
     */
    fun watchShowRequests(onShow: () -> Unit): AutoCloseable {
        val watcher = FileSystems.getDefault().newWatchService()
        directory.toPath().register(watcher, StandardWatchEventKinds.ENTRY_CREATE)
        thread(isDaemon = true, name = "show-requests") {
            try {
                if (takeRequest()) onShow()
                while (true) {
                    val key = watcher.take()
                    val asked = key.pollEvents().any { (it.context() as? Path)?.toString() == RequestName }
                    key.reset()
                    // The file, not the event, is the request: one already taken above must not
                    // show the window twice.
                    if (asked && takeRequest()) onShow()
                }
            } catch (_: ClosedWatchServiceException) {
                // Closed by the caller: the window is going away.
            } catch (_: InterruptedException) {
                // The application is exiting.
            }
        }
        return watcher
    }

    private fun takeRequest(): Boolean = File(directory, RequestName).delete()

    /** Not needed on exit: the OS releases the lock with the process. */
    override fun close() {
        held.release()
        channel.close()
    }

    companion object {
        private const val LockName = "instance.lock"
        private const val RequestName = "req-show"

        fun claim(directory: File): InstanceClaim {
            directory.mkdirs()
            val lockFile = File(directory, LockName)
            createOwnerOnlyIfMissing(lockFile)
            val channel = FileChannel.open(lockFile.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
            val held = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                // Held by this same process: as much a running instance as another process.
                null
            } catch (e: IOException) {
                channel.close()
                throw e
            }
            if (held == null) {
                channel.close()
                createOwnerOnlyIfMissing(File(directory, RequestName))
                return InstanceClaim.AlreadyRunning
            }
            // Left by a launch the previous instance never answered.
            File(directory, RequestName).delete()
            return InstanceClaim.First(SingleInstance(directory, channel, held))
        }
    }
}
