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

sealed interface InstanceClaim {
    class First(val instance: SingleInstance) : InstanceClaim

    /** It has been asked to show its window. */
    data object AlreadyRunning : InstanceClaim
}

/**
 * One running copy per data directory. The claim is an OS lock on `instance.lock`, which the OS drops if the process
 * dies. A later launch asks for the window through an empty `req-show` file, not a socket: only `link/` uses the network.
 */
class SingleInstance private constructor(
    private val directory: File,
    private val channel: FileChannel,
    private val held: FileLock,
) : AutoCloseable {

    /** Calls [onShow] on a background thread each time a later launch asks, and at once if one already has. Close to stop. */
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
                    // The file is the request, not the event: one taken above must not show the window twice.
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
                // Held by this same process.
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
