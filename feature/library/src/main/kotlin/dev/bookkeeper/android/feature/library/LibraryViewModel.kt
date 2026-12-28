package dev.bookkeeper.android.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.Shelf
import dev.bookkeeper.android.core.network.safeApiCall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class LibraryFilter {
    ALL,
    READING,
    DOWNLOADED,
}

data class LibraryBookItem(
    val id: String,
    val title: String,
    val authors: String,
    val coverUrl: String?,
    val primaryFormat: String?,
    val pageCount: Int?,
    val isDownloaded: Boolean,
    val progress: Float?,
    val currentPage: Int?,
)

data class LibraryUiState(
    val books: List<LibraryBookItem> = emptyList(),
    val shelves: List<Shelf> = emptyList(),
    val selectedFilter: LibraryFilter = LibraryFilter.ALL,
    val selectedShelfId: String? = null,
    val searchQuery: String = "",
    val isRefreshing: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val api: DefaultApi,
    private val bookDao: BookDao,
    private val downloadedFileDao: DownloadedFileDao,
    private val progressDao: ReadingProgressDao,
    private val assetUrlProvider: AssetUrlProvider,
) : ViewModel() {

    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _selectedShelfId = MutableStateFlow<String?>(null)
    private val _shelfBookIds = MutableStateFlow<Set<String>?>(null)
    private val _searchQuery = MutableStateFlow("")
    private val _searchResultIds = MutableStateFlow<List<String>?>(null)
    private val _shelves = MutableStateFlow<List<Shelf>>(emptyList())
    private val _isRefreshing = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)

    private val localData = combine(
        bookDao.observeAll(),
        downloadedFileDao.observeAll(),
        progressDao.observeAll(),
        assetUrlProvider.serverBaseUrl,
    ) { books, downloads, progressList, baseUrl ->
        LocalSnapshot(
            books = books,
            downloadedIds = downloads.map { it.bookId }.toSet(),
            progressByBook = progressList.associateBy { it.bookId },
            baseUrl = baseUrl,
        )
    }

    private val filterState = combine(
        _filter,
        _selectedShelfId,
        _shelfBookIds,
        _searchQuery,
        _searchResultIds,
    ) { filter, shelfId, shelfIds, query, searchIds ->
        FilterSnapshot(filter, shelfId, shelfIds, query, searchIds)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        localData,
        filterState,
        _shelves,
        _isRefreshing,
        _error,
    ) { local, filters, shelves, refreshing, error ->
        val items = local.books.map { entity ->
            val prog = local.progressByBook[entity.id]
            LibraryBookItem(
                id = entity.id,
                title = entity.title,
                authors = entity.authorsSummary,
                coverUrl = if (entity.hasCover) assetUrlProvider.coverUrlForBase(local.baseUrl, entity.id) else null,
                primaryFormat = entity.primaryFileFormat,
                pageCount = entity.primaryFilePageCount,
                isDownloaded = entity.id in local.downloadedIds,
                progress = prog?.progress,
                currentPage = prog?.page,
            )
        }

        val filtered = items.filter { item ->
            val matchesShelf = filters.shelfBookIds == null || item.id in filters.shelfBookIds
            val matchesFilter = when (filters.filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.DOWNLOADED -> item.isDownloaded
                LibraryFilter.READING -> (item.progress ?: 0f) > 0f && (item.progress ?: 0f) < 1f
            }
            val matchesSearch = when {
                filters.searchQuery.isBlank() -> true
                filters.searchResultIds != null -> item.id in filters.searchResultIds
                else -> item.title.contains(filters.searchQuery, ignoreCase = true) ||
                    item.authors.contains(filters.searchQuery, ignoreCase = true)
            }
            matchesShelf && matchesFilter && matchesSearch
        }

        LibraryUiState(
            books = filtered,
            shelves = shelves,
            selectedFilter = filters.filter,
            selectedShelfId = filters.selectedShelfId,
            searchQuery = filters.searchQuery,
            isRefreshing = refreshing,
            error = error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _error.value = null

            val booksResult = safeApiCall { api.listBooks(limit = 200, offset = 0) }
            when (booksResult) {
                is ApiResult.Success -> {
                    val entities = booksResult.data.items.map { it.toEntity() }
                    bookDao.upsertAll(entities)
                }
                is ApiResult.Failure -> {
                    _error.value = booksResult.message
                }
            }

            val progressResult = safeApiCall { api.listReadingProgress(limit = 100, offset = 0) }
            if (progressResult is ApiResult.Success) {
                val pendingIds = progressDao.getPendingSync().map { it.bookId }.toSet()
                val entities = progressResult.data.items
                    .filter { it.bookId.toString() !in pendingIds }
                    .map { item ->
                        ReadingProgressEntity(
                            bookId = item.bookId.toString(),
                            location = item.location,
                            page = item.page,
                            progress = item.progress,
                            status = item.status.value,
                            updatedAt = item.updatedAt,
                            pendingSync = false,
                        )
                    }
                progressDao.upsertAll(entities)
            }

            val shelvesResult = safeApiCall { api.listShelves() }
            if (shelvesResult is ApiResult.Success) {
                _shelves.value = shelvesResult.data.items
            }

            _isRefreshing.value = false
        }
    }

    fun selectFilter(filter: LibraryFilter) {
        _filter.value = filter
        _selectedShelfId.value = null
        _shelfBookIds.value = null
    }

    fun selectShelf(shelfId: String?) {
        _selectedShelfId.value = shelfId
        if (shelfId == null) {
            _shelfBookIds.value = null
            return
        }
        _filter.value = LibraryFilter.ALL
        viewModelScope.launch {
            when (val result = safeApiCall { api.getShelf(UUID.fromString(shelfId)) }) {
                is ApiResult.Success -> {
                    _shelfBookIds.value = result.data.books.map { it.id.toString() }.toSet()
                }
                is ApiResult.Failure -> {
                    _error.value = result.message
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _searchResultIds.value = null
            return
        }
        viewModelScope.launch {
            when (val result = safeApiCall { api.searchBooks(q = query, limit = 50) }) {
                is ApiResult.Success -> {
                    val books = result.data.items.map { it.book }
                    bookDao.upsertAll(books.map { it.toEntity() })
                    _searchResultIds.value = books.map { it.id.toString() }
                }
                is ApiResult.Failure -> {
                    // Fall back to local Room filter silently when offline
                    _searchResultIds.value = null
                }
            }
        }
    }

    private data class LocalSnapshot(
        val books: List<BookEntity>,
        val downloadedIds: Set<String>,
        val progressByBook: Map<String, ReadingProgressEntity>,
        val baseUrl: String,
    )

    private data class FilterSnapshot(
        val filter: LibraryFilter,
        val selectedShelfId: String?,
        val shelfBookIds: Set<String>?,
        val searchQuery: String,
        val searchResultIds: List<String>?,
    )
}

fun Book.toEntity(): BookEntity {
    // Prefer PDF first if multiple formats exist, otherwise first available file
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
