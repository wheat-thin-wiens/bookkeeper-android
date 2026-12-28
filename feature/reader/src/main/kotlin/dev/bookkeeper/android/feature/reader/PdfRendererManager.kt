package dev.bookkeeper.android.feature.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * Thread-safe, LRU-cached wrapper around Android's native [PdfRenderer].
 * Renders crisp ARGB_8888 bitmaps for smooth scrolling and pinch-to-zoom without
 * mutating the underlying PDF file.
 */
class PdfRendererManager(file: File) : Closeable {
    private val descriptor: ParcelFileDescriptor =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(descriptor)
    private val mutex = Mutex()

    val pageCount: Int = renderer.pageCount

    // Cache up to ~48 MB of rendered page bitmaps
    private val bitmapCache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val aspectRatios = HashMap<Int, Float>()

    suspend fun getPageAspectRatio(pageIndex: Int): Float = withContext(Dispatchers.IO) {
        aspectRatios[pageIndex]?.let { return@withContext it }
        mutex.withLock {
            aspectRatios[pageIndex]?.let { return@withLock it }
            if (pageIndex !in 0 until pageCount) return@withLock 0.707f
            renderer.openPage(pageIndex).use { page ->
                val ratio = if (page.height > 0) page.width.toFloat() / page.height.toFloat() else 0.707f
                aspectRatios[pageIndex] = ratio
                ratio
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (pageIndex !in 0 until pageCount || targetWidthPx <= 0) return@withContext null
        val clampedWidth = targetWidthPx.coerceIn(320, 2600)
        val cacheKey = "${pageIndex}_$clampedWidth"
        bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

        mutex.withLock {
            bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withLock it }
            renderer.openPage(pageIndex).use { page ->
                val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
                val targetHeight = (clampedWidth * ratio).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(clampedWidth, targetHeight, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmapCache.put(cacheKey, bitmap)
                bitmap
            }
        }
    }

    override fun close() {
        bitmapCache.evictAll()
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }
}
