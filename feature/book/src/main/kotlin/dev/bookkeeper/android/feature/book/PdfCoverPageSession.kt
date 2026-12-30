package dev.bookkeeper.android.feature.book

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction for a read-only PDF session used to preview pages and export a selected page as a
 * JPEG cover image. Never mutates the underlying PDF file.
 */
interface CoverPageDocument : Closeable {
    val pageCount: Int
    suspend fun renderPreview(pageNumber: Int, targetWidthPx: Int = PREVIEW_TARGET_WIDTH_PX): Bitmap?
    suspend fun renderCoverJpegBytes(
        pageNumber: Int,
        exportWidthPx: Int = COVER_EXPORT_WIDTH_PX,
        quality: Int = COVER_JPEG_QUALITY,
    ): ByteArray?

    companion object {
        const val PREVIEW_TARGET_WIDTH_PX = 720
        const val COVER_EXPORT_WIDTH_PX = 900
        const val COVER_JPEG_QUALITY = 92
    }
}

/**
 * Factory for opening [CoverPageDocument] instances and allocating temporary preview cache files.
 */
@Singleton
class PdfCoverPageSessionFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun tempPreviewFile(bookId: String): File =
        File(context.cacheDir, "cover-preview-$bookId.pdf")

    suspend fun open(file: File, deleteOnClose: Boolean): CoverPageDocument =
        withContext(Dispatchers.IO) {
            PdfCoverPageSession(file = file, deleteOnClose = deleteOnClose)
        }
}

/**
 * Thread-safe, read-only wrapper around Android's built-in [PdfRenderer] for choosing a book cover
 * page without pulling heavy reader dependencies into `feature/book`.
 */
private class PdfCoverPageSession(
    private val file: File,
    private val deleteOnClose: Boolean,
) : CoverPageDocument {

    private val descriptor: ParcelFileDescriptor =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(descriptor)
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    override val pageCount: Int = renderer.pageCount

    override suspend fun renderPreview(pageNumber: Int, targetWidthPx: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val pageIndex = pageNumber - 1
            if (closed || pageIndex !in 0 until pageCount || targetWidthPx <= 0) {
                return@withContext null
            }
            mutex.withLock {
                if (closed) return@withLock null
                renderPageBitmapLocked(pageIndex, targetWidthPx)
            }
        }

    override suspend fun renderCoverJpegBytes(
        pageNumber: Int,
        exportWidthPx: Int,
        quality: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val pageIndex = pageNumber - 1
        if (closed || pageIndex !in 0 until pageCount || exportWidthPx <= 0) {
            return@withContext null
        }
        val bitmap = mutex.withLock {
            if (closed) return@withLock null
            renderPageBitmapLocked(pageIndex, exportWidthPx)
        } ?: return@withContext null

        try {
            ByteArrayOutputStream().use { output ->
                val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                if (!ok) null else output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun renderPageBitmapLocked(pageIndex: Int, targetWidthPx: Int): Bitmap {
        renderer.openPage(pageIndex).use { page ->
            val clampedWidth = targetWidthPx.coerceIn(240, 1600)
            val aspectRatio = if (page.width > 0) {
                page.height.toFloat() / page.width.toFloat()
            } else {
                1.5f
            }
            val targetHeight = (clampedWidth * aspectRatio).toInt().coerceAtLeast(1)
            val bitmap = createBitmap(clampedWidth, targetHeight)
            Canvas(bitmap).drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
        if (deleteOnClose) {
            runCatching { file.delete() }
        }
    }
}
