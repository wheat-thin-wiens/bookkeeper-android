package dev.bookkeeper.android.feature.book

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import dev.bookkeeper.android.core.ui.components.BookCover
import dev.bookkeeper.android.core.ui.components.ErrorBanner
import dev.bookkeeper.android.core.ui.components.LoadingState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    onBack: () -> Unit,
    onOpenReader: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BookDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showEditDialog by remember { mutableStateOf(false) }
    var draftSuggestion by remember { mutableStateOf<MetadataSuggestion?>(null) }
    var showSuggestionsDialog by remember { mutableStateOf(false) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var showClearHighlightsDialog by remember { mutableStateOf(false) }
    var showDeleteBookDialog by remember { mutableStateOf(false) }
    var showCoverPreview by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    LaunchedEffect(state.isDeleted) {
        if (state.isDeleted) {
            onBack()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.book?.title ?: "Book",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.book != null) {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Book actions")
                        }
                        BookActionsDropdownMenu(
                            expanded = showOverflowMenu,
                            state = state,
                            onDismiss = { showOverflowMenu = false },
                            onMarkAsRead = {
                                showOverflowMenu = false
                                viewModel.markAsRead()
                            },
                            onMarkAsUnread = {
                                showOverflowMenu = false
                                viewModel.markAsUnread()
                            },
                            onEditMetadata = {
                                showOverflowMenu = false
                                draftSuggestion = null
                                showEditDialog = true
                            },
                            onEditFromSuggestions = {
                                showOverflowMenu = false
                                viewModel.loadMetadataSuggestions()
                                showSuggestionsDialog = true
                            },
                            onSetCoverFromPage = {
                                showOverflowMenu = false
                                viewModel.openCoverPicker()
                            },
                            onClearAllHighlights = {
                                showOverflowMenu = false
                                showClearHighlightsDialog = true
                            },
                            onDeleteBook = {
                                showOverflowMenu = false
                                showDeleteBookDialog = true
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        val book = state.book
        if (book == null && state.isLoading) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        if (book == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
            ) {
                ErrorBanner(
                    message = state.error ?: "Book not found",
                    onRetry = viewModel::refresh,
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.error?.let { ErrorBanner(message = it, onRetry = viewModel::refresh) }
            state.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                val hasCoverImage = !state.coverUrl.isNullOrBlank()
                BookCover(
                    coverUrl = state.coverUrl,
                    title = book.title,
                    formatBadge = book.primaryFileFormat,
                    isDownloaded = state.downloadedFile != null,
                    modifier = Modifier
                        .width(124.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (hasCoverImage) {
                                Modifier.clickable(
                                    onClickLabel = "Preview cover",
                                    onClick = { showCoverPreview = true },
                                )
                            } else {
                                Modifier
                            }
                        ),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge)
                    book.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (book.authorsSummary.isNotBlank()) {
                        Text(book.authorsSummary, style = MaterialTheme.typography.titleSmall)
                    }
                    book.seriesName?.let { series ->
                        val idx = book.seriesIndex?.let { " #${if (it % 1.0 == 0.0) it.toInt() else it}" }.orEmpty()
                        Text("$series$idx", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    val details = buildList {
                        book.primaryFileFormat?.uppercase()?.let { add(it) }
                        book.primaryFilePageCount?.let { add("$it pages") }
                        book.primaryFileSizeBytes?.let { add("%.1f MB".format(it / 1_000_000.0)) }
                    }
                    if (details.isNotEmpty()) {
                        Text(
                            text = details.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val progress = state.progress
            when {
                state.isRead -> {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Read",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                progress != null && progress.status.equals("reading", ignoreCase = true) -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val pct = (progress.progress * 100).toInt().coerceIn(0, 100)
                        val pageLabel = progress.page?.let { "Page $it • " }.orEmpty()
                        Text("${pageLabel}$pct% read", style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(
                            progress = { progress.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Primary actions: Read + Download/Offline
            val isCurrentlyReading = progress?.status.equals("reading", ignoreCase = true)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.downloadedFile != null) {
                    Button(
                        onClick = { onOpenReader(book.id) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isCurrentlyReading) "Continue Reading" else "Read")
                    }
                    OutlinedButton(onClick = viewModel::removeLocalCopy) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove offline copy")
                    }
                } else {
                    Button(
                        onClick = { viewModel.downloadBook(cleanPdf = false) },
                        enabled = !state.isDownloading && book.primaryFileId != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.isDownloading) {
                                "Downloading ${state.downloadProgress ?: 0}%…"
                            } else {
                                "Download to Read"
                            }
                        )
                    }
                }
            }

            if (state.isDownloading) {
                LinearProgressIndicator(
                    progress = { (state.downloadProgress ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedButton(
                onClick = viewModel::toggleReadingList,
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (state.isInReadingList) {
                        Icons.Outlined.BookmarkAdded
                    } else {
                        Icons.Outlined.BookmarkAdd
                    },
                    contentDescription = null,
                )
                Spacer(Modifier.width(8.dp))
                Text(if (state.isInReadingList) "In Reading List" else "Add to Reading List")
            }

            if (!book.description.isNullOrBlank()) {
                HorizontalDivider()
                Text("Description", style = MaterialTheme.typography.titleMedium)
                Text(book.description!!, style = MaterialTheme.typography.bodyMedium)
            }

            val tags = parseTagsSummary(book.tagsSummary)
            if (tags.isNotEmpty()) {
                HorizontalDivider()
                Text("Tags", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag ->
                        AssistChip(onClick = {}, label = { Text(tag) })
                    }
                }
            }

            HorizontalDivider()
            Text("Categories", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                state.allCategories.forEach { category ->
                    val idStr = category.id.toString()
                    FilterChip(
                        selected = idStr in state.bookCategoryIds,
                        onClick = { viewModel.toggleCategory(idStr) },
                        label = { Text(category.name) },
                    )
                }
                AssistChip(
                    onClick = { showNewCategoryDialog = true },
                    label = { Text("New Category") },
                    leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                )
            }

            BookHighlightsSection(
                highlightedQuotes = state.highlightedQuotes,
                hasPdfFile = state.hasPdfFile,
                isLoading = state.isLoadingHighlights,
                error = state.highlightsError,
                isImportingPdf = state.isImportingPdfHighlights,
                importNotice = state.pdfImportNotice,
                importError = state.pdfImportError,
                newlyImportedIds = state.newlyImportedHighlightIds,
                onImportPdfHighlights = viewModel::importPdfHighlights,
                onRetry = viewModel::retryLoadHighlights,
            )
        }
    }

    if (showEditDialog && state.book != null) {
        EditMetadataDialog(
            book = state.book!!,
            availableTags = state.availableTags,
            initialSuggestion = draftSuggestion,
            isSaving = state.isSavingMetadata,
            error = state.error,
            onDismiss = {
                showEditDialog = false
                draftSuggestion = null
            },
            onSave = { form ->
                viewModel.updateMetadata(form) {
                    showEditDialog = false
                    draftSuggestion = null
                }
            },
        )
    }

    if (showSuggestionsDialog && state.book != null) {
        MetadataSuggestionsDialog(
            bookTitle = state.book!!.title,
            suggestions = state.metadataSuggestions,
            warnings = state.metadataWarnings,
            isLoading = state.isLoadingSuggestions,
            error = state.suggestionsError,
            applyingSuggestionKey = state.applyingSuggestionKey,
            onApply = { suggestion, applyCover ->
                viewModel.applyMetadataSuggestion(suggestion, applyCover) {
                    showSuggestionsDialog = false
                }
            },
            onReviewInEditor = { suggestion ->
                draftSuggestion = suggestion
                showSuggestionsDialog = false
                viewModel.clearMetadataSuggestions()
                showEditDialog = true
            },
            onRefresh = viewModel::loadMetadataSuggestions,
            onDismiss = {
                showSuggestionsDialog = false
                viewModel.clearMetadataSuggestions()
            },
        )
    }

    state.coverPicker?.let { pickerState ->
        PickCoverPageDialog(
            bookTitle = state.book?.title.orEmpty(),
            pickerState = pickerState,
            onPrevious = viewModel::previousCoverPage,
            onNext = viewModel::nextCoverPage,
            onSelect = viewModel::selectCurrentCoverPage,
            onDismiss = viewModel::closeCoverPicker,
        )
    }

    if (showNewCategoryDialog) {
        NewCategoryDialog(
            onDismiss = { showNewCategoryDialog = false },
            onCreate = { name, description ->
                viewModel.createCategoryAndAddBook(name, description)
                showNewCategoryDialog = false
            },
        )
    }

    if (showClearHighlightsDialog) {
        ClearHighlightsDialog(
            bookTitle = state.book?.title.orEmpty(),
            highlightCount = state.highlightCount,
            isPdf = state.hasPdfFile,
            isClearing = state.isClearingHighlights,
            onConfirm = {
                viewModel.clearAllHighlights {
                    showClearHighlightsDialog = false
                }
            },
            onDismiss = { showClearHighlightsDialog = false },
        )
    }

    if (showDeleteBookDialog) {
        DeleteBookDialog(
            bookTitle = state.book?.title.orEmpty(),
            isDeleting = state.isDeletingBook,
            onConfirm = {
                viewModel.deleteBook()
                showDeleteBookDialog = false
            },
            onDismiss = { showDeleteBookDialog = false },
        )
    }

    val previewCoverUrl = state.coverUrl
    if (showCoverPreview && !previewCoverUrl.isNullOrBlank()) {
        FullScreenCoverPreviewDialog(
            coverUrl = previewCoverUrl,
            bookTitle = state.book?.title.orEmpty(),
            onDismiss = { showCoverPreview = false },
        )
    }
}

@Composable
private fun BookActionsDropdownMenu(
    expanded: Boolean,
    state: BookDetailUiState,
    onDismiss: () -> Unit,
    onMarkAsRead: () -> Unit,
    onMarkAsUnread: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditFromSuggestions: () -> Unit,
    onSetCoverFromPage: () -> Unit,
    onClearAllHighlights: () -> Unit,
    onDeleteBook: () -> Unit,
) {
    val clearHighlightsEnabled = state.highlightCount > 0 && !state.isClearingHighlights
    val clearHighlightsColor = MaterialTheme.colorScheme.error.copy(
        alpha = if (clearHighlightsEnabled) 1f else 0.38f,
    )
    val deleteBookEnabled = !state.isDeletingBook
    val deleteBookColor = MaterialTheme.colorScheme.error.copy(
        alpha = if (deleteBookEnabled) 1f else 0.38f,
    )

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        // Section 1: Reading status
        DropdownMenuItem(
            text = { Text("Mark as read") },
            leadingIcon = { Icon(Icons.Outlined.Check, contentDescription = null) },
            enabled = !state.isRead && !state.isUpdatingStatus,
            onClick = onMarkAsRead,
        )
        DropdownMenuItem(
            text = { Text("Mark as unread") },
            leadingIcon = { Icon(Icons.Outlined.Replay, contentDescription = null) },
            enabled = !state.isUnread && !state.isUpdatingStatus,
            onClick = onMarkAsUnread,
        )

        HorizontalDivider()

        // Section 2: Metadata & cover
        DropdownMenuItem(
            text = { Text("Edit metadata") },
            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
            onClick = onEditMetadata,
        )
        DropdownMenuItem(
            text = { Text("Edit from suggestions") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            onClick = onEditFromSuggestions,
        )
        if (state.hasPdfFile) {
            DropdownMenuItem(
                text = { Text("Set cover from page") },
                leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null) },
                onClick = onSetCoverFromPage,
            )
        }

        HorizontalDivider()

        // Section 3: Destructive actions
        DropdownMenuItem(
            text = {
                Text(
                    text = "Clear all highlights",
                    color = clearHighlightsColor,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = clearHighlightsColor,
                )
            },
            enabled = clearHighlightsEnabled,
            onClick = onClearAllHighlights,
        )
        if (state.isAdmin) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Delete book",
                        color = deleteBookColor,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = deleteBookColor,
                    )
                },
                enabled = deleteBookEnabled,
                onClick = onDeleteBook,
            )
        }
    }
}
