package dev.bookkeeper.android.feature.book

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.Shelf
import dev.bookkeeper.android.core.network.generated.models.UpdateBookInput
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.BookFileStore
import dev.bookkeeper.android.core.sync.BookDownloadWorker
import dev.bookkeeper.android.core.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class BookDetailUiState(
    val book: BookEntity? = null,
    val coverUrl: String? = null,
    val downloadedFile: DownloadedFileEntity? = null,
    val downloadProgress: Int? = null,
    val isDownloading: Boolean = false,
    val progress: ReadingProgressEntity? = null,
    val allShelves: List<Shelf> = emptyList(),
    val bookShelfIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null,
)

@HiltViewModel
class BookDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: DefaultApi,
    private val bookDao: BookDao,
    private val downloadedFileDao: DownloadedFileDao,
    private val progressDao: ReadingProgressDao,
    private val bookFileStore: BookFileStore,
    private val assetUrlProvider: AssetUrlProvider,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    val bookId: String = checkNotNull(savedStateHandle["bookId"])

    private val _allShelves = MutableStateFlow<List<Shelf>>(emptyList())
    private val _bookShelfIds = MutableStateFlow<Set<String>>(emptySet())
    private val _isLoading = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)

    private val localFlow = combine(
        bookDao.observeById(bookId),
        downloadedFileDao.observeByBookId(bookId),
        progressDao.observeByBookId(bookId),
        syncScheduler.observeBookDownload(bookId),
        assetUrlProvider.serverBaseUrl,
    ) { book, downloaded, progress, workInfo, baseUrl ->
        LocalBookState(book, downloaded, progress, workInfo, baseUrl)
    }

    private val metaFlow = combine(
        _allShelves,
        _bookShelfIds,
        _isLoading,
        _statusMessage,
        _error,
    ) { shelves, bookShelves, loading, status, error ->
        MetaBookState(shelves, bookShelves, loading, status, error)
    }

    val uiState: StateFlow<BookDetailUiState> = combine(localFlow, metaFlow) { local, meta ->
        val downloading = local.workInfo?.state == WorkInfo.State.RUNNING ||
            local.workInfo?.state == WorkInfo.State.ENQUEUED
        val pct = if (downloading) {
            local.workInfo?.progress?.getInt(BookDownloadWorker.KEY_PROGRESS, 0)
        } else {
            null
        }
        BookDetailUiState(
            book = local.book,
            coverUrl = if (local.book?.hasCover == true) {
                assetUrlProvider.coverUrlForBase(local.baseUrl, bookId)
            } else {
                null
            },
            downloadedFile = local.downloaded,
            downloadProgress = pct,
            isDownloading = downloading,
            progress = local.progress,
            allShelves = meta.allShelves,
            bookShelfIds = meta.bookShelfIds,
            isLoading = meta.isLoading,
            statusMessage = meta.statusMessage,
            error = meta.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookDetailUiState(isLoading = true))

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val uuid = UUID.fromString(bookId)

            when (val result = safeApiCall { api.getBook(uuid) }) {
                is ApiResult.Success -> bookDao.upsert(result.data.toBookEntity())
                is ApiResult.Failure -> _error.value = result.message
            }

            val progResult = safeApiCall { api.getReadingProgress(uuid) }
            if (progResult is ApiResult.Success) {
                val localProg = progressDao.getByBookId(bookId)
                if (localProg == null || !localProg.pendingSync) {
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

            val shelvesResult = safeApiCall { api.listShelves() }
            if (shelvesResult is ApiResult.Success) {
                _allShelves.value = shelvesResult.data.items
            }
            val bookShelvesResult = safeApiCall { api.listBookShelves(uuid) }
            if (bookShelvesResult is ApiResult.Success) {
                _bookShelfIds.value = bookShelvesResult.data.items.map { it.id.toString() }.toSet()
            }

            _isLoading.value = false
        }
    }

    fun downloadBook(cleanPdf: Boolean = false) {
        val book = uiState.value.book ?: return
        val fileId = book.primaryFileId ?: return
        val sha256 = book.primaryFileSha256 ?: return
        val format = book.primaryFileFormat ?: return
        syncScheduler.enqueueBookDownload(
            bookId = book.id,
            fileId = fileId,
            sha256 = sha256,
            format = format,
            cleanPdf = cleanPdf,
        )
    }

    fun removeLocalCopy() {
        val downloaded = uiState.value.downloadedFile ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                bookFileStore.delete(downloaded.sha256, downloaded.format)
            }
            downloadedFileDao.deleteByBookId(bookId)
            _statusMessage.value = "Removed offline copy"
        }
    }

    fun toggleShelf(shelfId: String) {
        val currentlyIn = shelfId in _bookShelfIds.value
        viewModelScope.launch {
            val sUuid = UUID.fromString(shelfId)
            val bUuid = UUID.fromString(bookId)
            val result = safeApiCall {
                if (currentlyIn) {
                    api.removeBookFromShelf(sUuid, bUuid)
                } else {
                    api.addBookToShelf(sUuid, bUuid)
                }
            }
            when (result) {
                is ApiResult.Success -> {
                    _bookShelfIds.value = if (currentlyIn) {
                        _bookShelfIds.value - shelfId
                    } else {
                        _bookShelfIds.value + shelfId
                    }
                }
                is ApiResult.Failure -> _error.value = result.message
            }
        }
    }

    fun updateMetadata(
        title: String,
        authorsCsv: String,
        tagsCsv: String,
        description: String,
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val authors = authorsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val input = UpdateBookInput(
                title = title.trim().ifEmpty { null },
                description = description.trim().ifEmpty { null },
                authors = authors.ifEmpty { null },
                tags = tags,
            )
            when (val result = safeApiCall { api.updateBook(UUID.fromString(bookId), input) }) {
                is ApiResult.Success -> {
                    bookDao.upsert(result.data.toBookEntity())
                    _statusMessage.value = "Metadata saved"
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _isLoading.value = false
        }
    }

    fun importPdfHighlights() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            when (val result = safeApiCall { api.importPDFHighlights(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    _statusMessage.value = "Imported ${result.data.imported} highlights from PDF"
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _isLoading.value = false
        }
    }

    private fun Book.toBookEntity(): BookEntity {
        val primary = files.firstOrNull { it.format.equals("pdf", ignoreCase = true) }
            ?: files.firstOrNull()
        return BookEntity(
            id = id.toString(),
            title = title,
            sortTitle = sortTitle,
            subtitle = subtitle,
            description = description,
            publisher = publisher,
            publishedDate = publishedDate,
            language = language,
            isbn10 = isbn10,
            isbn13 = isbn13,
            seriesId = series?.id?.toString(),
            seriesName = series?.name,
            seriesIndex = seriesIndex,
            hasCover = hasCover,
            authorsSummary = authors.joinToString(", ") { it.name },
            tagsSummary = tags.joinToString(", "),
            primaryFileId = primary?.id?.toString(),
            primaryFileSha256 = primary?.sha256,
            primaryFileFormat = primary?.format,
            primaryFileSizeBytes = primary?.sizeBytes,
            primaryFilePageCount = primary?.pageCount,
            primaryFileName = primary?.originalFilename,
            updatedAt = updatedAt,
        )
    }

    private data class LocalBookState(
        val book: BookEntity?,
        val downloaded: DownloadedFileEntity?,
        val progress: ReadingProgressEntity?,
        val workInfo: WorkInfo?,
        val baseUrl: String,
    )

    private data class MetaBookState(
        val allShelves: List<Shelf>,
        val bookShelfIds: Set<String>,
        val isLoading: Boolean,
        val statusMessage: String?,
        val error: String?,
    )
}
