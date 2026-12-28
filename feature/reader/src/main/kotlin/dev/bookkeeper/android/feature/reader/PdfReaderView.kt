package dev.bookkeeper.android.feature.reader

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bookkeeper.android.core.database.entity.BookmarkEntity
import dev.bookkeeper.android.core.database.entity.NormalizedRect
import dev.bookkeeper.android.core.storage.PdfLayoutMode
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.min

private val DarkInvertColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderView(
    file: File,
    title: String,
    initialPage: Int,
    layoutMode: PdfLayoutMode,
    invertInDarkMode: Boolean,
    bookmarks: List<BookmarkEntity>,
    annotations: List<ReaderAnnotationUi>,
    onBack: () -> Unit,
    onPageChanged: (page: Int, totalPages: Int) -> Unit,
    onToggleBookmark: (page: Int) -> Unit,
    onDeleteBookmark: (id: String) -> Unit,
    onAddAnnotation: (page: Int, rect: NormalizedRect, color: String, note: String?) -> Unit,
    onDeleteAnnotation: (id: String) -> Unit,
    onLayoutModeChange: (PdfLayoutMode) -> Unit,
    onInvertDarkModeChange: (Boolean) -> Unit,
) {
    val manager = remember(file.absolutePath) { PdfRendererManager(file) }
    DisposableEffect(manager) {
        onDispose { manager.close() }
    }

    val totalPages = manager.pageCount.coerceAtLeast(1)
    val startPageIndex = (initialPage - 1).coerceIn(0, totalPages - 1)
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()
    val applyInvert = isDark && invertInDarkMode

    var showChrome by remember { mutableStateOf(true) }
    var highlightMode by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var pendingHighlight by remember { mutableStateOf<Pair<Int, NormalizedRect>?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startPageIndex)
    val pagerState = rememberPagerState(initialPage = startPageIndex, pageCount = { totalPages })

    val currentPage by remember(layoutMode, listState, pagerState) {
        derivedStateOf {
            when (layoutMode) {
                PdfLayoutMode.CONTINUOUS -> (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
                PdfLayoutMode.PAGINATED -> (pagerState.currentPage + 1).coerceIn(1, totalPages)
            }
        }
    }

    LaunchedEffect(currentPage, totalPages) {
        onPageChanged(currentPage, totalPages)
    }

    val isCurrentPageBookmarked = remember(bookmarks, currentPage) {
        bookmarks.any { it.page == currentPage }
    }

    val annotationsByPage = remember(annotations) {
        annotations.groupBy { it.entity.page ?: it.entity.location.toIntOrNull() }
    }

    val jumpToPage: (Int) -> Unit = { targetPage ->
        val idx = (targetPage - 1).coerceIn(0, totalPages - 1)
        scope.launch {
            when (layoutMode) {
                PdfLayoutMode.CONTINUOUS -> listState.scrollToItem(idx)
                PdfLayoutMode.PAGINATED -> pagerState.scrollToPage(idx)
            }
        }
    }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3.5f)
        zoomScale = nextScale
        panOffset = if (nextScale > 1.02f) {
            Offset(
                x = (panOffset.x + offsetChange.x).coerceIn(-600f * nextScale, 600f * nextScale),
                y = (panOffset.y + offsetChange.y).coerceIn(-600f * nextScale, 600f * nextScale),
            )
        } else {
            Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) Color(0xFF121212) else Color(0xFFE6E4DF)),
    ) {
        val contentModifier = Modifier
            .fillMaxSize()
            .then(if (!highlightMode) Modifier.transformable(state = transformState) else Modifier)
            .graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panOffset.x
                translationY = panOffset.y
            }

        when (layoutMode) {
            PdfLayoutMode.CONTINUOUS -> {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = !highlightMode && zoomScale <= 1.05f,
                    contentPadding = PaddingValues(vertical = 64.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = contentModifier,
                ) {
                    items(count = totalPages, key = { it }) { pageIndex ->
                        val pageNumber = pageIndex + 1
                        PdfPageView(
                            manager = manager,
                            pageIndex = pageIndex,
                            annotations = annotationsByPage[pageNumber].orEmpty(),
                            applyInvert = applyInvert,
                            highlightMode = highlightMode,
                            onTap = { showChrome = !showChrome },
                            onDoubleTap = {
                                if (zoomScale > 1.1f) {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    zoomScale = 2.2f
                                }
                            },
                            onHighlightDrawn = { rect ->
                                pendingHighlight = pageNumber to rect
                                highlightMode = false
                            },
                        )
                    }
                }
            }

            PdfLayoutMode.PAGINATED -> {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !highlightMode && zoomScale <= 1.05f,
                    modifier = contentModifier,
                ) { pageIndex ->
                    val pageNumber = pageIndex + 1
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 64.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PdfPageView(
                            manager = manager,
                            pageIndex = pageIndex,
                            annotations = annotationsByPage[pageNumber].orEmpty(),
                            applyInvert = applyInvert,
                            highlightMode = highlightMode,
                            onTap = { showChrome = !showChrome },
                            onDoubleTap = {
                                if (zoomScale > 1.1f) {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    zoomScale = 2.2f
                                }
                            },
                            onHighlightDrawn = { rect ->
                                pendingHighlight = pageNumber to rect
                                highlightMode = false
                            },
                        )
                    }
                }
            }
        }

        // Top Bar
        AnimatedVisibility(
            visible = showChrome || highlightMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        text = if (highlightMode) "Drag on page to highlight" else title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                actions = {
                    IconButton(onClick = { highlightMode = !highlightMode }) {
                        Icon(
                            imageVector = Icons.Outlined.BorderColor,
                            contentDescription = "Highlight tool",
                            tint = if (highlightMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { onToggleBookmark(currentPage) }) {
                        Icon(
                            imageVector = if (isCurrentPageBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "Toggle bookmark",
                            tint = if (isCurrentPageBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { showNotesSheet = true }) {
                        Icon(Icons.Outlined.Bookmarks, contentDescription = "Bookmarks & highlights")
                    }
                    IconButton(
                        onClick = {
                            val next = if (layoutMode == PdfLayoutMode.CONTINUOUS) {
                                PdfLayoutMode.PAGINATED
                            } else {
                                PdfLayoutMode.CONTINUOUS
                            }
                            onLayoutModeChange(next)
                        }
                    ) {
                        Icon(
                            imageVector = if (layoutMode == PdfLayoutMode.CONTINUOUS) Icons.Outlined.ViewCarousel else Icons.Outlined.ViewDay,
                            contentDescription = "Switch layout mode",
                        )
                    }
                    if (isDark) {
                        IconButton(onClick = { onInvertDarkModeChange(!invertInDarkMode) }) {
                            Icon(
                                imageVector = Icons.Outlined.DarkMode,
                                contentDescription = "Invert PDF colors",
                                tint = if (invertInDarkMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
            )
        }

        // Bottom Scrubber Bar
        AnimatedVisibility(
            visible = showChrome && !highlightMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Page $currentPage of $totalPages",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable { showJumpDialog = true },
                        )
                        val pct = ((currentPage.toFloat() / totalPages.toFloat()) * 100).toInt()
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (totalPages > 1) {
                        Slider(
                            value = currentPage.toFloat(),
                            onValueChange = { jumpToPage(it.toInt()) },
                            valueRange = 1f..totalPages.toFloat(),
                        )
                    }
                }
            }
        }
    }

    pendingHighlight?.let { (pageNum, rect) ->
        AddHighlightDialog(
            pageNumber = pageNum,
            onDismiss = { pendingHighlight = null },
            onSave = { color, note ->
                onAddAnnotation(pageNum, rect, color, note)
                pendingHighlight = null
            },
        )
    }

    if (showJumpDialog) {
        JumpToPageDialog(
            currentPage = currentPage,
            totalPages = totalPages,
            onDismiss = { showJumpDialog = false },
            onJump = { page ->
                jumpToPage(page)
                showJumpDialog = false
            },
        )
    }

    if (showNotesSheet) {
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
            ReaderNotesSheetContent(
                bookmarks = bookmarks,
                annotations = annotations,
                onJumpToPage = { page ->
                    jumpToPage(page)
                    showNotesSheet = false
                },
                onDeleteBookmark = onDeleteBookmark,
                onDeleteAnnotation = onDeleteAnnotation,
            )
        }
    }
}

@Composable
private fun PdfPageView(
    manager: PdfRendererManager,
    pageIndex: Int,
    annotations: List<ReaderAnnotationUi>,
    applyInvert: Boolean,
    highlightMode: Boolean,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onHighlightDrawn: (NormalizedRect) -> Unit,
) {
    var aspectRatio by remember(pageIndex) { mutableFloatStateOf(0.707f) }
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }

    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .background(Color.White, RoundedCornerShape(4.dp)),
    ) {
        val widthPx = with(density) { (maxWidth.toPx() * 1.5f).toInt().coerceIn(720, 2200) }
        val boxWidthPx = with(density) { maxWidth.toPx() }
        val boxHeightPx = with(density) { maxHeight.toPx() }

        LaunchedEffect(pageIndex, widthPx) {
            aspectRatio = manager.getPageAspectRatio(pageIndex)
            bitmap = manager.renderPage(pageIndex, widthPx)
        }

        val currentBitmap = bitmap
        if (currentBitmap != null && !currentBitmap.isRecycled) {
            Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.FillBounds,
                colorFilter = if (applyInvert) DarkInvertColorFilter else null,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(highlightMode) {
                        if (!highlightMode) {
                            detectTapGestures(
                                onTap = { onTap() },
                                onDoubleTap = { onDoubleTap() },
                            )
                        } else {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    dragStart = offset
                                    dragCurrent = offset
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    dragCurrent = change.position
                                },
                                onDragEnd = {
                                    val s = dragStart
                                    val e = dragCurrent
                                    dragStart = null
                                    dragCurrent = null
                                    if (s != null && e != null && boxWidthPx > 0f && boxHeightPx > 0f) {
                                        val x = (min(s.x, e.x) / boxWidthPx).toDouble().coerceIn(0.0, 1.0)
                                        val y = (min(s.y, e.y) / boxHeightPx).toDouble().coerceIn(0.0, 1.0)
                                        val w = (abs(e.x - s.x) / boxWidthPx).toDouble().coerceIn(0.01, 1.0 - x)
                                        val h = (abs(e.y - s.y) / boxHeightPx).toDouble().coerceIn(0.01, 1.0 - y)
                                        if (w > 0.015 && h > 0.008) {
                                            onHighlightDrawn(NormalizedRect(x, y, w, h))
                                        }
                                    }
                                },
                                onDragCancel = {
                                    dragStart = null
                                    dragCurrent = null
                                },
                            )
                        }
                    },
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        // Synced highlight rects overlay + active drag preview
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (ann in annotations) {
                val fill = highlightColor(ann.entity.color)
                for (r in ann.rects) {
                    drawRect(
                        color = fill,
                        topLeft = Offset(
                            x = (r.x * size.width).toFloat(),
                            y = (r.y * size.height).toFloat(),
                        ),
                        size = Size(
                            width = (r.width * size.width).toFloat(),
                            height = (r.height * size.height).toFloat(),
                        ),
                    )
                }
            }

            val s = dragStart
            val e = dragCurrent
            if (s != null && e != null) {
                drawRect(
                    color = Color(0x55FFEB3B),
                    topLeft = Offset(min(s.x, e.x), min(s.y, e.y)),
                    size = Size(abs(e.x - s.x), abs(e.y - s.y)),
                )
            }
        }
    }
}

private fun highlightColor(name: String): Color = when (name.lowercase()) {
    "green" -> Color(0x5566BB6A)
    "blue" -> Color(0x5542A5F5)
    "pink", "red" -> Color(0x55EC407A)
    "orange" -> Color(0x55FFA726)
    else -> Color(0x66FFEB3B)
}

@Composable
private fun AddHighlightDialog(
    pageNumber: Int,
    onDismiss: () -> Unit,
    onSave: (color: String, note: String?) -> Unit,
) {
    var selectedColor by remember { mutableStateOf("yellow") }
    var note by remember { mutableStateOf("") }
    val colors = listOf("yellow", "green", "blue", "pink")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Highlight (Page $pageNumber)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { c ->
                        FilterChip(
                            selected = selectedColor == c,
                            onClick = { selectedColor = c },
                            label = { Text(c.replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selectedColor, note.ifBlank { null }) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun JumpToPageDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(currentPage.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to Page") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { ch -> ch.isDigit() } },
                label = { Text("Page (1–$totalPages)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val target = text.toIntOrNull()?.coerceIn(1, totalPages) ?: currentPage
                    onJump(target)
                }
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ReaderNotesSheetContent(
    bookmarks: List<BookmarkEntity>,
    annotations: List<ReaderAnnotationUi>,
    onJumpToPage: (Int) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp),
    ) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("Highlights (${annotations.size})") },
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { tabIndex = 1 },
                text = { Text("Bookmarks (${bookmarks.size})") },
            )
        }
        Spacer(Modifier.height(8.dp))
        if (tabIndex == 0) {
            if (annotations.isEmpty()) {
                Text(
                    text = "No highlights yet. Tap the highlight icon to draw a highlight on any page.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                annotations.forEach { item ->
                    val page = item.entity.page ?: item.entity.location.toIntOrNull()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = page != null) { page?.let(onJumpToPage) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = page?.let { "Page $it" } ?: item.entity.location,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            item.entity.quote?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            item.entity.note?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { onDeleteAnnotation(item.entity.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete highlight")
                        }
                    }
                    HorizontalDivider()
                }
            }
        } else {
            if (bookmarks.isEmpty()) {
                Text(
                    text = "No bookmarks yet. Tap the bookmark icon in the reader toolbar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                bookmarks.forEach { bm ->
                    val page = bm.page ?: bm.location.toIntOrNull()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = page != null) { page?.let(onJumpToPage) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bm.label ?: page?.let { "Page $it" } ?: bm.location,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete bookmark")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
