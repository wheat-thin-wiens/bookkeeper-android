package dev.bookkeeper.android.feature.book

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion

private fun MetadataSuggestion.Provider.displayName(): String = when (this) {
    MetadataSuggestion.Provider.OPENLIBRARY -> "Open Library"
    MetadataSuggestion.Provider.GOOGLEBOOKS -> "Google Books"
}

@Composable
internal fun EditMetadataDialog(
    book: BookEntity,
    availableTags: List<String>,
    initialSuggestion: MetadataSuggestion?,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (MetadataEditForm) -> Unit,
) {
    var title by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.title ?: book.title)
    }
    var subtitle by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.subtitle ?: book.subtitle.orEmpty())
    }
    var sortTitle by remember(book.id, initialSuggestion) {
        mutableStateOf(book.sortTitle)
    }
    var authors by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.authors?.joinToString(", ") ?: book.authorsSummary)
    }
    var publisher by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.publisher ?: book.publisher.orEmpty())
    }
    var publishedDate by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.publishedDate ?: book.publishedDate.orEmpty())
    }
    var language by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.language ?: book.language.orEmpty())
    }
    var selectedTags by remember(book.id, initialSuggestion) {
        mutableStateOf(
            initialSuggestion?.tags?.let(::normalizeTags) ?: parseTagsSummary(book.tagsSummary)
        )
    }
    var tagInput by remember(book.id, initialSuggestion) {
        mutableStateOf("")
    }
    var isbn13 by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.isbn13 ?: book.isbn13.orEmpty())
    }
    var isbn10 by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.isbn10 ?: book.isbn10.orEmpty())
    }
    var description by remember(book.id, initialSuggestion) {
        mutableStateOf(initialSuggestion?.description ?: book.description.orEmpty())
    }
    val suggestionCoverUrl = initialSuggestion?.coverUrl?.toString()?.takeIf { it.isNotBlank() }
    var applyCover by remember(book.id, initialSuggestion) {
        mutableStateOf(suggestionCoverUrl != null)
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Edit metadata", style = MaterialTheme.typography.titleLarge)
                        if (initialSuggestion != null) {
                            Text(
                                text = "Pre-filled from ${initialSuggestion.provider.displayName()} — review before saving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, enabled = !isSaving) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = {
                            title = it
                            validationError = null
                        },
                        label = { Text("Title") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = subtitle,
                        onValueChange = { subtitle = it },
                        label = { Text("Subtitle") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = sortTitle,
                        onValueChange = { sortTitle = it },
                        label = { Text("Sort title") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = authors,
                        onValueChange = { authors = it },
                        label = { Text("Authors (comma-separated)") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = publisher,
                        onValueChange = { publisher = it },
                        label = { Text("Publisher") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = publishedDate,
                            onValueChange = { publishedDate = it },
                            label = { Text("Published date") },
                            placeholder = { Text("e.g. 2021") },
                            singleLine = true,
                            enabled = !isSaving,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = language,
                            onValueChange = { language = it },
                            label = { Text("Language") },
                            placeholder = { Text("e.g. en") },
                            singleLine = true,
                            enabled = !isSaving,
                            modifier = Modifier.weight(0.75f),
                        )
                    }
                    MetadataTagsEditor(
                        selectedTags = selectedTags,
                        availableTags = availableTags,
                        tagInput = tagInput,
                        enabled = !isSaving,
                        onTagInputChange = { updated ->
                            if (',' in updated) {
                                val lastComma = updated.lastIndexOf(',')
                                val committed = updated.substring(0, lastComma)
                                val remainder = updated.substring(lastComma + 1)
                                selectedTags = addTagsFromInput(selectedTags, committed)
                                tagInput = remainder.trimStart()
                            } else {
                                tagInput = updated
                            }
                        },
                        onAddCurrentInput = {
                            if (tagInput.isNotBlank()) {
                                selectedTags = addTagsFromInput(selectedTags, tagInput)
                                tagInput = ""
                            }
                        },
                        onAddSuggestedTag = { suggested ->
                            selectedTags = addTagsFromInput(selectedTags, suggested)
                            tagInput = ""
                        },
                        onRemoveTag = { tag ->
                            selectedTags = removeTag(selectedTags, tag)
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = isbn13,
                            onValueChange = { isbn13 = it },
                            label = { Text("ISBN-13") },
                            singleLine = true,
                            enabled = !isSaving,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = isbn10,
                            onValueChange = { isbn10 = it },
                            label = { Text("ISBN-10") },
                            singleLine = true,
                            enabled = !isSaving,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description") },
                        minLines = 3,
                        maxLines = 5,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (suggestionCoverUrl != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isSaving) { applyCover = !applyCover }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = applyCover,
                                onCheckedChange = { applyCover = it },
                                enabled = !isSaving,
                            )
                            Text(
                                text = "Also replace cover image with suggestion cover",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    val displayedError = validationError ?: error
                    if (!displayedError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = displayedError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSaving) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isSaving,
                        onClick = {
                            if (title.trim().isEmpty()) {
                                validationError = "Title is required."
                                return@Button
                            }
                            val finalTags = addTagsFromInput(selectedTags, tagInput)
                            onSave(
                                MetadataEditForm(
                                    title = title,
                                    subtitle = subtitle,
                                    sortTitle = sortTitle,
                                    authorsCsv = authors,
                                    publisher = publisher,
                                    publishedDate = publishedDate,
                                    language = language,
                                    isbn13 = isbn13,
                                    isbn10 = isbn10,
                                    tags = finalTags,
                                    description = description,
                                    coverUrlToApply = if (applyCover) suggestionCoverUrl else null,
                                )
                            )
                        },
                    ) {
                        Text(if (isSaving) "Saving…" else "Save changes")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataTagsEditor(
    selectedTags: List<String>,
    availableTags: List<String>,
    tagInput: String,
    enabled: Boolean,
    onTagInputChange: (String) -> Unit,
    onAddCurrentInput: () -> Unit,
    onAddSuggestedTag: (String) -> Unit,
    onRemoveTag: (String) -> Unit,
) {
    val suggestions = remember(availableTags, selectedTags, tagInput) {
        filterTagSuggestions(
            availableTags = availableTags,
            selectedTags = selectedTags,
            query = tagInput,
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Tags",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (selectedTags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                selectedTags.forEach { tag ->
                    InputChip(
                        selected = false,
                        onClick = { onRemoveTag(tag) },
                        label = { Text(tag) },
                        enabled = enabled,
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Remove $tag",
                                modifier = Modifier.size(InputChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = tagInput,
            onValueChange = onTagInputChange,
            label = { Text("Add tag") },
            placeholder = { Text("Type a tag and tap +") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onAddCurrentInput() }),
            trailingIcon = {
                IconButton(
                    onClick = onAddCurrentInput,
                    enabled = enabled && tagInput.isNotBlank(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Add tag",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (suggestions.isNotEmpty()) {
            Text(
                text = if (tagInput.isBlank()) "Existing tags" else "Matching tags",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                suggestions.forEach { suggestion ->
                    SuggestionChip(
                        onClick = { onAddSuggestedTag(suggestion) },
                        label = { Text(suggestion) },
                        enabled = enabled,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(SuggestionChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun MetadataSuggestionsDialog(
    bookTitle: String,
    suggestions: List<MetadataSuggestion>,
    warnings: List<String>,
    isLoading: Boolean,
    error: String?,
    applyingSuggestionKey: String?,
    onApply: (MetadataSuggestion, Boolean) -> Unit,
    onReviewInEditor: (MetadataSuggestion) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    var applyCover by remember { mutableStateOf(true) }
    val isApplying = applyingSuggestionKey != null

    Dialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Metadata suggestions", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Matches from Open Library and Google Books for \"$bookTitle\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !isApplying) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!error.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                if (suggestions.isEmpty() && !isLoading) {
                                    TextButton(onClick = onRefresh) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }

                    if (warnings.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = warnings.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    when {
                        isLoading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        suggestions.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No external metadata matches found for this book.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        else -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isApplying) { applyCover = !applyCover }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = applyCover,
                                    onCheckedChange = { applyCover = it },
                                    enabled = !isApplying,
                                )
                                Text(
                                    text = "Also replace cover image when applying a suggestion that has one",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            LazyColumn(
                                modifier = Modifier.heightIn(max = 420.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(
                                    items = suggestions,
                                    key = { "${it.provider.value}:${it.externalId}" },
                                ) { item ->
                                    val key = "${item.provider.value}:${item.externalId}"
                                    SuggestionCard(
                                        suggestion = item,
                                        isThisApplying = applyingSuggestionKey == key,
                                        isAnyApplying = isApplying,
                                        onApply = { onApply(item, applyCover) },
                                        onReviewInEditor = { onReviewInEditor(item) },
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onRefresh,
                        enabled = !isLoading && !isApplying,
                    ) {
                        Text(if (isLoading) "Refreshing…" else "Refresh suggestions")
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isApplying,
                    ) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: MetadataSuggestion,
    isThisApplying: Boolean,
    isAnyApplying: Boolean,
    onApply: () -> Unit,
    onReviewInEditor: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(60.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val coverUrl = suggestion.coverUrl?.toString()
                if (!coverUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = coverUrl,
                        contentDescription = suggestion.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Text(
                                text = "No cover",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        },
                    )
                } else {
                    Text(
                        text = "No cover",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = suggestion.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        suggestion.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = suggestion.provider.displayName(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                if (suggestion.authors.isNotEmpty()) {
                    Text(
                        text = suggestion.authors.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val metaParts = buildList {
                    suggestion.publisher?.takeIf { it.isNotBlank() }?.let { add(it) }
                    suggestion.publishedDate?.takeIf { it.isNotBlank() }?.let { add(it) }
                    suggestion.isbn13?.takeIf { it.isNotBlank() }?.let { add("ISBN-13: $it") }
                        ?: suggestion.isbn10?.takeIf { it.isNotBlank() }?.let { add("ISBN-10: $it") }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                suggestion.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onApply,
                        enabled = !isAnyApplying,
                    ) {
                        Text(if (isThisApplying) "Applying…" else "Apply")
                    }
                    OutlinedButton(
                        onClick = onReviewInEditor,
                        enabled = !isAnyApplying,
                    ) {
                        Text("Review in editor")
                    }
                }
            }
        }
    }
}

@Composable
internal fun PickCoverPageDialog(
    bookTitle: String,
    pickerState: CoverPickerUiState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!pickerState.isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Choose cover page", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = bookTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (pickerState.pageCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = "${pickerState.currentPage} / ${pickerState.pageCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            enabled = !pickerState.isSaving,
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close")
                        }
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            pickerState.isLoadingDocument -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                    Text(
                                        text = "Loading preview…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            pickerState.previewBitmap != null -> {
                                Image(
                                    bitmap = pickerState.previewBitmap.asImageBitmap(),
                                    contentDescription = "Page ${pickerState.currentPage} preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White),
                                )
                                if (pickerState.isRenderingPage) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                }
                            }
                            pickerState.isRenderingPage -> {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                            }
                            else -> {
                                Text(
                                    text = "Preview unavailable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    pickerState.error?.let { err ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onPrevious,
                            enabled = !pickerState.isLoadingDocument &&
                                !pickerState.isSaving &&
                                pickerState.currentPage > 1,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Previous", maxLines = 1)
                        }
                        Button(
                            onClick = onSelect,
                            enabled = !pickerState.isLoadingDocument &&
                                !pickerState.isSaving &&
                                pickerState.pageCount > 0,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (pickerState.isSaving) "Saving…" else "Select", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onNext,
                            enabled = !pickerState.isLoadingDocument &&
                                !pickerState.isSaving &&
                                pickerState.pageCount > 0 &&
                                pickerState.currentPage < pickerState.pageCount,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Next", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NewCategoryDialog(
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
internal fun ClearHighlightsDialog(
    bookTitle: String,
    highlightCount: Int,
    isPdf: Boolean,
    isClearing: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isClearing) onDismiss() },
        title = { Text("Clear all highlights") },
        text = {
            val baseText = "Remove all $highlightCount highlights and annotations for \"$bookTitle\"? This cannot be undone."
            Text(
                if (isPdf) {
                    "$baseText Embedded highlights will also be stripped from the stored PDF."
                } else {
                    baseText
                }
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !isClearing,
            ) {
                Text(
                    text = if (isClearing) "Clearing…" else "Clear all",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isClearing,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun DeleteBookDialog(
    bookTitle: String,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        title = { Text("Delete book") },
        text = {
            Text("Permanently remove \"$bookTitle\" from your library? This cannot be undone.")
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !isDeleting,
            ) {
                Text(
                    text = if (isDeleting) "Deleting…" else "Delete",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting,
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun FullScreenCoverPreviewDialog(
    coverUrl: String,
    bookTitle: String,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .onSizeChanged { containerSize = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (scale <= 1.01f) {
                                onDismiss()
                            }
                        },
                        onDoubleTap = {
                            if (scale > 1.01f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = newScale
                        if (newScale <= 1.01f) {
                            offset = Offset.Zero
                        } else {
                            val maxX = (containerSize.width * (newScale - 1f)) / 2f
                            val maxY = (containerSize.height * (newScale - 1f)) / 2f
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            SubcomposeAsyncImage(
                model = coverUrl,
                contentDescription = bookTitle,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                loading = {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Color.White)
                    }
                },
                error = {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Unable to load cover image",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                },
            )

            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp),
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close cover preview",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}
