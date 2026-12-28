package dev.bookkeeper.android.feature.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.database.dao.AnnotationDao
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.BookmarkDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.BookmarkEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.NormalizedRect
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.PdfLayoutMode
import dev.bookkeeper.android.core.storage.ReaderPreferences
import dev.bookkeeper.android.core.storage.ServerConfigStore
import dev.bookkeeper.android.core.sync.SyncScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class ReaderAnnotationUi(
    val entity: AnnotationEntity,
    val rects: List<NormalizedRect>,
)

data class ReaderUiState(
    val book: BookEntity? = null,
    val downloadedFile: DownloadedFileEntity? = null,
    val progress: ReadingProgressEntity? = null,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val annotations: List<ReaderAnnotationUi> = emptyList(),
    val preferences: ReaderPreferences = ReaderPreferences(),
    val isReady: Boolean = false,
)

@HiltViewModel
class ReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: DefaultApi,
    private val bookDao: BookDao,
    private val downloadedFileDao: DownloadedFileDao,
    private val progressDao: ReadingProgressDao,
    private val bookmarkDao: BookmarkDao,
    private val annotationDao: AnnotationDao,
    private val serverConfigStore: ServerConfigStore,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    val bookId: String = checkNotNull(savedStateHandle["bookId"])
    private val json = Json { ignoreUnknownKeys = true }
    private var progressSyncDebounceJob: Job? = null

    private val coreFlow = combine(
        bookDao.observeById(bookId),
        downloadedFileDao.observeByBookId(bookId),
        progressDao.observeByBookId(bookId),
    ) { book, downloaded, progress ->
        Triple(book, downloaded, progress)
    }

    private val readingMetaFlow = combine(
        bookmarkDao.observeByBookId(bookId),
        annotationDao.observeByBookId(bookId),
        serverConfigStore.readerPreferences,
    ) { bookmarks, annotations, prefs ->
        Triple(bookmarks, annotations, prefs)
    }

    val uiState: StateFlow<ReaderUiState> = combine(coreFlow, readingMetaFlow) { core, meta ->
        val parsedAnnotations = meta.second.map { ann ->
            val rects = ann.rectsJson?.let { raw ->
                runCatching { json.decodeFromString<List<NormalizedRect>>(raw) }.getOrDefault(emptyList())
            }.orEmpty()
            ReaderAnnotationUi(entity = ann, rects = rects)
        }
        ReaderUiState(
            book = core.first,
            downloadedFile = core.second,
            progress = core.third,
            bookmarks = meta.first,
            annotations = parsedAnnotations,
            preferences = meta.third,
            isReady = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderUiState())

    init {
        refreshRemoteReadingState()
    }

    private fun refreshRemoteReadingState() {
        viewModelScope.launch {
            val uuid = UUID.fromString(bookId)

            val progResult = safeApiCall { api.getReadingProgress(uuid) }
            if (progResult is ApiResult.Success) {
                val local = progressDao.getByBookId(bookId)
                if (local == null || !local.pendingSync) {
                    val p = progResult.data
                    progressDao.upsert(
                        ReadingProgressEntity(
                            bookId = bookId,
                            location = p.location,
                            page = p.page,
                            progress = p.progress,
                            status = p.status.value,
                            updatedAt = p.updatedAt,
                            pendingSync = false,
                        )
                    )
                }
            }

            val bmResult = safeApiCall { api.listBookmarks(uuid) }
            if (bmResult is ApiResult.Success) {
                bookmarkDao.clearSyncedForBook(bookId)
                bookmarkDao.upsertAll(
                    bmResult.data.items.map { bm ->
                        BookmarkEntity(
                            id = bm.id.toString(),
                            bookId = bookId,
                            location = bm.location,
                            page = bm.page,
                            label = bm.label,
                            createdAt = bm.createdAt,
                            pendingSync = false,
                        )
                    }
                )
            }

            val annResult = safeApiCall { api.listAnnotations(uuid) }
            if (annResult is ApiResult.Success) {
                annotationDao.clearSyncedForBook(bookId)
                annotationDao.upsertAll(
                    annResult.data.items.map { ann ->
                        val rectsJson = ann.position?.rects?.takeIf { it.isNotEmpty() }?.let { rects ->
                            json.encodeToString(
                                rects.map { r ->
                                    NormalizedRect(r.x, r.y, r.width, r.height)
                                }
                            )
                        }
                        AnnotationEntity(
                            id = ann.id.toString(),
                            bookId = bookId,
                            location = ann.location,
                            page = ann.page,
                            quote = ann.quote,
                            note = ann.note,
                            color = ann.color,
                            rectsJson = rectsJson,
                            source = ann.source.value,
                            createdAt = ann.createdAt,
                            updatedAt = ann.updatedAt,
                            pendingSync = false,
                        )
                    }
                )
            }
        }
    }

    fun onPdfPageChanged(page: Int, totalPages: Int) {
        if (page < 1 || totalPages < 1) return
        val clampedPage = page.coerceIn(1, totalPages)
        val fraction = (clampedPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
        val status = if (clampedPage >= totalPages) "finished" else "reading"
        saveProgressDebounced(
            location = clampedPage.toString(),
            page = clampedPage,
            progress = fraction,
            status = status,
        )
    }

    fun onEpubLocationChanged(location: String, progress: Float) {
        if (location.isBlank()) return
        val clamped = progress.coerceIn(0f, 1f)
        val status = if (clamped >= 0.99f) "finished" else "reading"
        saveProgressDebounced(
            location = location,
            page = null,
            progress = clamped,
            status = status,
        )
    }

    private fun saveProgressDebounced(
        location: String,
        page: Int?,
        progress: Float,
        status: String,
    ) {
        viewModelScope.launch {
            progressDao.upsert(
                ReadingProgressEntity(
                    bookId = bookId,
                    location = location,
                    page = page,
                    progress = progress,
                    status = status,
                    updatedAt = Instant.now().toString(),
                    pendingSync = true,
                )
            )
        }
        progressSyncDebounceJob?.cancel()
        progressSyncDebounceJob = viewModelScope.launch {
            delay(1_500L)
            syncScheduler.enqueueReadingSync()
        }
    }

    fun toggleBookmarkOnPage(page: Int) {
        viewModelScope.launch {
            val existing = uiState.value.bookmarks.firstOrNull { it.page == page }
            if (existing != null) {
                if (existing.pendingSync) {
                    bookmarkDao.deleteById(existing.id)
                } else {
                    bookmarkDao.markForDelete(existing.id)
                    syncScheduler.enqueueReadingSync()
                }
            } else {
                bookmarkDao.upsert(
                    BookmarkEntity(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        location = page.toString(),
                        page = page,
                        label = "Page $page",
                        createdAt = Instant.now().toString(),
                        pendingSync = true,
                    )
                )
                syncScheduler.enqueueReadingSync()
            }
        }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch {
            val existing = uiState.value.bookmarks.firstOrNull { it.id == id } ?: return@launch
            if (existing.pendingSync) {
                bookmarkDao.deleteById(id)
            } else {
                bookmarkDao.markForDelete(id)
                syncScheduler.enqueueReadingSync()
            }
        }
    }

    fun addPdfAnnotation(
        page: Int,
        rect: NormalizedRect,
        color: String,
        note: String?,
    ) {
        viewModelScope.launch {
            val now = Instant.now().toString()
            annotationDao.upsert(
                AnnotationEntity(
                    id = UUID.randomUUID().toString(),
                    bookId = bookId,
                    location = page.toString(),
                    page = page,
                    quote = null,
                    note = note?.trim()?.ifEmpty { null },
                    color = color,
                    rectsJson = json.encodeToString(listOf(rect)),
                    source = "user",
                    createdAt = now,
                    updatedAt = now,
                    pendingSync = true,
                )
            )
            syncScheduler.enqueueReadingSync()
        }
    }

    fun deleteAnnotation(id: String) {
        viewModelScope.launch {
            val existing = uiState.value.annotations.firstOrNull { it.entity.id == id }?.entity ?: return@launch
            if (existing.pendingSync) {
                annotationDao.deleteById(id)
            } else {
                annotationDao.markForDelete(id)
                syncScheduler.enqueueReadingSync()
            }
        }
    }

    fun setPdfLayoutMode(mode: PdfLayoutMode) {
        viewModelScope.launch { serverConfigStore.setPdfLayoutMode(mode) }
    }

    fun setPdfInvertInDarkMode(invert: Boolean) {
        viewModelScope.launch { serverConfigStore.setPdfInvertInDarkMode(invert) }
    }
}
