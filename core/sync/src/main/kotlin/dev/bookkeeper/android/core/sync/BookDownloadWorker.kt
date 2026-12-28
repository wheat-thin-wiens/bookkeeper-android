package dev.bookkeeper.android.core.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.storage.BookFileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileOutputStream

@HiltWorker
class BookDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val okHttpClient: OkHttpClient,
    private val assetUrlProvider: AssetUrlProvider,
    private val bookFileStore: BookFileStore,
    private val downloadedFileDao: DownloadedFileDao,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val bookId = inputData.getString(KEY_BOOK_ID) ?: return@withContext Result.failure()
        val fileId = inputData.getString(KEY_FILE_ID) ?: return@withContext Result.failure()
        val sha256 = inputData.getString(KEY_SHA256) ?: return@withContext Result.failure()
        val format = inputData.getString(KEY_FORMAT) ?: return@withContext Result.failure()
        val cleanPdf = inputData.getBoolean(KEY_CLEAN_PDF, false)

        if (bookFileStore.exists(sha256, format)) {
            val existing = bookFileStore.fileFor(sha256, format)
            downloadedFileDao.upsert(
                DownloadedFileEntity(
                    bookId = bookId,
                    fileId = fileId,
                    sha256 = sha256,
                    format = format,
                    sizeBytes = existing.length(),
                    localPath = existing.absolutePath,
                    downloadedAtEpochMs = System.currentTimeMillis(),
                )
            )
            return@withContext Result.success()
        }

        val url = assetUrlProvider.fileDownloadUrl(bookId, fileId, cleanPdf = cleanPdf)
            ?: return@withContext Result.failure()

        val partialFile = bookFileStore.partialFileFor(sha256, format)
        val existingBytes = if (partialFile.exists()) partialFile.length() else 0L

        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        try {
            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 416) {
                    return@withContext if (response.code in 500..599) Result.retry() else Result.failure()
                }

                val body = response.body ?: return@withContext Result.retry()
                val isPartialResume = response.code == 206 && existingBytes > 0L
                val append = isPartialResume
                val totalBytes = when {
                    isPartialResume -> existingBytes + body.contentLength().coerceAtLeast(0L)
                    else -> body.contentLength()
                }

                var written = if (append) existingBytes else 0L
                var lastReportedPercent = -1

                body.byteStream().use { input ->
                    FileOutputStream(partialFile, append).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            written += read
                            if (totalBytes > 0L) {
                                val percent = ((written * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastReportedPercent) {
                                    lastReportedPercent = percent
                                    setProgress(workDataOf(KEY_PROGRESS to percent))
                                }
                            }
                        }
                    }
                }

                val committed = bookFileStore.commitPartial(sha256, format)
                downloadedFileDao.upsert(
                    DownloadedFileEntity(
                        bookId = bookId,
                        fileId = fileId,
                        sha256 = sha256,
                        format = format,
                        sizeBytes = committed.length(),
                        localPath = committed.absolutePath,
                        etag = response.header("ETag"),
                        downloadedAtEpochMs = System.currentTimeMillis(),
                    )
                )
                Result.success()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_BOOK_ID = "book_id"
        const val KEY_FILE_ID = "file_id"
        const val KEY_SHA256 = "sha256"
        const val KEY_FORMAT = "format"
        const val KEY_CLEAN_PDF = "clean_pdf"
        const val KEY_PROGRESS = "progress"
    }
}
