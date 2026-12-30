package dev.bookkeeper.android.feature.ingest

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val AddedBadgeContainer = Color(0xFFD1FAE5)
private val AddedBadgeText = Color(0xFF065F46)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IngestScreen(
    onViewBook: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: IngestViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val multiDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.enqueueDocuments(uris)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Upload Books") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = "Add EPUB or PDF files to your library. Exact and potential duplicate books are detected automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item(key = "picker_card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Select EPUB or PDF files to upload",
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "You can select multiple files at once",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                multiDocumentPicker.launch(
                                    arrayOf("application/pdf", "application/epub+zip")
                                )
                            },
                        ) {
                            Text("Choose files")
                        }
                    }
                }
            }

            if (state.items.isNotEmpty()) {
                item(key = "queue_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Uploads (${state.items.size})",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (state.hasFinished) {
                                TextButton(onClick = viewModel::clearFinished) {
                                    Text("Clear finished")
                                }
                            }
                        }

                        if (state.conflictCount >= 2) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                OutlinedButton(onClick = viewModel::skipAllConflicts) {
                                    Text("Skip all duplicates (${state.conflictCount})")
                                }
                                Button(onClick = viewModel::forceUploadAllConflicts) {
                                    Text("Upload all anyway")
                                }
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = state.items,
                    key = { _, item -> item.id },
                ) { index, item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        UploadQueueItemRow(
                            item = item,
                            onViewBook = onViewBook,
                            onSkipConflict = { viewModel.skipConflict(item.id) },
                            onForceUpload = { viewModel.forceUploadItem(item.id) },
                            onRetry = { viewModel.retryItem(item.id) },
                        )
                    }
                    if (index == state.items.lastIndex) {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    state.activeHighlightPrompt?.let { prompt ->
        ImportPdfHighlightsDialog(
            bookTitle = prompt.bookTitle,
            highlightCount = prompt.highlightCount,
            isApplying = state.isApplyingHighlightChoice,
            error = state.highlightChoiceError,
            onKeep = { viewModel.resolveHighlightPrompt(UploadHighlightsChoice.PRESERVE) },
            onRemove = { viewModel.resolveHighlightPrompt(UploadHighlightsChoice.RESET) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UploadQueueItemRow(
    item: UploadQueueItemUi,
    onViewBook: (String) -> Unit,
    onSkipConflict: () -> Unit,
    onForceUpload: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                StatusPill(item = item)

                when (item.highlightsChoice) {
                    UploadHighlightsChoice.PRESERVE -> InfoPill("Highlights kept")
                    UploadHighlightsChoice.RESET -> InfoPill("Highlights removed")
                    null -> Unit
                }
            }

            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            item.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        when {
            item.status == UploadStatus.DONE && item.bookId != null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(onClick = { onViewBook(item.bookId) }) {
                        Text("View book")
                    }
                }
            }
            item.status == UploadStatus.CONFLICT -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    OutlinedButton(onClick = onSkipConflict) {
                        Text("Skip")
                    }
                    Button(onClick = onForceUpload) {
                        Text("Upload anyway")
                    }
                }
            }
            item.status == UploadStatus.ERROR && item.canRetry -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }
        }

        if (item.status == UploadStatus.CONFLICT && item.conflict != null) {
            HorizontalDivider()
            DuplicateConflictPanel(
                conflict = item.conflict,
                onViewBook = onViewBook,
            )
        }
    }
}

@Composable
private fun StatusPill(item: UploadQueueItemUi) {
    val (label, containerColor, contentColor) = when (item.status) {
        UploadStatus.QUEUED -> Triple(
            "Queued",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UploadStatus.UPLOADING -> Triple(
            "Uploading…",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        UploadStatus.CONFLICT -> Triple(
            "Possible duplicate",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        UploadStatus.SKIPPED -> Triple(
            "Skipped",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UploadStatus.DONE -> if (item.isExactDuplicate) {
            Triple(
                "Already in library",
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer,
            )
        } else {
            Triple(
                "Added",
                AddedBadgeContainer,
                AddedBadgeText,
            )
        }
        UploadStatus.ERROR -> Triple(
            "Failed",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun InfoPill(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
