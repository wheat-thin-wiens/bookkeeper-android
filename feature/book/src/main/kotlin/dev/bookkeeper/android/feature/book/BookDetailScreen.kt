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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
                        IconButton(
                            onClick = {
                                draftSuggestion = null
                                showEditDialog = true
                            },
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit metadata")
                        }
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Lookup Metadata") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    viewModel.loadMetadataSuggestions()
                                    showSuggestionsDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Clear All Highlights") },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showClearHighlightsDialog = true
                                },
                            )
                            if (state.isAdmin) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Delete Book",
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showDeleteBookDialog = true
                                    },
                                )
                            }
                        }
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
                BookCover(
                    coverUrl = state.coverUrl,
                    title = book.title,
                    formatBadge = book.primaryFileFormat,
                    isDownloaded = state.downloadedFile != null,
                    modifier = Modifier.width(124.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(book.title, style = MaterialTheme.typography.titleLarge)
                    book.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

            state.progress?.let { prog ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val pct = (prog.progress * 100).toInt().coerceIn(0, 100)
                    val pageLabel = prog.page?.let { "Page $it • " }.orEmpty()
                    Text("${pageLabel}$pct% read", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(
                        progress = { prog.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Primary actions: Read + Download/Offline
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.downloadedFile != null) {
                    Button(
                        onClick = { onOpenReader(book.id) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.MenuBook, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if ((state.progress?.progress ?: 0f) > 0f) "Continue Reading" else "Read")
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

            if (book.primaryFileFormat.equals("pdf", ignoreCase = true)) {
                OutlinedButton(
                    onClick = viewModel::importPdfHighlights,
                    enabled = !state.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Import Embedded PDF Highlights")
                }
            }

            if (!book.description.isNullOrBlank()) {
                HorizontalDivider()
                Text("Description", style = MaterialTheme.typography.titleMedium)
                Text(book.description!!, style = MaterialTheme.typography.bodyMedium)
            }

            if (book.tagsSummary.isNotBlank()) {
                HorizontalDivider()
                Text("Tags", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    book.tagsSummary.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { tag ->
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
        }
    }

    if (showEditDialog && state.book != null) {
        val current = state.book!!
        val suggestion = draftSuggestion
        EditMetadataDialog(
            initialTitle = suggestion?.title ?: current.title,
            initialAuthors = suggestion?.authors?.joinToString(", ") ?: current.authorsSummary,
            initialTags = suggestion?.tags?.joinToString(", ") ?: current.tagsSummary,
            initialDescription = suggestion?.description ?: current.description.orEmpty(),
            onDismiss = {
                showEditDialog = false
                draftSuggestion = null
            },
            onSave = { title, authors, tags, desc ->
                viewModel.updateMetadata(title, authors, tags, desc)
                showEditDialog = false
                draftSuggestion = null
            },
        )
    }

    if (showSuggestionsDialog) {
        MetadataSuggestionsDialog(
            suggestions = state.metadataSuggestions,
            isLoading = state.isLoadingSuggestions,
            onSelect = { suggestion ->
                draftSuggestion = suggestion
                showSuggestionsDialog = false
                viewModel.clearMetadataSuggestions()
                showEditDialog = true
            },
            onDismiss = {
                showSuggestionsDialog = false
                viewModel.clearMetadataSuggestions()
            },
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
        val isPdf = state.book?.primaryFileFormat.equals("pdf", ignoreCase = true)
        AlertDialog(
            onDismissRequest = { showClearHighlightsDialog = false },
            title = { Text("Clear All Highlights?") },
            text = {
                Text(
                    if (isPdf) {
                        "This deletes all of your highlights and annotations for this book and strips embedded highlights from the stored PDF."
                    } else {
                        "This deletes all of your highlights and annotations for this book."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllHighlights()
                        showClearHighlightsDialog = false
                    },
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHighlightsDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showDeleteBookDialog) {
        val title = state.book?.title.orEmpty()
        AlertDialog(
            onDismissRequest = { showDeleteBookDialog = false },
            title = { Text("Delete Book?") },
            text = {
                Text("Permanently delete \"$title\" from the server catalog? This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook()
                        showDeleteBookDialog = false
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteBookDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun EditMetadataDialog(
    initialTitle: String,
    initialAuthors: String,
    initialTags: String,
    initialDescription: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var authors by remember(initialAuthors) { mutableStateOf(initialAuthors) }
    var tags by remember(initialTags) { mutableStateOf(initialTags) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Metadata") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = authors,
                    onValueChange = { authors = it },
                    label = { Text("Authors (comma-separated)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    minLines = 3,
                    maxLines = 5,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, authors, tags, description) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun NewCategoryDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, description) },
                enabled = name.trim().isNotEmpty(),
            ) {
                Text("Create & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun MetadataSuggestionsDialog(
    suggestions: List<MetadataSuggestion>,
    isLoading: Boolean,
    onSelect: (MetadataSuggestion) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Metadata Suggestions") },
        text = {
            when {
                isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                suggestions.isEmpty() -> {
                    Text("No matches found from external providers.")
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(suggestions, key = { "${it.provider.value}:${it.externalId}" }) { item ->
                            ListItem(
                                headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    val sub = buildList {
                                        if (item.authors.isNotEmpty()) add(item.authors.joinToString(", "))
                                        item.publishedDate?.let { add(it) }
                                        add(item.provider.value)
                                    }.joinToString(" • ")
                                    Text(sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.clickable { onSelect(item) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
