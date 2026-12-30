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
import dev.bookkeeper.android.core.network.safeApiCall
import dev.bookkeeper.android.core.storage.LibrarySortOption
import dev.bookkeeper.android.core.storage.ServerConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryFilter {
    ALL,
    READING,
    READING_LIST,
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
    val isRead: Boolean = false,
)

data class LibraryUiState(
    val books: List<LibraryBookItem> = emptyList(),
    val selectedFilter: LibraryFilter = LibraryFilter.ALL,
    val sortOption: LibrarySortOption = LibrarySortOption.TITLE,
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
    private val serverConfigStore: ServerConfigStore,
) : ViewModel() {

    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _readingListOrder = MutableStateFlow<List<String>>(emptyList())
    private val _searchQuery = MutableStateFlow("")
    private val _searchResultIds = MutableStateFlow<List<String>?>(null)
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
        _searchQuery,
        _searchResultIds,
    ) { filter, query, searchIds ->
        FilterSnapshot(filter, query, searchIds)
    }

    private val remoteMeta = combine(
        _readingListOrder,
        serverConfigStore.librarySortOption,
        _isRefreshing,
        _error,
    ) { readingListOrder, sortOption, refreshing, error ->
        RemoteMeta(readingListOrder, sortOption, refreshing, error)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        localData,
        filterState,
        remoteMeta,
    ) { local, filters, meta ->
        val readingListRank = meta.readingListOrder.withIndex().associate { (index, id) -> id to index }

        val entries = local.books.map { entity ->
            val prog = local.progressByBook[entity.id]
            entity to LibraryBookItem(
                id = entity.id,
                title = entity.title,
                authors = entity.authorsSummary,
                coverUrl = if (entity.hasCover) {
                    assetUrlProvider.coverUrlForBase(
                        baseUrl = local.baseUrl,
                        bookId = entity.id,
                        cacheBust = entity.updatedAt.ifBlank { null },
                    )
                } else {
                    null
                },
                primaryFormat = entity.primaryFileFormat,
                pageCount = entity.primaryFilePageCount,
                isDownloaded = entity.id in local.downloadedIds,
                progress = prog?.progress,
                currentPage = prog?.page,
                isRead = prog?.status.equals("finished", ignoreCase = true),
            )
        }

        val filtered = entries.filter { (_, item) ->
            val matchesFilter = when (filters.filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.DOWNLOADED -> item.isDownloaded
                LibraryFilter.READING -> !item.isRead && (item.progress ?: 0f) > 0f && (item.progress ?: 0f) < 1f
                LibraryFilter.READING_LIST -> item.id in readingListRank
            }
            val matchesSearch = when {
                filters.searchQuery.isBlank() -> true
                filters.searchResultIds != null -> item.id in filters.searchResultIds
                else -> item.title.contains(filters.searchQuery, ignoreCase = true) ||
                    item.authors.contains(filters.searchQuery, ignoreCase = true)
            }
            matchesFilter && matchesSearch
        }

        val ordered = when {
            filters.filter == LibraryFilter.READING_LIST -> {
                filtered.sortedBy { (_, item) -> readingListRank[item.id] ?: Int.MAX_VALUE }
            }
            else -> sortBookEntries(filtered, meta.sortOption)
        }.map { it.second }

        LibraryUiState(
            books = ordered,
            selectedFilter = filters.filter,
            sortOption = meta.sortOption,
            searchQuery = filters.searchQuery,
            isRefreshing = meta.isRefreshing,
            error = meta.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _error.value = null

            val allBooks = mutableListOf<BookEntity>()
            var offset = 0
            val pageSize = 100
            var fetchFailed = false
            while (true) {
                when (val booksResult = safeApiCall { api.listBooks(limit = pageSize, offset = offset) }) {
                    is ApiResult.Success -> {
                        val pageItems = booksResult.data.items
                        allBooks.addAll(pageItems.map { it.toEntity() })
                        offset += pageItems.size
                        if (pageItems.isEmpty() || offset >= booksResult.data.total) {
                            break
                        }
                    }
                    is ApiResult.Failure -> {
                        _error.value = booksResult.message
                        fetchFailed = true
                        break
                    }
                }
            }
            if (!fetchFailed) {
                bookDao.upsertAll(allBooks)
            }

            val pendingIds = progressDao.getPendingSync().map { it.bookId }.toSet()
            var progressOffset = 0
            while (true) {
                val progressResult = safeApiCall {
                    api.listReadingProgress(limit = pageSize, offset = progressOffset)
                }
                if (progressResult !is ApiResult.Success) break
                val pageItems = progressResult.data.items
                val entities = pageItems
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
                if (entities.isNotEmpty()) {
                    progressDao.upsertAll(entities)
                }
                if (pageItems.size < pageSize) break
                progressOffset += pageItems.size
            }

            val readingListResult = safeApiCall { api.listReadingList() }
            if (readingListResult is ApiResult.Success) {
                val sorted = readingListResult.data.items.sortedBy { it.position }
                _readingListOrder.value = sorted.map { it.bookId.toString() }
                val listBooks = sorted.mapNotNull { it.book?.toEntity() }
                if (listBooks.isNotEmpty()) {
                    bookDao.upsertAll(listBooks)
                }
            }

            _isRefreshing.value = false
        }
    }

    fun selectFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun selectSortOption(option: LibrarySortOption) {
        viewModelScope.launch {
            serverConfigStore.setLibrarySortOption(option)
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
        val searchQuery: String,
        val searchResultIds: List<String>?,
    )

    private data class RemoteMeta(
        val readingListOrder: List<String>,
        val sortOption: LibrarySortOption,
        val isRefreshing: Boolean,
        val error: String?,
    )
}

internal fun sortBookEntries(
    entries: List<Pair<BookEntity, LibraryBookItem>>,
    sortOption: LibrarySortOption,
): List<Pair<BookEntity, LibraryBookItem>> = when (sortOption) {
    LibrarySortOption.TITLE -> entries.sortedWith(
        compareBy(String.CASE_INSENSITIVE_ORDER) { (entity, _) ->
            entity.sortTitle.ifBlank { entity.title }
        }
    )
    LibrarySortOption.AUTHOR_LAST_NAME -> entries.sortedWith(
        compareBy<Pair<BookEntity, LibraryBookItem>> { (entity, _) ->
            authorLastNameSortKey(entity).isEmpty()
        }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { (entity, _) ->
                authorLastNameSortKey(entity)
            }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { (entity, _) ->
                entity.sortTitle.ifBlank { entity.title }
            }
    )
    LibrarySortOption.RECENTLY_ADDED -> entries.sortedWith(
        compareByDescending<Pair<BookEntity, LibraryBookItem>> { (entity, _) ->
            entity.createdAt.ifBlank { entity.updatedAt }
        }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { (entity, _) ->
                entity.sortTitle.ifBlank { entity.title }
            }
    )
}

internal fun authorLastNameSortKey(entity: BookEntity): String {
    val serverSortName = entity.authorSortName.trim()
    if (serverSortName.isNotEmpty()) return serverSortName

    val primaryAuthor = entity.authorsSummary
        .substringBefore(",")
        .trim()
    if (primaryAuthor.isEmpty()) return ""

    val parts = primaryAuthor.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.size <= 1) return primaryAuthor
    val lastName = parts.last()
    val givenNames = parts.dropLast(1).joinToString(" ")
    return "$lastName, $givenNames"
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
