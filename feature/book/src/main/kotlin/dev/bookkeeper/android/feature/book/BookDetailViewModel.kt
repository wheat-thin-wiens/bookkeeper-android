package dev.bookkeeper.android.feature.book

import android.graphics.Bitmap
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
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.NormalizedRect
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.BookCoverClient
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Annotation
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.CreateShelfInput
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import dev.bookkeeper.android.core.network.generated.models.Shelf
import dev.bookkeeper.android.core.network.generated.models.UpdateBookInput
import dev.bookkeeper.android.core.network.generated.models.UpsertReadingProgressInput
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.BookFileStore
import dev.bookkeeper.android.core.storage.ServerConfigStore
import dev.bookkeeper.android.core.sync.BookDownloadWorker
import dev.bookkeeper.android.core.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

data class CoverPickerUiState(
    val isLoadingDocument: Boolean = true,
    val isRenderingPage: Boolean = false,
    val isSaving: Boolean = false,
    val currentPage: Int = 1,
    val pageCount: Int = 0,
    val previewBitmap: Bitmap? = null,
    val error: String? = null,
)

data class MetadataEditForm(
    val title: String,
    val subtitle: String,
    val sortTitle: String,
    val authorsCsv: String,
    val publisher: String,
    val publishedDate: String,
    val language: String,
    val isbn13: String,
    val isbn10: String,
    val tags: List<String>,
    val description: String,
    val coverUrlToApply: String? = null,
)

data class BookDetailUiState(
    val book: BookEntity? = null,
    val coverUrl: String? = null,
    val downloadedFile: DownloadedFileEntity? = null,
    val downloadProgress: Int? = null,
    val isDownloading: Boolean = false,
    val progress: ReadingProgressEntity? = null,
    val highlightCount: Int = 0,
    val highlightedQuotes: List<AnnotationEntity> = emptyList(),
    val isLoadingHighlights: Boolean = false,
    val highlightsError: String? = null,
    val isImportingPdfHighlights: Boolean = false,
    val pdfImportNotice: String? = null,
    val pdfImportError: String? = null,
    val newlyImportedHighlightIds: Set<String> = emptySet(),
    val allCategories: List<Shelf> = emptyList(),
    val bookCategoryIds: Set<String> = emptySet(),
    val availableTags: List<String> = emptyList(),
    val isInReadingList: Boolean = false,
    val isAdmin: Boolean = false,
    val isDeleted: Boolean = false,
    val isUpdatingStatus: Boolean = false,
    val isClearingHighlights: Boolean = false,
    val isDeletingBook: Boolean = false,
    val isSavingMetadata: Boolean = false,
    val metadataSuggestions: List<MetadataSuggestion> = emptyList(),
    val metadataWarnings: List<String> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
    val suggestionsError: String? = null,
    val applyingSuggestionKey: String? = null,
    val coverPicker: CoverPickerUiState? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null,
) {
    val hasPdfFile: Boolean
        get() = book?.primaryFileFormat.equals("pdf", ignoreCase = true) && book?.primaryFileId != null

    val isRead: Boolean
        get() = progress?.status.equals("finished", ignoreCase = true)

    val isUnread: Boolean
        get() = progress == null || progress.status.equals("unread", ignoreCase = true)
}

@HiltViewModel
class BookDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: DefaultApi,
    private val bookCoverClient: BookCoverClient,
    private val coverPageSessionFactory: PdfCoverPageSessionFactory,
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

    private val json = Json { ignoreUnknownKeys = true }

    private val _allCategories = MutableStateFlow<List<Shelf>>(emptyList())
    private val _bookCategoryIds = MutableStateFlow<Set<String>>(emptySet())
    private val _availableTags = MutableStateFlow<List<String>>(emptyList())
    private val _isInReadingList = MutableStateFlow(false)
    private val _isDeleted = MutableStateFlow(false)

    private val _suggestionsState = MutableStateFlow(SuggestionsState())
    private val _actionFlags = MutableStateFlow(ActionFlags())
    private val _highlightsState = MutableStateFlow(HighlightsState())
    private val _coverPicker = MutableStateFlow<CoverPickerUiState?>(null)
    private val _isLoading = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)

    private var coverDocument: CoverPageDocument? = null
    private var coverLoadJob: Job? = null
    private var coverRenderJob: Job? = null

    private val localBookFlow = combine(
        bookDao.observeById(bookId),
        downloadedFileDao.observeByBookId(bookId),
        progressDao.observeByBookId(bookId),
        annotationDao.observeByBookId(bookId),
        syncScheduler.observeBookDownload(bookId),
    ) { book, downloaded, progress, annotations, workInfo ->
        LocalBookSnapshot(
            book = book,
            downloaded = downloaded,
            progress = progress,
            annotations = annotations,
            workInfo = workInfo,
        )
    }

    private val localFlow = combine(
        localBookFlow,
        assetUrlProvider.serverBaseUrl,
    ) { snapshot, baseUrl ->
        LocalBookState(
            book = snapshot.book,
            downloaded = snapshot.downloaded,
            progress = snapshot.progress,
            annotations = snapshot.annotations,
            workInfo = snapshot.workInfo,
            baseUrl = baseUrl,
        )
    }

    private val categoryAndListFlow = combine(
        combine(_allCategories, _availableTags) { categories, tags -> categories to tags },
        _bookCategoryIds,
        _isInReadingList,
        serverConfigStore.sessionMetadata,
        _isDeleted,
    ) { (categories, tags), bookCategories, inReadingList, session, deleted ->
        CategoryAndSessionState(
            allCategories = categories,
            bookCategoryIds = bookCategories,
            availableTags = tags,
            isInReadingList = inReadingList,
            isAdmin = session.userRole.equals("admin", ignoreCase = true),
            isDeleted = deleted,
        )
    }

    private val statusFlow = combine(
        _suggestionsState,
        _actionFlags,
        _highlightsState,
        _coverPicker,
        combine(_isLoading, _statusMessage, _error) { loading, status, error ->
            Triple(loading, status, error)
        },
    ) { suggestions, flags, highlights, coverPicker, (loading, status, error) ->
        StatusBookState(
            suggestions = suggestions,
            flags = flags,
            highlights = highlights,
            coverPicker = coverPicker,
            isLoading = loading,
            statusMessage = status,
            error = error,
        )
    }

    val uiState: StateFlow<BookDetailUiState> = combine(
        localFlow,
        categoryAndListFlow,
        statusFlow,
    ) { local, catSession, status ->
        val downloading = local.workInfo?.state == WorkInfo.State.RUNNING ||
            local.workInfo?.state == WorkInfo.State.ENQUEUED
        val pct = if (downloading) {
            local.workInfo.progress.getInt(BookDownloadWorker.KEY_PROGRESS, 0)
        } else {
            null
        }
        BookDetailUiState(
            book = local.book,
            coverUrl = if (local.book?.hasCover == true) {
                assetUrlProvider.coverUrlForBase(
                    baseUrl = local.baseUrl,
                    bookId = bookId,
                    cacheBust = local.book.updatedAt.ifBlank { null },
                )
            } else {
                null
            },
            downloadedFile = local.downloaded,
            downloadProgress = pct,
            isDownloading = downloading,
            progress = local.progress,
            highlightCount = local.annotations.size,
            highlightedQuotes = filterHighlightedQuotes(local.annotations),
            isLoadingHighlights = status.highlights.isLoading,
            highlightsError = status.highlights.error,
            isImportingPdfHighlights = status.highlights.isImporting,
            pdfImportNotice = status.highlights.importNotice,
            pdfImportError = status.highlights.importError,
            newlyImportedHighlightIds = status.highlights.newlyImportedIds,
            allCategories = catSession.allCategories,
            bookCategoryIds = catSession.bookCategoryIds,
            availableTags = catSession.availableTags,
            isInReadingList = catSession.isInReadingList,
            isAdmin = catSession.isAdmin,
            isDeleted = catSession.isDeleted,
            isUpdatingStatus = status.flags.isUpdatingStatus,
            isClearingHighlights = status.flags.isClearingHighlights,
            isDeletingBook = status.flags.isDeletingBook,
            isSavingMetadata = status.flags.isSavingMetadata,
            metadataSuggestions = status.suggestions.items,
            metadataWarnings = status.suggestions.warnings,
            isLoadingSuggestions = status.suggestions.isLoading,
            suggestionsError = status.suggestions.error,
            applyingSuggestionKey = status.suggestions.applyingKey,
            coverPicker = status.coverPicker,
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

            _highlightsState.update { it.copy(isLoading = true, error = null) }
            when (val annResult = safeApiCall { api.listAnnotations(uuid) }) {
                is ApiResult.Success -> {
                    syncAnnotationsToLocal(annResult.data.items)
                    _highlightsState.update { it.copy(isLoading = false, error = null) }
                }
                is ApiResult.Failure -> {
                    _highlightsState.update { it.copy(isLoading = false, error = annResult.message) }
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

            refreshAvailableTags()

            _isLoading.value = false
        }
    }

    fun markAsRead() {
        val current = uiState.value
        if (current.isRead || current.isUpdatingStatus) return

        viewModelScope.launch {
            _actionFlags.update { it.copy(isUpdatingStatus = true) }
            _error.value = null
            val previous = progressDao.getByBookId(bookId)
            val now = Instant.now().toString()
            progressDao.upsert(
                ReadingProgressEntity(
                    bookId = bookId,
                    location = previous?.location.orEmpty(),
                    page = previous?.page,
                    progress = 1f,
                    status = UpsertReadingProgressInput.Status.FINISHED.value,
                    updatedAt = now,
                    pendingSync = true,
                )
            )

            val input = UpsertReadingProgressInput(
                status = UpsertReadingProgressInput.Status.FINISHED,
                progress = 1f,
            )
            when (val result = safeApiCall { api.upsertReadingProgress(UUID.fromString(bookId), input) }) {
                is ApiResult.Success -> {
                    val saved = result.data
                    progressDao.upsert(
                        ReadingProgressEntity(
                            bookId = bookId,
                            location = saved.location,
                            page = saved.page,
                            progress = saved.progress,
                            status = saved.status.value,
                            updatedAt = saved.updatedAt,
                            pendingSync = false,
                        )
                    )
                    _statusMessage.value = "Marked as read"
                }
                is ApiResult.Failure -> {
                    if (result.httpCode == null || result.httpCode in 500..599) {
                        syncScheduler.enqueueReadingSync()
                        _statusMessage.value = "Marked as read (will sync when online)"
                    } else {
                        restoreProgress(previous)
                        _error.value = result.message
                    }
                }
            }
            _actionFlags.update { it.copy(isUpdatingStatus = false) }
        }
    }

    fun markAsUnread() {
        val current = uiState.value
        if (current.isUnread || current.isUpdatingStatus) return

        viewModelScope.launch {
            _actionFlags.update { it.copy(isUpdatingStatus = true) }
            _error.value = null
            val previous = progressDao.getByBookId(bookId)
            val now = Instant.now().toString()
            progressDao.upsert(
                ReadingProgressEntity(
                    bookId = bookId,
                    location = "",
                    page = null,
                    progress = 0f,
                    status = UpsertReadingProgressInput.Status.UNREAD.value,
                    updatedAt = now,
                    pendingSync = true,
                )
            )

            val input = UpsertReadingProgressInput(
                location = "",
                page = null,
                progress = 0f,
                status = UpsertReadingProgressInput.Status.UNREAD,
            )
            when (val result = safeApiCall { api.upsertReadingProgress(UUID.fromString(bookId), input) }) {
                is ApiResult.Success -> {
                    val saved = result.data
                    progressDao.upsert(
                        ReadingProgressEntity(
                            bookId = bookId,
                            location = saved.location,
                            page = saved.page,
                            progress = saved.progress,
                            status = saved.status.value,
                            updatedAt = saved.updatedAt,
                            pendingSync = false,
                        )
                    )
                    _statusMessage.value = "Marked as unread"
                }
                is ApiResult.Failure -> {
                    if (result.httpCode == null || result.httpCode in 500..599) {
                        syncScheduler.enqueueReadingSync()
                        _statusMessage.value = "Marked as unread (will sync when online)"
                    } else {
                        restoreProgress(previous)
                        _error.value = result.message
                    }
                }
            }
            _actionFlags.update { it.copy(isUpdatingStatus = false) }
        }
    }

    private suspend fun restoreProgress(previous: ReadingProgressEntity?) {
        if (previous == null) {
            progressDao.deleteByBookId(bookId)
        } else {
            progressDao.upsert(previous)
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
        form: MetadataEditForm,
        onSuccess: () -> Unit = {},
    ) {
        val trimmedTitle = form.title.trim()
        if (trimmedTitle.isEmpty()) {
            _error.value = "Title is required."
            return
        }

        viewModelScope.launch {
            _actionFlags.update { it.copy(isSavingMetadata = true) }
            _error.value = null
            val authors = splitCommaList(form.authorsCsv)
            val tags = normalizeTags(form.tags)
            val input = UpdateBookInput(
                title = trimmedTitle,
                subtitle = form.subtitle.trim().ifEmpty { null },
                sortTitle = form.sortTitle.trim().ifEmpty { trimmedTitle },
                authors = authors,
                publisher = form.publisher.trim().ifEmpty { null },
                publishedDate = form.publishedDate.trim().ifEmpty { null },
                language = form.language.trim().ifEmpty { null },
                isbn13 = form.isbn13.trim().ifEmpty { null },
                isbn10 = form.isbn10.trim().ifEmpty { null },
                tags = tags,
                description = form.description.trim().ifEmpty { null },
            )
            when (val result = safeApiCall { api.updateBook(UUID.fromString(bookId), input) }) {
                is ApiResult.Success -> {
                    var updatedBook = result.data
                    val coverUrl = form.coverUrlToApply?.trim()?.takeIf { it.isNotEmpty() }
                    var coverFailed = false
                    if (coverUrl != null) {
                        when (val coverResult = bookCoverClient.setBookCoverFromUrl(bookId, coverUrl)) {
                            is ApiResult.Success -> updatedBook = coverResult.data
                            is ApiResult.Failure -> {
                                _error.value = coverResult.message
                                coverFailed = true
                            }
                        }
                    }
                    bookDao.upsert(updatedBook.toBookEntity())
                    refreshAvailableTags()
                    if (!coverFailed) {
                        _statusMessage.value = "Metadata saved"
                        onSuccess()
                    }
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _actionFlags.update { it.copy(isSavingMetadata = false) }
        }
    }

    fun loadMetadataSuggestions() {
        viewModelScope.launch {
            _suggestionsState.update {
                it.copy(isLoading = true, error = null)
            }
            when (val result = safeApiCall { api.suggestBookMetadata(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    _suggestionsState.update {
                        it.copy(
                            items = result.data.items,
                            warnings = result.data.warnings.orEmpty(),
                            isLoading = false,
                            error = null,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _suggestionsState.update {
                        it.copy(
                            isLoading = false,
                            error = result.message,
                        )
                    }
                }
            }
        }
    }

    fun applyMetadataSuggestion(
        suggestion: MetadataSuggestion,
        applyCover: Boolean,
        onSuccess: () -> Unit = {},
    ) {
        val key = "${suggestion.provider.value}:${suggestion.externalId}"
        viewModelScope.launch {
            _suggestionsState.update { it.copy(applyingKey = key, error = null) }
            val input = UpdateBookInput(
                title = suggestion.title,
                subtitle = suggestion.subtitle,
                authors = suggestion.authors,
                publisher = suggestion.publisher,
                publishedDate = suggestion.publishedDate,
                language = suggestion.language,
                isbn10 = suggestion.isbn10,
                isbn13 = suggestion.isbn13,
                tags = suggestion.tags,
                description = suggestion.description,
            )
            when (val result = safeApiCall { api.updateBook(UUID.fromString(bookId), input) }) {
                is ApiResult.Success -> {
                    var updatedBook = result.data
                    val coverUrl = if (applyCover) suggestion.coverUrl?.toString() else null
                    var coverFailed = false
                    if (!coverUrl.isNullOrBlank()) {
                        when (val coverResult = bookCoverClient.setBookCoverFromUrl(bookId, coverUrl)) {
                            is ApiResult.Success -> updatedBook = coverResult.data
                            is ApiResult.Failure -> {
                                _suggestionsState.update { it.copy(error = coverResult.message) }
                                coverFailed = true
                            }
                        }
                    }
                    bookDao.upsert(updatedBook.toBookEntity())
                    refreshAvailableTags()
                    if (!coverFailed) {
                        _statusMessage.value = "Metadata updated"
                        clearMetadataSuggestions()
                        onSuccess()
                    }
                }
                is ApiResult.Failure -> {
                    _suggestionsState.update { it.copy(error = result.message) }
                }
            }
            _suggestionsState.update { it.copy(applyingKey = null) }
        }
    }

    fun clearMetadataSuggestions() {
        _suggestionsState.value = SuggestionsState()
    }

    fun openCoverPicker() {
        val state = uiState.value
        val book = state.book ?: return
        val fileId = book.primaryFileId ?: return
        if (!book.primaryFileFormat.equals("pdf", ignoreCase = true)) return

        closeCoverPicker()
        _coverPicker.value = CoverPickerUiState(isLoadingDocument = true)

        coverLoadJob = viewModelScope.launch {
            val localFile = state.downloadedFile
                ?.takeIf { it.format.equals("pdf", ignoreCase = true) }
                ?.let { File(it.localPath) }
                ?.takeIf { it.exists() && it.length() > 0L }

            val targetFile: File
            val deleteOnClose: Boolean
            if (localFile != null) {
                targetFile = localFile
                deleteOnClose = false
            } else {
                val cacheFile = coverPageSessionFactory.tempPreviewFile(bookId)
                when (val downloaded = bookCoverClient.downloadFileToCache(bookId, fileId, cacheFile)) {
                    is ApiResult.Success -> {
                        targetFile = downloaded.data
                        deleteOnClose = true
                    }
                    is ApiResult.Failure -> {
                        _coverPicker.update {
                            it?.copy(
                                isLoadingDocument = false,
                                error = downloaded.message,
                            )
                        }
                        return@launch
                    }
                }
            }

            try {
                val document = coverPageSessionFactory.open(targetFile, deleteOnClose = deleteOnClose)
                coverDocument = document
                val pageCount = document.pageCount
                if (pageCount <= 0) {
                    _coverPicker.update {
                        it?.copy(
                            isLoadingDocument = false,
                            pageCount = 0,
                            error = "PDF contains no pages.",
                        )
                    }
                    return@launch
                }
                _coverPicker.update {
                    it?.copy(
                        isLoadingDocument = false,
                        isRenderingPage = true,
                        currentPage = 1,
                        pageCount = pageCount,
                        error = null,
                    )
                }
                renderCoverPreviewPage(1)
            } catch (e: Exception) {
                if (deleteOnClose) {
                    runCatching { targetFile.delete() }
                }
                _coverPicker.update {
                    it?.copy(
                        isLoadingDocument = false,
                        error = e.message ?: "Unable to open PDF preview.",
                    )
                }
            }
        }
    }

    fun previousCoverPage() {
        val current = _coverPicker.value ?: return
        if (current.isLoadingDocument || current.isSaving || current.currentPage <= 1) return
        val targetPage = (current.currentPage - 1).coerceAtLeast(1)
        _coverPicker.update { it?.copy(currentPage = targetPage, isRenderingPage = true, error = null) }
        renderCoverPreviewPage(targetPage)
    }

    fun nextCoverPage() {
        val current = _coverPicker.value ?: return
        if (current.isLoadingDocument || current.isSaving || current.pageCount == 0 || current.currentPage >= current.pageCount) {
            return
        }
        val targetPage = (current.currentPage + 1).coerceAtMost(current.pageCount)
        _coverPicker.update { it?.copy(currentPage = targetPage, isRenderingPage = true, error = null) }
        renderCoverPreviewPage(targetPage)
    }

    private fun renderCoverPreviewPage(pageNumber: Int) {
        val document = coverDocument ?: return
        coverRenderJob?.cancel()
        coverRenderJob = viewModelScope.launch {
            try {
                val bitmap = document.renderPreview(pageNumber)
                _coverPicker.update { current ->
                    if (current?.currentPage != pageNumber) {
                        current
                    } else {
                        current.copy(
                            isRenderingPage = false,
                            previewBitmap = bitmap,
                            error = if (bitmap == null) "Unable to render page preview." else null,
                        )
                    }
                }
            } catch (e: Exception) {
                _coverPicker.update {
                    it?.copy(
                        isRenderingPage = false,
                        error = e.message ?: "Unable to render page preview.",
                    )
                }
            }
        }
    }

    fun selectCurrentCoverPage() {
        val current = _coverPicker.value ?: return
        val document = coverDocument ?: return
        if (current.isLoadingDocument || current.isSaving || current.pageCount == 0) return

        val pageNumber = current.currentPage
        viewModelScope.launch {
            _coverPicker.update { it?.copy(isSaving = true, error = null) }
            try {
                val jpegBytes = document.renderCoverJpegBytes(pageNumber)
                if (jpegBytes == null || jpegBytes.isEmpty()) {
                    _coverPicker.update {
                        it?.copy(isSaving = false, error = "Unable to encode cover image.")
                    }
                    return@launch
                }

                val part = MultipartBody.Part.createFormData(
                    name = "file",
                    filename = "cover-page-$pageNumber.jpg",
                    body = jpegBytes.toRequestBody(JPEG_MEDIA_TYPE),
                )
                when (val result = safeApiCall { api.setBookCover(UUID.fromString(bookId), part) }) {
                    is ApiResult.Success -> {
                        bookDao.upsert(result.data.toBookEntity())
                        _statusMessage.value = "Cover updated"
                        closeCoverPicker()
                    }
                    is ApiResult.Failure -> {
                        _coverPicker.update {
                            it?.copy(isSaving = false, error = result.message)
                        }
                    }
                }
            } catch (e: Exception) {
                _coverPicker.update {
                    it?.copy(
                        isSaving = false,
                        error = e.message ?: "Failed to update cover image.",
                    )
                }
            }
        }
    }

    fun closeCoverPicker() {
        coverLoadJob?.cancel()
        coverLoadJob = null
        coverRenderJob?.cancel()
        coverRenderJob = null
        val doc = coverDocument
        coverDocument = null
        if (doc != null) {
            runCatching { doc.close() }
        }
        _coverPicker.value = null
    }

    override fun onCleared() {
        closeCoverPicker()
    }

    fun retryLoadHighlights() {
        viewModelScope.launch {
            _highlightsState.update { it.copy(isLoading = true, error = null) }
            when (val annResult = safeApiCall { api.listAnnotations(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    syncAnnotationsToLocal(annResult.data.items)
                    _highlightsState.update { it.copy(isLoading = false, error = null) }
                }
                is ApiResult.Failure -> {
                    _highlightsState.update { it.copy(isLoading = false, error = annResult.message) }
                }
            }
        }
    }

    fun importPdfHighlights() {
        if (_highlightsState.value.isImporting) return
        viewModelScope.launch {
            val previousAnnotations = annotationDao.observeByBookId(bookId).first()
            _highlightsState.update {
                it.copy(
                    isImporting = true,
                    importNotice = null,
                    importError = null,
                    newlyImportedIds = emptySet(),
                )
            }
            when (val result = safeApiCall { api.importPDFHighlights(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    val summary = summarizePdfImport(previousAnnotations, result.data.items)
                    syncAnnotationsToLocal(result.data.items)
                    _highlightsState.update {
                        it.copy(
                            isImporting = false,
                            error = null,
                            importNotice = summary.message,
                            importError = null,
                            newlyImportedIds = summary.newIds,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _highlightsState.update {
                        it.copy(
                            isImporting = false,
                            importError = result.message,
                        )
                    }
                }
            }
        }
    }

    fun clearAllHighlights(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _actionFlags.update { it.copy(isClearingHighlights = true) }
            _error.value = null
            when (val result = safeApiCall { api.deleteAllAnnotations(UUID.fromString(bookId)) }) {
                is ApiResult.Success -> {
                    annotationDao.deleteAllForBook(bookId)
                    _highlightsState.update {
                        it.copy(
                            importNotice = null,
                            importError = null,
                            newlyImportedIds = emptySet(),
                        )
                    }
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
                    onSuccess()
                }
                is ApiResult.Failure -> _error.value = result.message
            }
            _actionFlags.update { it.copy(isClearingHighlights = false) }
        }
    }

    fun deleteBook() {
        viewModelScope.launch {
            _actionFlags.update { it.copy(isDeletingBook = true) }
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
                    _actionFlags.update { it.copy(isDeletingBook = false) }
                }
            }
        }
    }

    private suspend fun syncAnnotationsToLocal(items: List<Annotation>) {
        annotationDao.clearSyncedForBook(bookId)
        if (items.isEmpty()) return
        annotationDao.upsertAll(
            items.map { ann ->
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

    private suspend fun refreshAvailableTags() {
        val tagsResult = safeApiCall { api.listTags() }
        if (tagsResult is ApiResult.Success) {
            _availableTags.value = sortAvailableTags(tagsResult.data.items)
        }
    }

    private fun splitCommaList(value: String): List<String> =
        value.split(",").map { it.trim() }.filter { it.isNotEmpty() }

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

    private data class LocalBookSnapshot(
        val book: BookEntity?,
        val downloaded: DownloadedFileEntity?,
        val progress: ReadingProgressEntity?,
        val annotations: List<AnnotationEntity>,
        val workInfo: WorkInfo?,
    )

    private data class LocalBookState(
        val book: BookEntity?,
        val downloaded: DownloadedFileEntity?,
        val progress: ReadingProgressEntity?,
        val annotations: List<AnnotationEntity>,
        val workInfo: WorkInfo?,
        val baseUrl: String,
    )

    private data class CategoryAndSessionState(
        val allCategories: List<Shelf>,
        val bookCategoryIds: Set<String>,
        val availableTags: List<String>,
        val isInReadingList: Boolean,
        val isAdmin: Boolean,
        val isDeleted: Boolean,
    )

    private data class SuggestionsState(
        val items: List<MetadataSuggestion> = emptyList(),
        val warnings: List<String> = emptyList(),
        val isLoading: Boolean = false,
        val error: String? = null,
        val applyingKey: String? = null,
    )

    private data class ActionFlags(
        val isUpdatingStatus: Boolean = false,
        val isClearingHighlights: Boolean = false,
        val isDeletingBook: Boolean = false,
        val isSavingMetadata: Boolean = false,
    )

    private data class HighlightsState(
        val isLoading: Boolean = false,
        val error: String? = null,
        val isImporting: Boolean = false,
        val importNotice: String? = null,
        val importError: String? = null,
        val newlyImportedIds: Set<String> = emptySet(),
    )

    private data class StatusBookState(
        val suggestions: SuggestionsState,
        val flags: ActionFlags,
        val highlights: HighlightsState,
        val coverPicker: CoverPickerUiState?,
        val isLoading: Boolean,
        val statusMessage: String?,
        val error: String?,
    )

    private companion object {
        val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
    }
}
