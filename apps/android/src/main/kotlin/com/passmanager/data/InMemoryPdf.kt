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
 * A PDF rendered from memory, with the bytes never reaching the filesystem.
 *
 * ### Why this exists at all
 *
 * [PdfRenderer] takes a file descriptor and nothing else, and the descriptor has to be
 * seekable — it maps the document rather than streaming it, so `createPipe` is not an option.
 * The obvious way to satisfy it is to write the decrypted attachment into the cache directory
 * and hand over a descriptor for that. That would mean a password manager writing the
 * plaintext of a document its owner encrypted onto disk, where it survives a crash, a battery
 * pull, and any deletion that does not overwrite.
 *
 * `memfd_create` gives a descriptor backed by anonymous memory instead. It seeks, it maps,
 * `PdfRenderer` cannot tell the difference, and it has no name in any filesystem: nothing can
 * open it, and it ceases to exist when the last descriptor closes.
 *
 * ### When it fails
 *
 * `memfd_create` is public from Android 11, below this application's floor of 12 (ADR-0011).
 * If the platform still refuses one, there is no way to get a seekable descriptor without
 * touching storage, so [open] returns null and the viewer says it cannot show the document
 * rather than quietly writing it out. Refusing to preview a file is a smaller cost than
 * silently spilling it.
 */
class InMemoryPdf private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {

    /** A document may have exactly one page open at a time, so rendering is serialised. */
    private val oneAtATime = Mutex()

    private var closed = false

    /**
     * Zero once closed, rather than throwing.
     *
     * Locking the vault tears this screen down while the list of pages is still being laid
     * out, and `PdfRenderer` answers any question after `close` by throwing. A closed
     * document having no pages is the truthful answer and the one that does not crash the
     * application on the way to the lock screen.
     */
    val pageCount: Int get() = if (closed) 0 else renderer.pageCount

    /**
     * Draws one page at [widthPx], keeping its proportions.
     *
     * Onto white first: a PDF page's own background is usually nothing at all, and a
     * transparent bitmap composited over a dark theme renders black text on black.
     */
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
     * Draws only part of a page: the [width] by [height] pixels at [left], [top] of the page as it
     * would be drawn [pageWidthPx] wide.
     *
     * For a page looked at closely. Drawing the whole page that large would cost memory in
     * proportion to the square of the zoom, for the sake of the parts that are off the screen.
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
        /**
         * Null when the platform will not give an anonymous-memory file, or when the bytes are not a PDF
         * this platform will open — an encrypted one, or a damaged one.
         */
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
                // The duplicate is the one that is kept; this one has done its job either way.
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
