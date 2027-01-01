package dev.bookkeeper.android.feature.book

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import dev.bookkeeper.android.core.database.dao.AnnotationDao
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.BookmarkDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.AssetUrlProvider
import dev.bookkeeper.android.core.network.BookCoverClient
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.Annotation
import dev.bookkeeper.android.core.network.generated.models.Author
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.BookFile
import dev.bookkeeper.android.core.network.generated.models.ImportPDFResult
import dev.bookkeeper.android.core.network.generated.models.ListAnnotations200Response
import dev.bookkeeper.android.core.network.generated.models.ListBookShelves200Response
import dev.bookkeeper.android.core.network.generated.models.ListReadingList200Response
import dev.bookkeeper.android.core.network.generated.models.ListTags200Response
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import dev.bookkeeper.android.core.network.generated.models.ReadingProgress
import dev.bookkeeper.android.core.network.generated.models.TagSummary
import dev.bookkeeper.android.core.network.generated.models.UpdateBookInput
import dev.bookkeeper.android.core.network.generated.models.UpsertReadingProgressInput
import dev.bookkeeper.android.core.storage.BookFileStore
import dev.bookkeeper.android.core.storage.ServerConfigStore
import dev.bookkeeper.android.core.storage.SessionMetadata
import dev.bookkeeper.android.core.sync.SyncScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.File
import java.net.URI
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class BookDetailViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val bookUuid = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val fileUuid = UUID.fromString("22222222-2222-2222-2222-222222222222")
    private val userUuid = UUID.fromString("33333333-3333-3333-3333-333333333333")

    private lateinit var api: DefaultApi
    private lateinit var bookCoverClient: BookCoverClient
    private lateinit var coverPageSessionFactory: PdfCoverPageSessionFactory
    private lateinit var bookDao: BookDao
    private lateinit var downloadedFileDao: DownloadedFileDao
    private lateinit var progressDao: ReadingProgressDao
    private lateinit var bookmarkDao: BookmarkDao
    private lateinit var annotationDao: AnnotationDao
    private lateinit var bookFileStore: BookFileStore
    private lateinit var serverConfigStore: ServerConfigStore
    private lateinit var assetUrlProvider: AssetUrlProvider
    private lateinit var syncScheduler: SyncScheduler

    private lateinit var bookFlow: MutableStateFlow<BookEntity?>
    private lateinit var downloadedFlow: MutableStateFlow<DownloadedFileEntity?>
    private lateinit var progressFlow: MutableStateFlow<ReadingProgressEntity?>
    private lateinit var annotationsFlow: MutableStateFlow<List<AnnotationEntity>>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        api = mockk(relaxed = true)
        bookCoverClient = mockk(relaxed = true)
        coverPageSessionFactory = mockk(relaxed = true)
        bookDao = mockk(relaxed = true)
        downloadedFileDao = mockk(relaxed = true)
        progressDao = mockk(relaxed = true)
        bookmarkDao = mockk(relaxed = true)
        annotationDao = mockk(relaxed = true)
        bookFileStore = mockk(relaxed = true)
        serverConfigStore = mockk(relaxed = true)
        syncScheduler = mockk(relaxed = true)

        bookFlow = MutableStateFlow(sampleBookEntity())
        downloadedFlow = MutableStateFlow(null)
        progressFlow = MutableStateFlow(null)
        annotationsFlow = MutableStateFlow(emptyList())

        every { serverConfigStore.sessionMetadata } returns MutableStateFlow(
            SessionMetadata(
                serverUrl = "https://books.example",
                username = "admin",
                userRole = "admin",
            )
        )
        coEvery { serverConfigStore.getServerUrl() } returns "https://books.example"
        assetUrlProvider = AssetUrlProvider(serverConfigStore)

        every { bookDao.observeById(bookUuid.toString()) } returns bookFlow
        coEvery { bookDao.upsert(any()) } answers {
            bookFlow.value = firstArg()
        }
        every { downloadedFileDao.observeByBookId(bookUuid.toString()) } returns downloadedFlow
        every { progressDao.observeByBookId(bookUuid.toString()) } returns progressFlow
        coEvery { progressDao.getByBookId(bookUuid.toString()) } answers { progressFlow.value }
        coEvery { progressDao.upsert(any()) } answers {
            progressFlow.value = firstArg()
        }
        coEvery { progressDao.deleteByBookId(bookUuid.toString()) } answers {
            progressFlow.value = null
        }
        every { annotationDao.observeByBookId(bookUuid.toString()) } returns annotationsFlow
        coEvery { annotationDao.upsertAll(any()) } answers {
            val incoming = firstArg<List<AnnotationEntity>>()
            val byId = annotationsFlow.value.associateBy { it.id }.toMutableMap()
            incoming.forEach { byId[it.id] = it }
            annotationsFlow.value = byId.values.toList()
        }
        coEvery { annotationDao.deleteAllForBook(bookUuid.toString()) } answers {
            annotationsFlow.value = emptyList()
        }
        every { syncScheduler.observeBookDownload(bookUuid.toString()) } returns MutableStateFlow(null)

        coEvery { api.getBook(bookUuid) } returns Response.success(sampleApiBook())
        coEvery { api.getReadingProgress(bookUuid) } returns Response.error(
            404,
            "{\"error\":\"not found\"}".toResponseBody("application/json".toMediaType()),
        )
        coEvery { api.listAnnotations(bookUuid) } returns Response.success(
            ListAnnotations200Response(items = emptyList())
        )
        coEvery { api.listShelves() } returns Response.success(ListBookShelves200Response(items = emptyList()))
        coEvery { api.listBookShelves(bookUuid) } returns Response.success(ListBookShelves200Response(items = emptyList()))
        coEvery { api.listReadingList() } returns Response.success(ListReadingList200Response(items = emptyList()))
        coEvery { api.listTags() } returns Response.success(ListTags200Response(items = emptyList()))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): BookDetailViewModel = BookDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("bookId" to bookUuid.toString())),
        api = api,
        bookCoverClient = bookCoverClient,
        coverPageSessionFactory = coverPageSessionFactory,
        bookDao = bookDao,
        downloadedFileDao = downloadedFileDao,
        progressDao = progressDao,
        bookmarkDao = bookmarkDao,
        annotationDao = annotationDao,
        bookFileStore = bookFileStore,
        assetUrlProvider = assetUrlProvider,
        serverConfigStore = serverConfigStore,
        syncScheduler = syncScheduler,
    )

    @Test
    fun markAsRead_updatesProgressAndServerState() = runTest {
        coEvery { api.upsertReadingProgress(bookUuid, any()) } returns Response.success(
            ReadingProgress(
                userId = userUuid,
                bookId = bookUuid,
                location = "",
                progress = 1f,
                status = ReadingProgress.Status.FINISHED,
                updatedAt = "2026-12-30T12:00:00Z",
                page = null,
                finishedAt = "2026-12-30T12:00:00Z",
            )
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isUnread)
        assertFalse(vm.uiState.value.isRead)

        vm.markAsRead()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isRead)
        assertFalse(vm.uiState.value.isUnread)
        assertEquals(1f, vm.uiState.value.progress?.progress)
        assertEquals(false, vm.uiState.value.progress?.pendingSync)
        coVerify {
            api.upsertReadingProgress(
                bookUuid,
                UpsertReadingProgressInput(
                    status = UpsertReadingProgressInput.Status.FINISHED,
                    progress = 1f,
                ),
            )
        }
        collectJob.cancel()
    }

    @Test
    fun markAsRead_enqueuesOfflineSyncWhenNetworkUnavailable() = runTest {
        coEvery { api.upsertReadingProgress(bookUuid, any()) } throws RuntimeException("offline")

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        vm.markAsRead()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isRead)
        assertEquals(true, vm.uiState.value.progress?.pendingSync)
        verify { syncScheduler.enqueueReadingSync() }
        collectJob.cancel()
    }

    @Test
    fun markAsUnread_resetsProgressAndCallsApi() = runTest {
        progressFlow.value = ReadingProgressEntity(
            bookId = bookUuid.toString(),
            location = "page:42",
            page = 42,
            progress = 0.5f,
            status = "reading",
            updatedAt = "2026-12-30T10:00:00Z",
            pendingSync = false,
        )
        coEvery { api.upsertReadingProgress(bookUuid, any()) } returns Response.success(
            ReadingProgress(
                userId = userUuid,
                bookId = bookUuid,
                location = "",
                progress = 0f,
                status = ReadingProgress.Status.UNREAD,
                updatedAt = "2026-12-30T12:00:00Z",
                page = null,
            )
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isUnread)

        vm.markAsUnread()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isUnread)
        assertEquals(0f, vm.uiState.value.progress?.progress)
        assertNull(vm.uiState.value.progress?.page)
        assertEquals("", vm.uiState.value.progress?.location)
        coVerify {
            api.upsertReadingProgress(
                bookUuid,
                UpsertReadingProgressInput(
                    location = "",
                    page = null,
                    progress = 0f,
                    status = UpsertReadingProgressInput.Status.UNREAD,
                ),
            )
        }
        collectJob.cancel()
    }

    @Test
    fun updateMetadata_withSuggestionCover_updatesBookAndCoverUrl() = runTest {
        val updatedBook = sampleApiBook(title = "Updated Title", updatedAt = "2026-12-30T13:00:00Z")
        val updatedWithCover = sampleApiBook(
            title = "Updated Title",
            hasCover = true,
            updatedAt = "2026-12-30T13:00:05Z",
        )
        coEvery { api.updateBook(bookUuid, any()) } returns Response.success(updatedBook)
        coEvery {
            bookCoverClient.setBookCoverFromUrl(bookUuid.toString(), "https://covers.example/1.jpg")
        } returns ApiResult.Success(updatedWithCover)

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        var succeeded = false
        vm.updateMetadata(
            form = MetadataEditForm(
                title = "Updated Title",
                subtitle = "A Subtitle",
                sortTitle = "Updated Title",
                authorsCsv = "Jane Doe",
                publisher = "Acme Press",
                publishedDate = "2025",
                language = "en",
                isbn13 = "9781234567890",
                isbn10 = "1234567890",
                tags = listOf("tech", "kotlin"),
                description = "Desc",
                coverUrlToApply = "https://covers.example/1.jpg",
            ),
            onSuccess = { succeeded = true },
        )
        advanceUntilIdle()

        assertTrue(succeeded)
        assertEquals("Updated Title", vm.uiState.value.book?.title)
        assertEquals(
            "https://books.example/api/v1/books/$bookUuid/cover?v=2026-12-30T13%3A00%3A05Z",
            vm.uiState.value.coverUrl,
        )
        collectJob.cancel()
    }

    @Test
    fun refresh_loadsAvailableTagsSortedByPopularityThenName() = runTest {
        coEvery { api.listTags() } returns Response.success(
            ListTags200Response(
                items = listOf(
                    TagSummary(UUID.randomUUID(), "zeta", 1L, "2026-01-01T00:00:00Z"),
                    TagSummary(UUID.randomUUID(), "kotlin", 4L, "2026-01-01T00:00:00Z"),
                    TagSummary(UUID.randomUUID(), "alpha", 1L, "2026-01-01T00:00:00Z"),
                )
            )
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertEquals(listOf("kotlin", "alpha", "zeta"), vm.uiState.value.availableTags)
        collectJob.cancel()
    }

    @Test
    fun updateMetadata_normalizesTagsAndRefreshesAvailableTags() = runTest {
        val capturedInputs = mutableListOf<UpdateBookInput>()
        val updatedBook = sampleApiBook(
            title = "Sample Book",
            tags = listOf("Kotlin", "Android"),
            updatedAt = "2026-12-30T13:10:00Z",
        )
        coEvery { api.updateBook(bookUuid, capture(capturedInputs)) } returns Response.success(updatedBook)
        coEvery { api.listTags() } returnsMany listOf(
            Response.success(ListTags200Response(items = emptyList())),
            Response.success(
                ListTags200Response(
                    items = listOf(
                        TagSummary(UUID.randomUUID(), "Kotlin", 2L, "2026-01-01T00:00:00Z"),
                        TagSummary(UUID.randomUUID(), "Android", 1L, "2026-01-01T00:00:00Z"),
                    )
                )
            ),
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        var succeeded = false
        vm.updateMetadata(
            form = MetadataEditForm(
                title = "Sample Book",
                subtitle = "",
                sortTitle = "Sample Book",
                authorsCsv = "Jane Doe",
                publisher = "",
                publishedDate = "",
                language = "",
                isbn13 = "",
                isbn10 = "",
                tags = listOf(" Kotlin ", "kotlin", "", "Android"),
                description = "",
            ),
            onSuccess = { succeeded = true },
        )
        advanceUntilIdle()

        assertTrue(succeeded)
        assertEquals(listOf("Kotlin", "Android"), capturedInputs.single().tags)
        assertEquals("Kotlin, Android", vm.uiState.value.book?.tagsSummary)
        assertEquals(listOf("Kotlin", "Android"), vm.uiState.value.availableTags)
        collectJob.cancel()
    }

    @Test
    fun applyMetadataSuggestion_updatesBookAndReplacesCover() = runTest {
        val suggestion = MetadataSuggestion(
            provider = MetadataSuggestion.Provider.OPENLIBRARY,
            externalId = "OL123",
            title = "Suggested Title",
            authors = listOf("Ada Lovelace"),
            tags = listOf("computing"),
            coverUrl = URI.create("https://covers.example/ol123.jpg"),
        )
        val updatedBook = sampleApiBook(title = "Suggested Title", updatedAt = "2026-12-30T14:00:00Z")
        coEvery { api.updateBook(bookUuid, any()) } returns Response.success(updatedBook)
        coEvery {
            bookCoverClient.setBookCoverFromUrl(bookUuid.toString(), "https://covers.example/ol123.jpg")
        } returns ApiResult.Success(updatedBook)

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        var succeeded = false
        vm.applyMetadataSuggestion(suggestion, applyCover = true) { succeeded = true }
        advanceUntilIdle()

        assertTrue(succeeded)
        assertEquals("Suggested Title", vm.uiState.value.book?.title)
        coVerify { bookCoverClient.setBookCoverFromUrl(bookUuid.toString(), "https://covers.example/ol123.jpg") }
        collectJob.cancel()
    }

    @Test
    fun coverPicker_navigatesPagesAndUploadsSelectedPageAsCover() = runTest {
        val tempPdf = File.createTempFile("bookkeeper-test", ".pdf").apply {
            writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46))
            deleteOnExit()
        }
        val fakeDoc = mockk<CoverPageDocument>(relaxed = true)
        val fakeBitmap = mockk<Bitmap>(relaxed = true)
        every { fakeDoc.pageCount } returns 5
        coEvery { fakeDoc.renderPreview(any(), any()) } returns fakeBitmap
        coEvery { fakeDoc.renderCoverJpegBytes(2, any(), any()) } returns byteArrayOf(1, 2, 3, 4)

        every { coverPageSessionFactory.tempPreviewFile(bookUuid.toString()) } returns tempPdf
        coEvery {
            bookCoverClient.downloadFileToCache(bookUuid.toString(), fileUuid.toString(), tempPdf)
        } returns ApiResult.Success(tempPdf)
        coEvery { coverPageSessionFactory.open(tempPdf, deleteOnClose = true) } returns fakeDoc

        val updatedBook = sampleApiBook(hasCover = true, updatedAt = "2026-12-30T15:00:00Z")
        coEvery { api.setBookCover(bookUuid, any()) } returns Response.success(updatedBook)

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasPdfFile)

        vm.openCoverPicker()
        advanceUntilIdle()

        val pickerAfterOpen = vm.uiState.value.coverPicker
        assertNotNull(pickerAfterOpen)
        assertEquals(1, pickerAfterOpen?.currentPage)
        assertEquals(5, pickerAfterOpen?.pageCount)
        assertFalse(pickerAfterOpen?.isLoadingDocument ?: true)

        vm.nextCoverPage()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.coverPicker?.currentPage)

        vm.selectCurrentCoverPage()
        advanceUntilIdle()

        assertNull(vm.uiState.value.coverPicker)
        assertEquals("Cover updated", vm.uiState.value.statusMessage)
        assertEquals(
            "https://books.example/api/v1/books/$bookUuid/cover?v=2026-12-30T15%3A00%3A00Z",
            vm.uiState.value.coverUrl,
        )
        coVerify { api.setBookCover(bookUuid, any()) }
        verify { fakeDoc.close() }
        collectJob.cancel()
    }

    @Test
    fun highlightCount_tracksAnnotationsAndResetsAfterClearAll() = runTest {
        annotationsFlow.value = listOf(
            AnnotationEntity(
                id = UUID.randomUUID().toString(),
                bookId = bookUuid.toString(),
                location = "page:3",
                page = 3,
                quote = "Sample quote",
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            )
        )
        coEvery { api.deleteAllAnnotations(bookUuid) } returns Response.success(Unit)

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.highlightCount)

        var cleared = false
        vm.clearAllHighlights { cleared = true }
        advanceUntilIdle()

        assertTrue(cleared)
        assertEquals(0, vm.uiState.value.highlightCount)
        assertTrue(vm.uiState.value.highlightedQuotes.isEmpty())
        coVerify { api.deleteAllAnnotations(bookUuid) }
        collectJob.cancel()
    }

    @Test
    fun highlightedQuotes_filtersBlankQuotesAndSortsByPage() = runTest {
        annotationsFlow.value = listOf(
            AnnotationEntity(
                id = "ann-20",
                bookId = bookUuid.toString(),
                location = "page:20",
                page = 20,
                quote = "Later quote",
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            ),
            AnnotationEntity(
                id = "ann-blank",
                bookId = bookUuid.toString(),
                location = "page:1",
                page = 1,
                quote = "   ",
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            ),
            AnnotationEntity(
                id = "ann-null-page",
                bookId = bookUuid.toString(),
                location = "epubcfi(/6/4!/4/2)",
                page = null,
                quote = "Pageless quote",
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            ),
            AnnotationEntity(
                id = "ann-5",
                bookId = bookUuid.toString(),
                location = "page:5",
                page = 5,
                quote = "Earlier quote",
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            ),
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertEquals(4, vm.uiState.value.highlightCount)
        assertEquals(
            listOf("ann-5", "ann-20", "ann-null-page"),
            vm.uiState.value.highlightedQuotes.map { it.id },
        )
        collectJob.cancel()
    }

    @Test
    fun importPdfHighlights_setsNoticeAndNewIdsAndClearsOnDeleteAll() = runTest {
        val existingId = UUID.randomUUID()
        val addedId = UUID.randomUUID()
        annotationsFlow.value = listOf(
            AnnotationEntity(
                id = existingId.toString(),
                bookId = bookUuid.toString(),
                location = "page:10",
                page = 10,
                quote = "Existing quote",
                source = PDF_IMPORT_SOURCE,
                createdAt = "2026-12-30T10:00:00Z",
                updatedAt = "2026-12-30T10:00:00Z",
            )
        )
        coEvery { api.importPDFHighlights(bookUuid) } returns Response.success(
            ImportPDFResult(
                imported = 1,
                items = listOf(
                    Annotation(
                        id = existingId,
                        userId = userUuid,
                        bookId = bookUuid,
                        location = "page:10",
                        page = 10,
                        quote = "Existing quote",
                        color = "yellow",
                        source = Annotation.Source.PDF_IMPORT,
                        createdAt = "2026-12-30T10:00:00Z",
                        updatedAt = "2026-12-30T10:00:00Z",
                    ),
                    Annotation(
                        id = addedId,
                        userId = userUuid,
                        bookId = bookUuid,
                        location = "page:22",
                        page = 22,
                        quote = "New quote",
                        color = "green",
                        source = Annotation.Source.PDF_IMPORT,
                        createdAt = "2026-12-30T11:00:00Z",
                        updatedAt = "2026-12-30T11:00:00Z",
                    ),
                ),
            )
        )
        coEvery { api.deleteAllAnnotations(bookUuid) } returns Response.success(Unit)

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        vm.importPdfHighlights()
        advanceUntilIdle()

        assertEquals(
            "Imported 1 new highlight (1 already registered).",
            vm.uiState.value.pdfImportNotice,
        )
        assertEquals(setOf(addedId.toString()), vm.uiState.value.newlyImportedHighlightIds)
        assertEquals(2, vm.uiState.value.highlightedQuotes.size)

        vm.clearAllHighlights()
        advanceUntilIdle()

        assertNull(vm.uiState.value.pdfImportNotice)
        assertTrue(vm.uiState.value.newlyImportedHighlightIds.isEmpty())
        collectJob.cancel()
    }

    @Test
    fun retryLoadHighlights_recoversFromInitialFailure() = runTest {
        coEvery { api.listAnnotations(bookUuid) } returnsMany listOf(
            Response.error(
                500,
                "{\"error\":\"server error\"}".toResponseBody("application/json".toMediaType()),
            ),
            Response.success(
                ListAnnotations200Response(
                    items = listOf(
                        Annotation(
                            id = UUID.randomUUID(),
                            userId = userUuid,
                            bookId = bookUuid,
                            location = "page:7",
                            page = 7,
                            quote = "Recovered quote",
                            color = "blue",
                            source = Annotation.Source.USER,
                            createdAt = "2026-12-30T10:00:00Z",
                            updatedAt = "2026-12-30T10:00:00Z",
                        )
                    )
                )
            ),
        )

        val vm = createViewModel()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect()
        }
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.highlightsError)
        assertTrue(vm.uiState.value.highlightedQuotes.isEmpty())

        vm.retryLoadHighlights()
        advanceUntilIdle()

        assertNull(vm.uiState.value.highlightsError)
        assertEquals(1, vm.uiState.value.highlightedQuotes.size)
        assertEquals("Recovered quote", vm.uiState.value.highlightedQuotes.first().quote)
        collectJob.cancel()
    }

    private fun sampleBookEntity(): BookEntity = BookEntity(
        id = bookUuid.toString(),
        title = "Sample PDF Book",
        sortTitle = "Sample PDF Book",
        hasCover = true,
        authorsSummary = "Author One",
        tagsSummary = "science",
        primaryFileId = fileUuid.toString(),
        primaryFileSha256 = "deadbeef",
        primaryFileFormat = "pdf",
        primaryFileSizeBytes = 1_000_000L,
        primaryFilePageCount = 120,
        primaryFileName = "sample.pdf",
        createdAt = "2026-12-01T00:00:00Z",
        updatedAt = "2026-12-30T09:00:00Z",
    )

    private fun sampleApiBook(
        title: String = "Sample PDF Book",
        hasCover: Boolean = true,
        tags: List<String> = listOf("science"),
        updatedAt: String = "2026-12-30T09:00:00Z",
    ): Book = Book(
        id = bookUuid,
        title = title,
        sortTitle = title,
        hasCover = hasCover,
        authors = listOf(
            Author(
                id = UUID.randomUUID(),
                name = "Author One",
                sortName = "One, Author",
                role = "author",
            )
        ),
        tags = tags,
        files = listOf(
            BookFile(
                id = fileUuid,
                bookId = bookUuid,
                format = "pdf",
                mimeType = "application/pdf",
                originalFilename = "sample.pdf",
                sizeBytes = 1_000_000L,
                sha256 = "deadbeef",
                pageCount = 120,
                createdAt = "2026-12-01T00:00:00Z",
            )
        ),
        createdAt = "2026-12-01T00:00:00Z",
        updatedAt = updatedAt,
    )
}
