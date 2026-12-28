package dev.bookkeeper.android.core.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun enqueueBookDownload(
        bookId: String,
        fileId: String,
        sha256: String,
        format: String,
        cleanPdf: Boolean = false,
    ) {
        val request = OneTimeWorkRequestBuilder<BookDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    BookDownloadWorker.KEY_BOOK_ID to bookId,
                    BookDownloadWorker.KEY_FILE_ID to fileId,
                    BookDownloadWorker.KEY_SHA256 to sha256,
                    BookDownloadWorker.KEY_FORMAT to format,
                    BookDownloadWorker.KEY_CLEAN_PDF to cleanPdf,
                )
            )
            .build()

        workManager.enqueueUniqueWork(
            downloadWorkName(bookId),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun observeBookDownload(bookId: String): Flow<WorkInfo?> =
        workManager.getWorkInfosForUniqueWorkFlow(downloadWorkName(bookId))
            .map { it.firstOrNull() }

    fun enqueueReadingSync() {
        val request = OneTimeWorkRequestBuilder<ReadingSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        workManager.enqueueUniqueWork(
            READING_SYNC_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun downloadWorkName(bookId: String): String = "book_download_$bookId"

    private companion object {
        const val READING_SYNC_WORK_NAME = "reading_state_sync"
    }
}
