package dev.bookkeeper.android.core.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.bookkeeper.android.core.database.dao.AnnotationDao
import dev.bookkeeper.android.core.database.dao.BookmarkDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.NormalizedRect
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.AnnotationPosition
import dev.bookkeeper.android.core.network.generated.models.CreateAnnotationInput
import dev.bookkeeper.android.core.network.generated.models.CreateBookmarkInput
import dev.bookkeeper.android.core.network.generated.models.Rect
import dev.bookkeeper.android.core.network.generated.models.UpsertReadingProgressInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

@HiltWorker
class ReadingSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val api: DefaultApi,
    private val progressDao: ReadingProgressDao,
    private val bookmarkDao: BookmarkDao,
    private val annotationDao: AnnotationDao,
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        var hadTransientFailure = false

        // 1. Sync pending reading progress
        for (item in progressDao.getPendingSync()) {
            try {
                val statusEnum = when (item.status.lowercase()) {
                    "finished" -> UpsertReadingProgressInput.Status.FINISHED
                    "unread" -> UpsertReadingProgressInput.Status.UNREAD
                    else -> UpsertReadingProgressInput.Status.READING
                }
                val resp = api.upsertReadingProgress(
                    id = UUID.fromString(item.bookId),
                    upsertReadingProgressInput = UpsertReadingProgressInput(
                        location = item.location,
                        page = item.page,
                        progress = item.progress,
                        status = statusEnum,
                    ),
                )
                if (resp.isSuccessful) {
                    progressDao.markSynced(item.bookId)
                } else if (resp.code() in 500..599) {
                    hadTransientFailure = true
                }
            } catch (_: Exception) {
                hadTransientFailure = true
            }
        }

        // 2. Sync pending bookmarks
        for (bm in bookmarkDao.getPendingOperations()) {
            try {
                val bookUuid = UUID.fromString(bm.bookId)
                if (bm.pendingDelete) {
                    val resp = api.deleteBookmark(bookUuid, UUID.fromString(bm.id))
                    if (resp.isSuccessful || resp.code() == 404) {
                        bookmarkDao.deleteById(bm.id)
                    } else if (resp.code() in 500..599) {
                        hadTransientFailure = true
                    }
                } else if (bm.pendingSync) {
                    val resp = api.createBookmark(
                        id = bookUuid,
                        createBookmarkInput = CreateBookmarkInput(
                            location = bm.location,
                            page = bm.page,
                            label = bm.label,
                        ),
                    )
                    val created = resp.body()
                    if (resp.isSuccessful && created != null) {
                        bookmarkDao.deleteById(bm.id)
                        bookmarkDao.upsert(
                            bm.copy(
                                id = created.id.toString(),
                                createdAt = created.createdAt,
                                pendingSync = false,
                            )
                        )
                    } else if (resp.code() in 500..599) {
                        hadTransientFailure = true
                    }
                }
            } catch (_: Exception) {
                hadTransientFailure = true
            }
        }

        // 3. Sync pending annotations
        for (ann in annotationDao.getPendingOperations()) {
            try {
                val bookUuid = UUID.fromString(ann.bookId)
                if (ann.pendingDelete) {
                    val resp = api.deleteAnnotation(bookUuid, UUID.fromString(ann.id))
                    if (resp.isSuccessful || resp.code() == 404) {
                        annotationDao.deleteById(ann.id)
                    } else if (resp.code() in 500..599) {
                        hadTransientFailure = true
                    }
                } else if (ann.pendingSync) {
                    val rects = ann.rectsJson?.let { raw ->
                        runCatching { json.decodeFromString<List<NormalizedRect>>(raw) }.getOrNull()
                    }
                    val position = rects?.takeIf { it.isNotEmpty() }?.let { list ->
                        AnnotationPosition(
                            rects = list.map { r ->
                                Rect(x = r.x, y = r.y, width = r.width, height = r.height)
                            }
                        )
                    }
                    val resp = api.createAnnotation(
                        id = bookUuid,
                        createAnnotationInput = CreateAnnotationInput(
                            location = ann.location,
                            page = ann.page,
                            quote = ann.quote,
                            note = ann.note,
                            color = ann.color,
                            position = position,
                        ),
                    )
                    val created = resp.body()
                    if (resp.isSuccessful && created != null) {
                        annotationDao.deleteById(ann.id)
                        annotationDao.upsert(
                            ann.copy(
                                id = created.id.toString(),
                                createdAt = created.createdAt,
                                updatedAt = created.updatedAt,
                                pendingSync = false,
                            )
                        )
                    } else if (resp.code() in 500..599) {
                        hadTransientFailure = true
                    }
                }
            } catch (_: Exception) {
                hadTransientFailure = true
            }
        }

        if (hadTransientFailure) Result.retry() else Result.success()
    }
}
