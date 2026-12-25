package `in`.ac.soet.connect.viewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.roundToInt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Single-thread-confined owner of a platform [PdfRenderer].
 *
 * Every renderer/page operation runs on one dedicated executor thread so PdfRenderer and its
 * pages are never accessed concurrently. Pages are rendered lazily at a bounded viewport-based
 * resolution with a byte-bounded LRU cache; pages are always closed after rendering. [close]
 * posts the shutdown onto the same executor so it cannot race an in-flight render.
 */
class PdfRendererController(private val file: File) : Closeable {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "soet-pdf-render").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pageCountValue: Int? = null
    private var closed = false

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun pageCount(): Int = withContext(dispatcher) {
        ensureOpen()
        pageCountValue ?: throw ViewerParseException("PDF has no pages")
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap = withContext(dispatcher) {
        ensureOpen()
        val pdf = renderer ?: throw ViewerParseException("PDF is not available")
        val count = pageCountValue ?: throw ViewerParseException("PDF has no pages")
        if (index !in 0 until count) {
            throw ViewerParseException("Page out of range")
        }
        val requestedWidth = targetWidthPx.coerceIn(MIN_RENDER_WIDTH, ViewerLimits.MAX_PDF_RENDER_WIDTH)
        val cacheKey = "$index:$requestedWidth"
        cache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { return@withContext it }

        try {
            val page = pdf.openPage(index)
            try {
                val pageWidth = page.width.coerceAtLeast(1)
                val pageHeight = page.height.coerceAtLeast(1)
                val scale = minOf(
                    requestedWidth.toFloat() / pageWidth.toFloat(),
                    ViewerLimits.MAX_PDF_RENDER_WIDTH.toFloat() / pageWidth.toFloat(),
                    ViewerLimits.MAX_PDF_RENDER_HEIGHT.toFloat() / pageHeight.toFloat(),
                ).coerceAtLeast(0.01f)
                val width = (pageWidth * scale).roundToInt()
                    .coerceIn(1, ViewerLimits.MAX_PDF_RENDER_WIDTH)
                val height = (pageHeight * scale).roundToInt()
                    .coerceIn(1, ViewerLimits.MAX_PDF_RENDER_HEIGHT)
                val bitmap = try {
                    createBitmap(width, height)
                } catch (_: OutOfMemoryError) {
                    throw ViewerParseException("PDF page is too large to render")
                }
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                } catch (error: Throwable) {
                    recycleQuietly(bitmap)
                    throw error
                }
                cache.put(cacheKey, bitmap)
                bitmap
            } finally {
                runCatching { page.close() }
            }
        } catch (error: ViewerParseException) {
            throw error
        } catch (_: SecurityException) {
            throw ViewerParseException("PDF is password protected")
        } catch (_: IOException) {
            throw ViewerParseException("PDF page could not be rendered")
        } catch (_: IllegalArgumentException) {
            throw ViewerParseException("PDF page could not be rendered")
        } catch (_: OutOfMemoryError) {
            throw ViewerParseException("PDF page is too large to render")
        }
    }

    private fun ensureOpen() {
        if (closed) throw ViewerParseException("PDF renderer is closed")
        if (renderer != null) return
        try {
            val openedDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor = openedDescriptor
            val openedRenderer = PdfRenderer(openedDescriptor)
            renderer = openedRenderer
            val count = openedRenderer.pageCount
            if (count <= 0) throw ViewerParseException("PDF has no pages")
            pageCountValue = count
        } catch (error: ViewerParseException) {
            closeInternal()
            throw error
        } catch (_: SecurityException) {
            closeInternal()
            throw ViewerParseException("PDF is password protected")
        } catch (_: IOException) {
            closeInternal()
            throw ViewerParseException("PDF could not be opened")
        } catch (_: IllegalArgumentException) {
            closeInternal()
            throw ViewerParseException("PDF could not be opened")
        } catch (_: OutOfMemoryError) {
            closeInternal()
            throw ViewerParseException("PDF could not be opened")
        }
    }

    private fun closeInternal() {
        if (closed) return
        closed = true
        // The controller owns every bitmap in its cache. Once the screen has disposed the
        // controller no Image node references them, so release the native pixel memory eagerly.
        val cachedBitmaps = cache.snapshot().values.toList()
        cache.evictAll()
        cachedBitmaps.forEach(::recycleQuietly)
        runCatching { renderer?.close() }
        renderer = null
        runCatching { descriptor?.close() }
        descriptor = null
        pageCountValue = null
    }

    private fun recycleQuietly(bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            runCatching { bitmap.recycle() }
        }
    }

    override fun close() {
        try {
            executor.execute { closeInternal() }
        } catch (_: RejectedExecutionException) {
            closeInternal()
        }
        runCatching { executor.shutdown() }
    }

    private companion object {
        const val CACHE_BYTES = 24 * 1024 * 1024
        const val MIN_RENDER_WIDTH = 200
    }
}
