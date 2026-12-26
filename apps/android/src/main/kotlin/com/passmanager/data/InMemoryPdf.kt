package com.passmanager.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * A PDF rendered from memory: the decrypted bytes never reach the filesystem. [PdfRenderer] wants a
 * seekable descriptor, and `memfd_create` gives one without a file.
 */
class InMemoryPdf private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {

    /** A document may have exactly one page open at a time, so rendering is serialised. */
    private val oneAtATime = Mutex()

    private var closed = false

    /** Zero once closed: pages are still being laid out as the vault locks, and `PdfRenderer` then throws. */
    val pageCount: Int get() = if (closed) 0 else renderer.pageCount

    /** One page at [widthPx], on white: a page has no background of its own, and would be black on a dark theme. */
    suspend fun render(index: Int, widthPx: Int): Bitmap? = oneAtATime.withLock {
        if (closed) return@withLock null
        runCatching {
            renderer.openPage(index).use { page ->
                val height = (widthPx.toLong() * page.height / page.width)
                    .toInt().coerceIn(1, 8192)
                val bitmap = createBitmap(widthPx, height)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }.getOrNull()
    }

    /**
     * The [width] by [height] pixels at [left], [top] of the page as it would be drawn [pageWidthPx] wide.
     * For a page looked at closely, which would take too much memory whole.
     */
    suspend fun renderPart(index: Int, pageWidthPx: Int, left: Int, top: Int, width: Int, height: Int): Bitmap? =
        oneAtATime.withLock {
            if (closed || width <= 0 || height <= 0) return@withLock null
            try {
                renderer.openPage(index).use { page ->
                    val scale = pageWidthPx.toFloat() / page.width
                    val bitmap = createBitmap(width, height)
                    bitmap.eraseColor(Color.WHITE)
                    val transform = Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(-left.toFloat(), -top.toFloat())
                    }
                    page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            } catch (_: IllegalStateException) {
                // The document closed under the viewer, which happens when the vault locks.
                null
            } catch (_: IllegalArgumentException) {
                // A page this document does not have.
                null
            }
        }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }

    companion object {
        /** Null when the platform gives no anonymous memory, never a file instead, or will not open the bytes. */
        fun open(bytes: ByteArray): InMemoryPdf? {
            val memory = runCatching { Os.memfd_create("pm-attachment", 0) }.getOrNull() ?: return null
            val descriptor = try {
                val buffer = ByteBuffer.wrap(bytes)
                // Os.write is not obliged to take everything in one call.
                while (buffer.hasRemaining()) {
                    if (Os.write(memory, buffer) <= 0) return null
                }
                Os.lseek(memory, 0, OsConstants.SEEK_SET)
                ParcelFileDescriptor.dup(memory)
            } catch (error: Throwable) {
                return null
            } finally {
                runCatching { Os.close(memory) }
            }

            return runCatching { InMemoryPdf(descriptor, PdfRenderer(descriptor)) }
                .getOrElse {
                    runCatching { descriptor.close() }
                    null
                }
        }
    }
}
