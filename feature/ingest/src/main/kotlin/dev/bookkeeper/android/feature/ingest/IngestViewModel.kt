package dev.bookkeeper.android.feature.ingest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.IngestResult
import dev.bookkeeper.android.core.network.safeApiCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class IngestUiState(
    val isUploading: Boolean = false,
    val lastResult: IngestResult? = null,
    val pendingHighlightImportBookId: UUID? = null,
    val embeddedHighlightCount: Int = 0,
    val statusMessage: String? = null,
    val error: String? = null,
)

@HiltViewModel
class IngestViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: DefaultApi,
    private val bookDao: BookDao,
) : ViewModel() {

    private val _uiState = MutableStateFlow(IngestUiState())
    val uiState: StateFlow<IngestUiState> = _uiState.asStateFlow()

    fun uploadDocument(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUploading = true, error = null, statusMessage = null) }
            val tempFile = withContext(Dispatchers.IO) { copyUriToTempFile(uri) }
            if (tempFile == null) {
                _uiState.update { it.copy(isUploading = false, error = "Unable to read selected file") }
                return@launch
            }

            try {
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val part = MultipartBody.Part.createFormData(
                    name = "file",
                    filename = tempFile.name,
                    body = tempFile.asRequestBody(mimeType.toMediaTypeOrNull()),
                )
                when (val result = safeApiCall { api.uploadBook(file = part) }) {
                    is ApiResult.Failure -> {
                        _uiState.update { it.copy(isUploading = false, error = result.message) }
                    }
                    is ApiResult.Success -> {
                        val ingest = result.data
                        bookDao.upsert(ingest.book.toEntity())
                        val status = if (ingest.duplicate) {
                            "Already in library: ${ingest.book.title}"
                        } else {
                            "Uploaded: ${ingest.book.title}"
                        }
                        _uiState.update {
                            it.copy(
                                isUploading = false,
                                lastResult = ingest,
                                pendingHighlightImportBookId = if (ingest.embeddedHighlightCount > 0) ingest.book.id else null,
                                embeddedHighlightCount = ingest.embeddedHighlightCount,
                                statusMessage = status,
                            )
                        }
                    }
                }
            } finally {
                tempFile.delete()
            }
        }
    }

    fun importEmbeddedHighlights() {
        val bookId = _uiState.value.pendingHighlightImportBookId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploading = true, error = null) }
            when (val result = safeApiCall { api.importPDFHighlights(bookId) }) {
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUploading = false,
                            pendingHighlightImportBookId = null,
                            error = result.message,
                        )
                    }
                }
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUploading = false,
                            pendingHighlightImportBookId = null,
                            embeddedHighlightCount = 0,
                            statusMessage = "Imported ${result.data.imported} PDF highlights",
                        )
                    }
                }
            }
        }
    }

    fun resetEmbeddedHighlights() {
        val bookId = _uiState.value.pendingHighlightImportBookId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploading = true, error = null) }
            when (val result = safeApiCall { api.deleteAllAnnotations(bookId) }) {
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUploading = false,
                            pendingHighlightImportBookId = null,
                            embeddedHighlightCount = 0,
                            error = result.message,
                        )
                    }
                }
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUploading = false,
                            pendingHighlightImportBookId = null,
                            embeddedHighlightCount = 0,
                            statusMessage = "Stripped embedded PDF highlights",
                        )
                    }
                }
            }
        }
    }

    fun dismissHighlightPrompt() {
        _uiState.update { it.copy(pendingHighlightImportBookId = null, embeddedHighlightCount = 0) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null, error = null) }
    }

    private fun Book.toEntity(): BookEntity {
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

    private fun copyUriToTempFile(uri: Uri): File? {
        val displayName = queryDisplayName(uri) ?: "upload.pdf"
        val outFile = File(context.cacheDir, displayName)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            outFile
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
}
