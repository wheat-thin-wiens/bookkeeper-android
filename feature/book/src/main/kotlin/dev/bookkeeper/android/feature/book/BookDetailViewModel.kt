package dev.bookkeeper.android.feature.book

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.database.dao.AnnotationDao
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.BookmarkDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.CreateShelfInput
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import dev.bookkeeper.android.core.network.generated.models.Shelf
import dev.bookkeeper.android.core.network.generated.models.UpdateBookInput
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.BookFileStore
import dev.bookkeeper.android.core.storage.ServerConfigStore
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
    val allCategories: List<Shelf> = emptyList(),
    val bookCategoryIds: Set<String> = emptySet(),
    val isInReadingList: Boolean = false,
    val isAdmin: Boolean = false,
    val isDeleted: Boolean = false,
    val metadataSuggestions: List<MetadataSuggestion> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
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
    private val bookmarkDao: BookmarkDao,
    private val annotationDao: AnnotationDao,
    private val bookFileStore: BookFileStore,
    private val assetUrlProvider: AssetUrlProvider,
    private val serverConfigStore: ServerConfigStore,
    private val syncScheduler: SyncScheduler,
) : ViewModel() {

    val bookId: String = checkNotNull(savedStateHandle["bookId"])

    private val _allCategories = MutableStateFlow<List<Shelf>>(emptyList())
    private val _bookCategoryIds = MutableStateFlow<Set<String>>(emptySet())
    private val _isInReadingList = MutableStateFlow(false)
    private val _isDeleted = MutableStateFlow(false)
    private val _metadataSuggestions = MutableStateFlow<List<MetadataSuggestion>>(emptyList())
    private val _isLoadingSuggestions = MutableStateFlow(false)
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

    private val categoryAndListFlow = combine(
        _allCategories,
        _bookCategoryIds,
        _isInReadingList,
        serverConfigStore.sessionMetadata,
        _isDeleted,
    ) { categories, bookCategories, inReadingList, session, deleted ->
        CategoryAndSessionState(
            allCategories = categories,
            bookCategoryIds = bookCategories,
            isInReadingList = inReadingList,
            isAdmin = session.userRole.equals("admin", ignoreCase = true),
            isDeleted = deleted,
        )
    }

    private val statusFlow = combine(
        _metadataSuggestions,
        _isLoadingSuggestions,
        _isLoading,
        _statusMessage,
        _error,
    ) { suggestions, loadingSuggestions, loading, status, error ->
        StatusBookState(suggestions, loadingSuggestions, loading, status, error)
    }

    val uiState: StateFlow<BookDetailUiState> = combine(
        localFlow,
        categoryAndListFlow,
        statusFlow,
    ) { local, catSession, status ->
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
            allCategories = catSession.allCategories,
            bookCategoryIds = catSession.bookCategoryIds,
            isInReadingList = catSession.isInReadingList,
            isAdmin = catSession.isAdmin,
            isDeleted = catSession.isDeleted,
            metadataSuggestions = status.suggestions,
            isLoadingSuggestions = status.isLoadingSuggestions,
            isLoading = status.isLoading,
            statusMessage = status.statusMessage,
            error = status.error,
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

            val categoriesResult = safeApiCall { api.listShelves() }
            if (categoriesResult is ApiResult.Success) {
                _allCategories.value = categoriesResult.data.items
            }
            val bookCategoriesResult = safeApiCall { api.listBookShelves(uuid) }
            if (bookCategoriesResult is ApiResult.Success) {
                _bookCategoryIds.value = bookCategoriesResult.data.items.map { it.id.toString() }.toSet()
            }

            val readingListResult = safeApiCall { api.listReadingList() }
            if (readingListResult is ApiResult.Success) {
                _isInReadingList.value = readingListResult.data.items.any { it.bookId == uuid }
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

    fun toggleCategory(categoryId: String) {
        val currentlyIn = categoryId in _bookCategoryIds.value
        viewModelScope.launch {
            val cUuid = UUID.fromString(categoryId)
            val bUuid = UUID.fromString(bookId)
            val result = safeApiCall {
                if (currentlyIn) {
                    api.removeBookFromShelf(cUuid, bUuid)
                } else {
                    api.addBookToShelf(cUuid, bUuid)
                }
            }
            when (result) {
                is ApiResult.Success -> {
                    _bookCategoryIds.value = if (currentlyIn) {
                        _bookCategoryIds.value - categoryId
                    } else {
                        _bookCategoryIds.value + categoryId
                    }
                }
                is ApiResult.Failure -> _error.value = result.message
            }
        }
    }

    fun createCategoryAndAddBook(name: String, description: String?) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val trimmedDesc = description?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val input = CreateShelfInput(name = trimmedName, description = trimmedDesc)
            when (val created = safeApiCall { api.createShelf(input) }) {
                is ApiResult.Failure -> _error.value = created.message
                is ApiResult.Success -> {
                    val category = created.data
                    _allCategories.value = (_allCategories.value + category).sortedBy { it.name.lowercase() }
                    val addResult = safeApiCall {
                        api.addBookToShelf(category.id, UUID.fromString(bookId))
                    }
                    when (addResult) {
                        is ApiResult.Success -> {
                            _bookCategoryIds.value = _bookCategoryIds.value + category.id.toString()
                            _statusMessage.value = "Added to \"${category.name}\""
                        }
                        is ApiResult.Failure -> _error.value = addResult.message
                    }
                }
            }
            _isLoading.value = false
        }
    }

    fun toggleReadingList() {
        val currentlyIn = _isInReadingList.value
        viewModelScope.launch {
            val uuid = UUID.fromString(bookId)
            val result = safeApiCall {
                if (currentlyIn) {
                    api.removeFromReadingList(uuid)
                } else {
                    api.addToReadingList(uuid)
                }
            }
            when (result) {
                is ApiResult.Success -> {
                    _isInReadingList.value = !currentlyIn
                    _statusMessage.value = if (currentlyIn) {
                        "Removed from reading list"
                    } else {
                        "Added to reading list"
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

    fun loadMetadataSuggestions() {
        viewModelScope.launch {
            _isLoadingSuggestions.value = true
            _error.value = null
            when (val result = safeApiCall { api.suggestBookMetadata(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    _metadataSuggestions.value = result.data.items
                    if (result.data.items.isEmpty()) {
                        _statusMessage.value = "No external metadata matches found"
                    }
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _isLoadingSuggestions.value = false
        }
    }

    fun clearMetadataSuggestions() {
        _metadataSuggestions.value = emptyList()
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

    fun clearAllHighlights() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            when (val result = safeApiCall { api.deleteAllAnnotations(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    annotationDao.deleteAllForBook(bookId)
                    // If a local PDF copy exists, remove it so the next download gets the stripped file
                    val downloaded = uiState.value.downloadedFile
                    if (downloaded != null && downloaded.format.equals("pdf", ignoreCase = true)) {
                        withContext(Dispatchers.IO) {
                            bookFileStore.delete(downloaded.sha256, downloaded.format)
                        }
                        downloadedFileDao.deleteByBookId(bookId)
                        _statusMessage.value = "Cleared all highlights and removed stale offline PDF"
                    } else {
                        _statusMessage.value = "Cleared all highlights"
                    }
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _isLoading.value = false
        }
    }

    fun deleteBook() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            when (val result = safeApiCall { api.deleteBook(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    val downloaded = uiState.value.downloadedFile
                    if (downloaded != null) {
                        withContext(Dispatchers.IO) {
                            bookFileStore.delete(downloaded.sha256, downloaded.format)
                        }
                    }
                    downloadedFileDao.deleteByBookId(bookId)
                    progressDao.deleteByBookId(bookId)
                    bookmarkDao.deleteAllForBook(bookId)
                    annotationDao.deleteAllForBook(bookId)
                    bookDao.deleteById(bookId)
                    _isDeleted.value = true
                }
                is ApiResult.Failure -> {
                    _error.value = result.message
                    _isLoading.value = false
                }
            }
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
            authorSortName = authors.firstOrNull()?.sortName.orEmpty(),
            tagsSummary = tags.joinToString(", "),
            primaryFileId = primary?.id?.toString(),
            primaryFileSha256 = primary?.sha256,
            primaryFileFormat = primary?.format,
            primaryFileSizeBytes = primary?.sizeBytes,
            primaryFilePageCount = primary?.pageCount,
            primaryFileName = primary?.originalFilename,
            createdAt = createdAt,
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

    private data class CategoryAndSessionState(
        val allCategories: List<Shelf>,
        val bookCategoryIds: Set<String>,
        val isInReadingList: Boolean,
        val isAdmin: Boolean,
        val isDeleted: Boolean,
    )

    private data class StatusBookState(
        val suggestions: List<MetadataSuggestion>,
        val isLoadingSuggestions: Boolean,
        val isLoading: Boolean,
        val statusMessage: String?,
        val error: String?,
    )
}
