package dev.bookkeeper.android.feature.ingest

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.generated.models.DuplicateMatch
import dev.bookkeeper.android.core.network.generated.models.ExtractedMetadataSummary
import dev.bookkeeper.android.core.network.generated.models.IngestResult
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class DuplicateMatchUi(
    val bookId: String,
    val title: String,
    val subtitle: String?,
    val authorsText: String,
    val coverUrl: String?,
    val matchReasonLabel: String,
    val metaDetails: String,
    val suggestionAttribution: String?,
)

data class DuplicateConflictUi(
    val errorMessage: String,
    val extractedSummary: String?,
    val matches: List<DuplicateMatchUi>,
)

data class UploadQueueItemUi(
    val id: String,
    val displayTitle: String,
    val subtitle: String,
    val status: UploadStatus,
    val isExactDuplicate: Boolean,
    val bookId: String?,
    val highlightsChoice: UploadHighlightsChoice?,
    val conflict: DuplicateConflictUi?,
    val error: String?,
    val canRetry: Boolean,
)

data class ActiveHighlightPromptUi(
    val itemId: String,
    val bookTitle: String,
    val highlightCount: Int,
)

data class IngestUiState(
    val items: List<UploadQueueItemUi> = emptyList(),
    val activeUploadCount: Int = 0,
    val conflictCount: Int = 0,
    val attentionCount: Int = 0,
    val hasFinished: Boolean = false,
    val activeHighlightPrompt: ActiveHighlightPromptUi? = null,
    val isApplyingHighlightChoice: Boolean = false,
    val highlightChoiceError: String? = null,
)

@HiltViewModel
class IngestViewModel @Inject constructor(
    private val queueManager: UploadQueueManager,
    private val assetUrlProvider: AssetUrlProvider,
) : ViewModel() {

    val uiState: StateFlow<IngestUiState> = combine(
        queueManager.state,
        assetUrlProvider.serverBaseUrl,
    ) { queueState, baseUrl ->
        val uiItems = queueState.items.map { item ->
            item.toUi(baseUrl)
        }
        val activePrompt = queueState.highlightPrompts.firstOrNull()?.let { prompt ->
            ActiveHighlightPromptUi(
                itemId = prompt.itemId,
                bookTitle = prompt.result.book.title,
                highlightCount = prompt.result.embeddedHighlightCount,
            )
        }
        IngestUiState(
            items = uiItems,
            activeUploadCount = queueState.activeUploadCount,
            conflictCount = queueState.conflictCount,
            attentionCount = queueState.attentionCount,
            hasFinished = queueState.hasFinished,
            activeHighlightPrompt = activePrompt,
            isApplyingHighlightChoice = queueState.isApplyingHighlightChoice,
            highlightChoiceError = queueState.highlightChoiceError,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IngestUiState())

    fun enqueueDocuments(uris: List<Uri>) {
        queueManager.enqueueUris(uris)
    }

    fun retryItem(itemId: String) {
        queueManager.retryItem(itemId)
    }

    fun forceUploadItem(itemId: String) {
        queueManager.forceUploadItem(itemId)
    }

    fun skipConflict(itemId: String) {
        queueManager.skipConflict(itemId)
    }

    fun skipAllConflicts() {
        queueManager.skipAllConflicts()
    }

    fun forceUploadAllConflicts() {
        queueManager.forceUploadAllConflicts()
    }

    fun clearFinished() {
        queueManager.clearFinished()
    }

    fun resolveHighlightPrompt(choice: UploadHighlightsChoice) {
        queueManager.resolveHighlightPrompt(choice)
    }

    fun resetQueue() {
        queueManager.reset()
    }

    private fun UploadQueueItem.toUi(baseUrl: String): UploadQueueItemUi {
        val ingestResult: IngestResult? = result
        val displayTitle = ingestResult?.book?.title ?: file.displayName
        val subtitle = when {
            ingestResult != null -> {
                val authors = ingestResult.book.authors
                    .joinToString(", ") { it.name }
                    .ifBlank { "Unknown author" }
                "$authors • ${ingestResult.file.format.uppercase()} • ${formatBytes(ingestResult.file.sizeBytes)}"
            }
            status == UploadStatus.CONFLICT -> "${formatBytes(file.sizeBytes)} • Not uploaded yet"
            else -> formatBytes(file.sizeBytes)
        }
        val conflictUi = conflict?.let { c ->
            DuplicateConflictUi(
                errorMessage = c.error,
                extractedSummary = formatExtractedSummary(c.extractedMetadata),
                matches = c.matches.map { match -> match.toUi(baseUrl) },
            )
        }
        return UploadQueueItemUi(
            id = id,
            displayTitle = displayTitle,
            subtitle = subtitle,
            status = status,
            isExactDuplicate = ingestResult?.duplicate == true,
            bookId = ingestResult?.book?.id?.toString(),
            highlightsChoice = highlightsChoice,
            conflict = conflictUi,
            error = error,
            canRetry = status == UploadStatus.ERROR && file.cachedFile != null,
        )
    }

    private fun DuplicateMatch.toUi(baseUrl: String): DuplicateMatchUi {
        val authorsText = book.authors.joinToString(", ") { it.name }.ifBlank { "Unknown author" }
        val metaParts = buildList {
            book.files.forEach { f ->
                add("${f.format.uppercase()} • ${formatBytes(f.sizeBytes)}")
            }
            book.publishedDate?.takeIf { it.isNotBlank() }?.let { add(it) }
            book.isbn13?.takeIf { it.isNotBlank() }?.let { add("ISBN-13: $it") }
                ?: book.isbn10?.takeIf { it.isNotBlank() }?.let { add("ISBN-10: $it") }
        }
        val suggestionAttribution = matchedSuggestion?.let { suggestion ->
            val provider = formatMetadataProvider(suggestion.provider)
            val byPart = if (suggestion.authors.isNotEmpty()) {
                " by ${suggestion.authors.joinToString(", ")}"
            } else {
                ""
            }
            "Matched via $provider: \"${suggestion.title}\"$byPart"
        }
        val coverUrl = if (book.hasCover) {
            assetUrlProvider.coverUrlForBase(
                baseUrl = baseUrl,
                bookId = book.id.toString(),
                cacheBust = book.updatedAt.ifBlank { null },
            )
        } else {
            null
        }
        return DuplicateMatchUi(
            bookId = book.id.toString(),
            title = book.title,
            subtitle = book.subtitle?.takeIf { it.isNotBlank() },
            authorsText = authorsText,
            coverUrl = coverUrl,
            matchReasonLabel = formatDuplicateMatchReason(matchReason),
            metaDetails = metaParts.joinToString(" • "),
            suggestionAttribution = suggestionAttribution,
        )
    }

    private fun formatExtractedSummary(extracted: ExtractedMetadataSummary): String? {
        val parts = buildList {
            extracted.title.trim().takeIf { it.isNotEmpty() }?.let { add("\"$it\"") }
            if (extracted.authors.isNotEmpty()) add(extracted.authors.joinToString(", "))
            extracted.isbn13?.takeIf { it.isNotBlank() }?.let { add("ISBN-13: $it") }
                ?: extracted.isbn10?.takeIf { it.isNotBlank() }?.let { add("ISBN-10: $it") }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }
}
