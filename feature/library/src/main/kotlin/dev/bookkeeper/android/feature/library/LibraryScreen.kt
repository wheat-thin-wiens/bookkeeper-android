package dev.bookkeeper.android.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bookkeeper.android.core.storage.LibrarySortOption
import dev.bookkeeper.android.core.ui.components.EmptyState
import dev.bookkeeper.android.core.ui.components.ErrorBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onBookClick: (String) -> Unit,
    onUploadClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSortMenu by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Library") },
                actions = {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort books")
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                    ) {
                        SortMenuOption(
                            label = "Title",
                            selected = state.sortOption == LibrarySortOption.TITLE,
                            onClick = {
                                viewModel.selectSortOption(LibrarySortOption.TITLE)
                                showSortMenu = false
                            },
                        )
                        SortMenuOption(
                            label = "Author (Last Name)",
                            selected = state.sortOption == LibrarySortOption.AUTHOR_LAST_NAME,
                            onClick = {
                                viewModel.selectSortOption(LibrarySortOption.AUTHOR_LAST_NAME)
                                showSortMenu = false
                            },
                        )
                        SortMenuOption(
                            label = "Recently Added",
                            selected = state.sortOption == LibrarySortOption.RECENTLY_ADDED,
                            onClick = {
                                viewModel.selectSortOption(LibrarySortOption.RECENTLY_ADDED)
                                showSortMenu = false
                            },
                        )
                    }
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onUploadClick) {
                Icon(Icons.Outlined.UploadFile, contentDescription = "Upload book")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                placeholder = { Text("Search titles, authors, tags…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = state.selectedFilter == LibraryFilter.ALL,
                        onClick = { viewModel.selectFilter(LibraryFilter.ALL) },
                        label = { Text("All") },
                    )
                }
                item {
                    FilterChip(
                        selected = state.selectedFilter == LibraryFilter.READING,
                        onClick = { viewModel.selectFilter(LibraryFilter.READING) },
                        label = { Text("Reading") },
                    )
                }
                item {
                    FilterChip(
                        selected = state.selectedFilter == LibraryFilter.READING_LIST,
                        onClick = { viewModel.selectFilter(LibraryFilter.READING_LIST) },
                        label = { Text("Reading List") },
                    )
                }
                item {
                    FilterChip(
                        selected = state.selectedFilter == LibraryFilter.DOWNLOADED,
                        onClick = { viewModel.selectFilter(LibraryFilter.DOWNLOADED) },
                        label = { Text("Offline") },
                    )
                }
            }

            state.error?.let { err ->
                ErrorBanner(message = err, onRetry = viewModel::refresh)
            }

            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.books.isEmpty() && !state.isRefreshing) {
                    EmptyState(
                        title = "No books found",
                        subtitle = if (state.searchQuery.isNotBlank()) {
                            "Try a different search query or clear your filters."
                        } else if (state.selectedFilter == LibraryFilter.READING_LIST) {
                            "Your reading list is empty. Add books from their detail screen."
                        } else {
                            "Upload a PDF or EPUB to get started, or pull down to refresh."
                        },
                        actionLabel = "Refresh",
                        onAction = viewModel::refresh,
                    )
                } else {
                    key(state.selectedFilter, state.sortOption) {
                        val gridState = rememberLazyGridState()
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = 148.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.books, key = { it.id }) { book ->
                                BookGridCard(
                                    book = book,
                                    onClick = { onBookClick(book.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortMenuOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = if (selected) {
            { Icon(Icons.Outlined.Check, contentDescription = "Selected") }
        } else {
            null
        },
        onClick = onClick,
    )
}
