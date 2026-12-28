package dev.bookkeeper.android.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bookkeeper.android.core.ui.components.EmptyState
import dev.bookkeeper.android.core.ui.components.LoadingState
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    if (!state.isReady) {
        LoadingState(modifier)
        return
    }

    val downloaded = state.downloadedFile
    val localFile = downloaded?.localPath?.let { File(it) }?.takeIf { it.exists() }
    val title = state.book?.title ?: "Reader"

    if (downloaded == null || localFile == null) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = { Text(title) },
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                EmptyState(
                    title = "Book not downloaded",
                    subtitle = "Download this book from the book detail screen before opening it in the reader.",
                    actionLabel = "Go Back",
                    onAction = onBack,
                )
            }
        }
        return
    }

    when (downloaded.format.lowercase()) {
        "epub" -> {
            EpubReaderView(
                file = localFile,
                title = title,
                onBack = onBack,
                onLocationChanged = viewModel::onEpubLocationChanged,
            )
        }
        else -> {
            val initialPage = state.progress?.page
                ?: state.progress?.location?.toIntOrNull()
                ?: 1
            PdfReaderView(
                file = localFile,
                title = title,
                initialPage = initialPage,
                layoutMode = state.preferences.pdfLayoutMode,
                invertInDarkMode = state.preferences.pdfInvertInDarkMode,
                bookmarks = state.bookmarks,
                annotations = state.annotations,
                onBack = onBack,
                onPageChanged = viewModel::onPdfPageChanged,
                onToggleBookmark = viewModel::toggleBookmarkOnPage,
                onDeleteBookmark = viewModel::deleteBookmark,
                onAddAnnotation = viewModel::addPdfAnnotation,
                onDeleteAnnotation = viewModel::deleteAnnotation,
                onLayoutModeChange = viewModel::setPdfLayoutMode,
                onInvertDarkModeChange = viewModel::setPdfInvertInDarkMode,
            )
        }
    }
}
