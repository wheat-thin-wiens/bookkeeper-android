package dev.bookkeeper.android.feature.ingest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.infrastructure.Serializer
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.Error as ApiError
import dev.bookkeeper.android.core.network.generated.models.IngestResult
import dev.bookkeeper.android.core.network.generated.models.PotentialDuplicateConflict
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

enum class UploadStatus {
    QUEUED,
    UPLOADING,
    CONFLICT,
    SKIPPED,
    DONE,
    ERROR,
}

data class StagedUploadFile(
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val cachedFile: File?,
)

data class UploadQueueItem(
    val id: String,
    val file: StagedUploadFile,
    val status: UploadStatus,
    val force: Boolean = false,
    val result: IngestResult? = null,
    val conflict: PotentialDuplicateConflict? = null,
    val highlightsChoice: UploadHighlightsChoice? = null,
    val error: String? = null,
)

data class PendingHighlightPrompt(
    val itemId: String,
    val file: StagedUploadFile,
    val result: IngestResult,
    val force: Boolean = false,
)

data class UploadQueueState(
    val items: List<UploadQueueItem> = emptyList(),
    val highlightPrompts: List<PendingHighlightPrompt> = emptyList(),
    val isApplyingHighlightChoice: Boolean = false,
    val highlightChoiceError: String? = null,
) {
    val activeUploadCount: Int
        get() = items.count { it.status == UploadStatus.QUEUED || it.status == UploadStatus.UPLOADING }

    val conflictCount: Int
        get() = items.count { it.status == UploadStatus.CONFLICT }

    val attentionCount: Int
        get() = conflictCount + highlightPrompts.size

    val hasFinished: Boolean
        get() = items.any {
            it.status == UploadStatus.DONE ||
                it.status == UploadStatus.ERROR ||
                it.status == UploadStatus.SKIPPED
        }
}

sealed interface UploadBookOutcome {
    data class Ingested(val result: IngestResult) : UploadBookOutcome
    data class PotentialDuplicate(val conflict: PotentialDuplicateConflict) : UploadBookOutcome
    data class Failure(val message: String) : UploadBookOutcome
}

internal fun interface BookUploadExecutor {
    suspend fun upload(
        file: StagedUploadFile,
        highlights: UploadHighlightsChoice?,
        force: Boolean,
    ): UploadBookOutcome
}

@Singleton
class UploadQueueManager internal constructor(
    private val uploadExecutor: BookUploadExecutor,
    private val stageUri: suspend (itemId: String, uri: Uri) -> StagedUploadFile?,
    private val onBookIngested: suspend (Book) -> Unit,
    private val clearAllStagedDir: () -> Unit,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        api: DefaultApi,
        bookDao: BookDao,
    ) : this(
        uploadExecutor = BookUploadExecutor { file, highlights, force ->
            uploadStagedBook(api, file, highlights, force)
        },
        stageUri = { itemId, uri ->
            stageUriToCache(context, itemId, uri)
        },
        onBookIngested = { book ->
            bookDao.upsert(book.toBookEntity())
        },
        clearAllStagedDir = {
            File(context.cacheDir, STAGED_UPLOADS_DIR).deleteRecursively()
        },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ioDispatcher = Dispatchers.IO,
    )

    private val _state = MutableStateFlow(UploadQueueState())
    val state: StateFlow<UploadQueueState> = _state.asStateFlow()

    private val pendingQueue = ArrayDeque<String>()
    private var isProcessing = false
    private val generation = AtomicInteger(0)

    fun enqueueUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val runGeneration = generation.get()
        scope.launch {
            val stagedEntries = withContext(ioDispatcher) {
                uris.map { uri ->
                    val itemId = UUID.randomUUID().toString()
                    val staged = stageUri(itemId, uri)
                    itemId to staged
                }
            }
            if (generation.get() != runGeneration) {
                stagedEntries.forEach { (_, staged) -> cleanupStagedFile(staged) }
                return@launch
            }
            val newItems = stagedEntries.map { (itemId, staged) ->
                if (staged == null) {
                    UploadQueueItem(
                        id = itemId,
                        file = StagedUploadFile(
                            displayName = "Selected file",
                            sizeBytes = 0L,
                            mimeType = "application/octet-stream",
                            cachedFile = null,
                        ),
                        status = UploadStatus.ERROR,
                        error = "Unable to read selected file",
                    )
                } else {
                    UploadQueueItem(
                        id = itemId,
                        file = staged,
                        status = UploadStatus.QUEUED,
                    )
                }
            }
            _state.update { prev ->
                prev.copy(items = newItems + prev.items)
            }
            newItems.filter { it.status == UploadStatus.QUEUED }.forEach { item ->
                pendingQueue.addLast(item.id)
            }
            drainQueue()
        }
    }

    internal fun enqueueStagedFiles(files: List<StagedUploadFile>) {
        if (files.isEmpty()) return
        val newItems = files.map { file ->
            UploadQueueItem(
                id = UUID.randomUUID().toString(),
                file = file,
                status = UploadStatus.QUEUED,
            )
        }
        _state.update { prev ->
            prev.copy(items = newItems + prev.items)
        }
        newItems.forEach { pendingQueue.addLast(it.id) }
        drainQueue()
    }

    fun retryItem(itemId: String) {
        val existing = _state.value.items.firstOrNull { it.id == itemId } ?: return
        if (existing.status != UploadStatus.ERROR) return
        if (existing.file.cachedFile == null) return

        updateItem(itemId) { entry ->
            entry.copy(
                status = UploadStatus.QUEUED,
                conflict = null,
                error = null,
            )
        }
        pendingQueue.addLast(itemId)
        drainQueue()
    }

    fun forceUploadItem(itemId: String) {
        val existing = _state.value.items.firstOrNull { it.id == itemId } ?: return
        if (existing.status != UploadStatus.CONFLICT) return

        updateItem(itemId) { entry ->
            entry.copy(
                status = UploadStatus.QUEUED,
                force = true,
                conflict = null,
                error = null,
            )
        }
        pendingQueue.addLast(itemId)
        drainQueue()
    }

    fun skipConflict(itemId: String) {
        val existing = _state.value.items.firstOrNull { it.id == itemId } ?: return
        if (existing.status != UploadStatus.CONFLICT) return

        cleanupStagedFile(existing.file)
        updateItem(itemId) { entry ->
            entry.copy(
                status = UploadStatus.SKIPPED,
                conflict = null,
                error = null,
            )
        }
    }

    fun skipAllConflicts() {
        val conflicted = _state.value.items.filter { it.status == UploadStatus.CONFLICT }
        if (conflicted.isEmpty()) return

        conflicted.forEach { cleanupStagedFile(it.file) }
        _state.update { prev ->
            prev.copy(
                items = prev.items.map { entry ->
                    if (entry.status == UploadStatus.CONFLICT) {
                        entry.copy(
                            status = UploadStatus.SKIPPED,
                            conflict = null,
                            error = null,
                        )
                    } else {
                        entry
                    }
                }
            )
        }
    }

    fun forceUploadAllConflicts() {
        val conflictedIds = _state.value.items
            .filter { it.status == UploadStatus.CONFLICT }
            .map { it.id }
        if (conflictedIds.isEmpty()) return

        val conflictedSet = conflictedIds.toSet()
        _state.update { prev ->
            prev.copy(
                items = prev.items.map { entry ->
                    if (entry.id in conflictedSet) {
                        entry.copy(
                            status = UploadStatus.QUEUED,
                            force = true,
                            conflict = null,
                            error = null,
                        )
                    } else {
                        entry
                    }
                }
            )
        }
        conflictedIds.forEach { pendingQueue.addLast(it) }
        drainQueue()
    }

    fun clearFinished() {
        val activePromptIds = _state.value.highlightPrompts.map { it.itemId }.toSet()
        val toRemove = _state.value.items.filter { item ->
            item.status != UploadStatus.QUEUED &&
                item.status != UploadStatus.UPLOADING &&
                item.status != UploadStatus.CONFLICT
        }
        toRemove.forEach { item ->
            if (item.id !in activePromptIds) {
                cleanupStagedFile(item.file)
            }
        }
        _state.update { prev ->
            prev.copy(
                items = prev.items.filter { item ->
                    item.status == UploadStatus.QUEUED ||
                        item.status == UploadStatus.UPLOADING ||
                        item.status == UploadStatus.CONFLICT
                }
            )
        }
    }

    fun resolveHighlightPrompt(choice: UploadHighlightsChoice) {
        val currentState = _state.value
        val activePrompt = currentState.highlightPrompts.firstOrNull() ?: return
        if (currentState.isApplyingHighlightChoice) return

        val runGeneration = generation.get()
        _state.update {
            it.copy(
                isApplyingHighlightChoice = true,
                highlightChoiceError = null,
            )
        }

        scope.launch {
            val outcome = uploadExecutor.upload(
                file = activePrompt.file,
                highlights = choice,
                force = activePrompt.force,
            )

            if (generation.get() != runGeneration) return@launch

            when (outcome) {
                is UploadBookOutcome.PotentialDuplicate -> {
                    _state.update {
                        it.copy(
                            isApplyingHighlightChoice = false,
                            highlightChoiceError = outcome.conflict.error,
                        )
                    }
                }
                is UploadBookOutcome.Failure -> {
                    _state.update {
                        it.copy(
                            isApplyingHighlightChoice = false,
                            highlightChoiceError = outcome.message,
                        )
                    }
                }
                is UploadBookOutcome.Ingested -> {
                    onBookIngested(outcome.result.book)
                    cleanupStagedFile(activePrompt.file)
                    _state.update { prev ->
                        prev.copy(
                            isApplyingHighlightChoice = false,
                            highlightChoiceError = null,
                            items = prev.items.map { entry ->
                                if (entry.id == activePrompt.itemId) {
                                    entry.copy(
                                        result = outcome.result,
                                        highlightsChoice = choice,
                                    )
                                } else {
                                    entry
                                }
                            },
                            highlightPrompts = prev.highlightPrompts.drop(1),
                        )
                    }
                }
            }
        }
    }

    fun reset() {
        generation.incrementAndGet()
        pendingQueue.clear()
        isProcessing = false
        val previousItems = _state.value.items
        val previousPrompts = _state.value.highlightPrompts
        _state.value = UploadQueueState()
        scope.launch(ioDispatcher) {
            previousItems.forEach { cleanupStagedFile(it.file) }
            previousPrompts.forEach { cleanupStagedFile(it.file) }
            runCatching { clearAllStagedDir() }
        }
    }

    private fun drainQueue() {
        if (isProcessing) return
        isProcessing = true
        val runGeneration = generation.get()

        scope.launch {
            try {
                while (pendingQueue.isNotEmpty()) {
                    if (generation.get() != runGeneration) return@launch
                    val itemId = pendingQueue.removeFirst()
                    val item = _state.value.items.firstOrNull { it.id == itemId } ?: continue
                    if (item.status != UploadStatus.QUEUED) continue

                    if (!isSupportedBookFile(item.file.displayName, item.file.mimeType)) {
                        cleanupStagedFile(item.file)
                        updateItem(item.id) { entry ->
                            entry.copy(
                                status = UploadStatus.ERROR,
                                error = "Unsupported file type. Please upload EPUB or PDF.",
                            )
                        }
                        continue
                    }

                    updateItem(item.id) { entry ->
                        entry.copy(
                            status = UploadStatus.UPLOADING,
                            conflict = null,
                            error = null,
                        )
                    }

                    val outcome = uploadExecutor.upload(
                        file = item.file,
                        highlights = null,
                        force = item.force,
                    )

                    if (generation.get() != runGeneration) return@launch

                    when (outcome) {
                        is UploadBookOutcome.PotentialDuplicate -> {
                            updateItem(item.id) { entry ->
                                entry.copy(
                                    status = UploadStatus.CONFLICT,
                                    conflict = outcome.conflict,
                                    error = null,
                                )
                            }
                        }
                        is UploadBookOutcome.Failure -> {
                            updateItem(item.id) { entry ->
                                entry.copy(
                                    status = UploadStatus.ERROR,
                                    error = outcome.message,
                                )
                            }
                        }
                        is UploadBookOutcome.Ingested -> {
                            val result = outcome.result
                            onBookIngested(result.book)
                            val needsHighlightPrompt = result.embeddedHighlightCount > 0
                            if (!needsHighlightPrompt) {
                                cleanupStagedFile(item.file)
                            }
                            _state.update { prev ->
                                prev.copy(
                                    items = prev.items.map { entry ->
                                        if (entry.id == item.id) {
                                            entry.copy(
                                                status = UploadStatus.DONE,
                                                result = result,
                                                conflict = null,
                                                error = null,
                                            )
                                        } else {
                                            entry
                                        }
                                    },
                                    highlightPrompts = if (needsHighlightPrompt) {
                                        prev.highlightPrompts + PendingHighlightPrompt(
                                            itemId = item.id,
                                            file = item.file,
                                            result = result,
                                            force = item.force,
                                        )
                                    } else {
                                        prev.highlightPrompts
                                    },
                                )
                            }
                        }
                    }
                }
            } finally {
                if (generation.get() == runGeneration) {
                    isProcessing = false
                    if (pendingQueue.isNotEmpty()) {
                        drainQueue()
                    }
                }
            }
        }
    }

    private fun updateItem(itemId: String, updater: (UploadQueueItem) -> UploadQueueItem) {
        _state.update { prev ->
            prev.copy(
                items = prev.items.map { entry ->
                    if (entry.id == itemId) updater(entry) else entry
                }
            )
        }
    }

    private fun cleanupStagedFile(file: StagedUploadFile?) {
        val cached = file?.cachedFile ?: return
        runCatching {
            val parent = cached.parentFile
            cached.delete()
            if (parent != null && parent.parentFile?.name == STAGED_UPLOADS_DIR) {
                parent.delete()
            }
        }
    }

    companion object {
        private const val STAGED_UPLOADS_DIR = "uploads"

        private suspend fun uploadStagedBook(
            api: DefaultApi,
            stagedFile: StagedUploadFile,
            highlights: UploadHighlightsChoice?,
            force: Boolean,
        ): UploadBookOutcome = withContext(Dispatchers.IO) {
            val file = stagedFile.cachedFile
                ?.takeIf { it.exists() }
                ?: return@withContext UploadBookOutcome.Failure("Staged file is no longer available")

            val part = MultipartBody.Part.createFormData(
                name = "file",
                filename = stagedFile.displayName,
                body = file.asRequestBody(stagedFile.mimeType.toMediaTypeOrNull()),
            )
            try {
                val response = api.uploadBook(
                    file = part,
                    highlights = highlights?.apiValue,
                    force = if (force) true else null,
                )
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null) {
                        UploadBookOutcome.Ingested(body)
                    } else {
                        UploadBookOutcome.Failure("Empty server response")
                    }
                } else {
                    val rawError = response.errorBody()?.string()
                    if (response.code() == 409 && !rawError.isNullOrBlank()) {
                        val conflict = runCatching {
                            Serializer.kotlinxSerializationJson
                                .decodeFromString<PotentialDuplicateConflict>(rawError)
                        }.getOrNull()
                        if (conflict != null && conflict.code == PotentialDuplicateConflict.Code.POTENTIAL_DUPLICATE) {
                            return@withContext UploadBookOutcome.PotentialDuplicate(conflict)
                        }
                    }
                    val parsedMessage = rawError?.let {
                        runCatching {
                            Serializer.kotlinxSerializationJson.decodeFromString<ApiError>(it).error
                        }.getOrNull()
                    }
                    UploadBookOutcome.Failure(
                        parsedMessage ?: "HTTP ${response.code()}: ${response.message()}"
                    )
                }
            } catch (e: Exception) {
                UploadBookOutcome.Failure(e.message ?: "Upload failed")
            }
        }

        private fun stageUriToCache(context: Context, itemId: String, uri: Uri): StagedUploadFile? {
            val meta = queryFileMeta(context, uri)
            val displayName = meta.first?.takeIf { it.isNotBlank() } ?: "upload.pdf"
            val safeFileName = displayName.replace('/', '_').replace('\\', '_')
            val mimeType = context.contentResolver.getType(uri) ?: inferMimeType(displayName)
            val itemDir = File(File(context.cacheDir, STAGED_UPLOADS_DIR), itemId).apply { mkdirs() }
            val outFile = File(itemDir, safeFileName)
            return runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                } ?: return null
                val actualSize = outFile.length().takeIf { it > 0L } ?: meta.second ?: 0L
                StagedUploadFile(
                    displayName = displayName,
                    sizeBytes = actualSize,
                    mimeType = mimeType,
                    cachedFile = outFile,
                )
            }.onFailure {
                runCatching { itemDir.deleteRecursively() }
            }.getOrNull()
        }

        private fun queryFileMeta(context: Context, uri: Uri): Pair<String?, Long?> {
            var name: String? = null
            var size: Long? = null
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            name = cursor.getString(nameIdx)
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
            return name to size
        }

        private fun inferMimeType(displayName: String): String {
            val lower = displayName.lowercase()
            return when {
                lower.endsWith(".pdf") -> "application/pdf"
                lower.endsWith(".epub") -> "application/epub+zip"
                else -> "application/octet-stream"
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
    }
}
