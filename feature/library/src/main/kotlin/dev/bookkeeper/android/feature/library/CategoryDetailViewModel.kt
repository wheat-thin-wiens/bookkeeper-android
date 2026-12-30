package dev.bookkeeper.android.feature.library

import androidx.lifecycle.SavedStateHandle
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
import dev.bookkeeper.android.core.network.generated.models.UpdateShelfInput
import dev.bookkeeper.android.core.network.safeApiCall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class CategoryDetailUiState(
    val categoryId: String = "",
    val name: String = "",
    val description: String? = null,
    val books: List<LibraryBookItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val isDeleted: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class CategoryDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: DefaultApi,
    private val bookDao: BookDao,
    private val downloadedFileDao: DownloadedFileDao,
    private val progressDao: ReadingProgressDao,
    private val assetUrlProvider: AssetUrlProvider,
) : ViewModel() {

    val categoryId: String = checkNotNull(savedStateHandle["categoryId"])

    private val _name = MutableStateFlow("")
    private val _description = MutableStateFlow<String?>(null)
    private val _categoryBookIds = MutableStateFlow<List<String>>(emptyList())
    private val _isRefreshing = MutableStateFlow(false)
    private val _isDeleted = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)

    private val localData = combine(
        bookDao.observeAll(),
        downloadedFileDao.observeAll(),
        progressDao.observeAll(),
        assetUrlProvider.serverBaseUrl,
    ) { books, downloads, progressList, baseUrl ->
        LocalData(
            booksById = books.associateBy { it.id },
            downloadedIds = downloads.map { it.bookId }.toSet(),
            progressByBook = progressList.associateBy { it.bookId },
            baseUrl = baseUrl,
        )
    }

    private val metaData = combine(
        _name,
        _description,
        _categoryBookIds,
        _isRefreshing,
        _error,
    ) { name, desc, bookIds, refreshing, error ->
        MetaData(name, desc, bookIds, refreshing, error)
    }

    val uiState: StateFlow<CategoryDetailUiState> = combine(
        localData,
        metaData,
        _isDeleted,
    ) { local, meta, deleted ->
        val bookItems = meta.bookIds.mapNotNull { id ->
            val entity = local.booksById[id] ?: return@mapNotNull null
            val prog = local.progressByBook[id]
            LibraryBookItem(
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
        CategoryDetailUiState(
            categoryId = categoryId,
            name = meta.name,
            description = meta.description,
            books = bookItems,
            isRefreshing = meta.isRefreshing,
            isDeleted = deleted,
            error = meta.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryDetailUiState(categoryId = categoryId, isRefreshing = true))

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _error.value = null
            when (val result = safeApiCall { api.getShelf(UUID.fromString(categoryId)) }) {
                is ApiResult.Success -> {
                    val detail = result.data
                    _name.value = detail.name
                    _description.value = detail.description
                    val entities = detail.books.map { it.toEntity() }
                    bookDao.upsertAll(entities)
                    _categoryBookIds.value = entities.map { it.id }
                }
                is ApiResult.Failure -> {
                    _error.value = result.message
                }
            }
            _isRefreshing.value = false
        }
    }

    fun updateCategory(name: String, description: String?) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val trimmedDesc = description?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            _isRefreshing.value = true
            _error.value = null
            val input = UpdateShelfInput(name = trimmedName, description = trimmedDesc)
            when (val result = safeApiCall { api.updateShelf(UUID.fromString(categoryId), input) }) {
                is ApiResult.Success -> {
                    _name.value = result.data.name
                    _description.value = result.data.description
                }
                is ApiResult.Failure -> {
                    _error.value = result.message
                }
            }
            _isRefreshing.value = false
        }
    }

    fun deleteCategory() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _error.value = null
            when (val result = safeApiCall { api.deleteShelf(UUID.fromString(categoryId)) }) {
                is ApiResult.Success -> {
                    _isDeleted.value = true
                }
                is ApiResult.Failure -> {
                    _error.value = result.message
                    _isRefreshing.value = false
                }
            }
        }
    }

    private data class LocalData(
        val booksById: Map<String, BookEntity>,
        val downloadedIds: Set<String>,
        val progressByBook: Map<String, ReadingProgressEntity>,
        val baseUrl: String,
    )

    private data class MetaData(
        val name: String,
        val description: String?,
        val bookIds: List<String>,
        val isRefreshing: Boolean,
        val error: String?,
    )
}
