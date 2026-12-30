package dev.bookkeeper.android.feature.ingest

import dev.bookkeeper.android.core.network.generated.models.Author
import dev.bookkeeper.android.core.network.generated.models.Book
import dev.bookkeeper.android.core.network.generated.models.BookFile
import dev.bookkeeper.android.core.network.generated.models.DuplicateMatch
import dev.bookkeeper.android.core.network.generated.models.ExtractedMetadataSummary
import dev.bookkeeper.android.core.network.generated.models.IngestResult
import dev.bookkeeper.android.core.network.generated.models.PotentialDuplicateConflict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class UploadQueueManagerTest {

    private fun createStagedFile(name: String, mime: String = "application/pdf"): StagedUploadFile {
        val temp = File.createTempFile("ingest-test-", "-$name").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
            deleteOnExit()
        }
        return StagedUploadFile(
            displayName = name,
            sizeBytes = temp.length(),
            mimeType = mime,
            cachedFile = temp,
        )
    }

    private fun sampleIngestResult(
        title: String,
        duplicate: Boolean = false,
        embeddedHighlightCount: Int = 0,
    ): IngestResult {
        val bookId = UUID.randomUUID()
        val fileId = UUID.randomUUID()
        val bookFile = BookFile(
            id = fileId,
            bookId = bookId,
            sha256 = "abc123",
            format = "pdf",
            mimeType = "application/pdf",
            sizeBytes = 2048L,
            originalFilename = "$title.pdf",
            createdAt = "2026-12-30T10:00:00Z",
        )
        val book = Book(
            id = bookId,
            title = title,
            sortTitle = title,
            hasCover = false,
            authors = listOf(Author(UUID.randomUUID(), "Jane Doe", "Doe, Jane", "author")),
            tags = emptyList(),
            files = listOf(bookFile),
            createdAt = "2026-12-30T10:00:00Z",
            updatedAt = "2026-12-30T10:00:00Z",
        )
        return IngestResult(
            book = book,
            file = bookFile,
            duplicate = duplicate,
            embeddedHighlightCount = embeddedHighlightCount,
        )
    }

    private fun sampleConflict(title: String): PotentialDuplicateConflict {
        val existing = sampleIngestResult(title).book
        return PotentialDuplicateConflict(
            error = "potential duplicate book detected",
            code = PotentialDuplicateConflict.Code.POTENTIAL_DUPLICATE,
            matches = listOf(
                DuplicateMatch(
                    book = existing,
                    matchReason = DuplicateMatch.MatchReason.TITLE_AUTHOR,
                )
            ),
            extractedMetadata = ExtractedMetadataSummary(
                title = title,
                authors = listOf("Jane Doe"),
            ),
        )
    }

    @Test
    fun enqueueStagedFiles_drainsSequentiallyAndMarksUnsupportedFilesAsError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val uploadedNames = mutableListOf<String>()
        val ingestedBooks = mutableListOf<Book>()
        val manager = UploadQueueManager(
            uploadExecutor = { file, _, _ ->
                uploadedNames.add(file.displayName)
                UploadBookOutcome.Ingested(sampleIngestResult(file.displayName.removeSuffix(".pdf")))
            },
            stageUri = { _, _ -> null },
            onBookIngested = { ingestedBooks.add(it) },
            clearAllStagedDir = {},
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        val pdf = createStagedFile("first.pdf")
        val txt = createStagedFile("notes.txt", mime = "text/plain")
        val epub = createStagedFile("second.epub", mime = "application/epub+zip")

        manager.enqueueStagedFiles(listOf(pdf, txt, epub))
        advanceUntilIdle()

        assertEquals(listOf("first.pdf", "second.epub"), uploadedNames)
        assertEquals(2, ingestedBooks.size)

        val items = manager.state.value.items
        assertEquals(3, items.size)
        assertEquals(UploadStatus.DONE, items[0].status)
        assertEquals(UploadStatus.ERROR, items[1].status)
        assertTrue(items[1].error!!.contains("Unsupported file type"))
        assertEquals(UploadStatus.DONE, items[2].status)
        assertEquals(0, manager.state.value.activeUploadCount)
        assertFalse(pdf.cachedFile!!.exists())
        assertFalse(txt.cachedFile!!.exists())
        assertFalse(epub.cachedFile!!.exists())
    }

    @Test
    fun potentialDuplicateConflict_supportsSkipForceUploadAndBulkActions() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val calls = mutableListOf<Pair<String, Boolean>>()
        val manager = UploadQueueManager(
            uploadExecutor = { file, _, force ->
                calls.add(file.displayName to force)
                if (!force) {
                    UploadBookOutcome.PotentialDuplicate(sampleConflict(file.displayName))
                } else {
                    UploadBookOutcome.Ingested(sampleIngestResult(file.displayName))
                }
            },
            stageUri = { _, _ -> null },
            onBookIngested = {},
            clearAllStagedDir = {},
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        val f1 = createStagedFile("book1.pdf")
        val f2 = createStagedFile("book2.pdf")
        val f3 = createStagedFile("book3.pdf")
        manager.enqueueStagedFiles(listOf(f1, f2, f3))
        advanceUntilIdle()

        assertEquals(3, manager.state.value.conflictCount)
        assertEquals(3, manager.state.value.attentionCount)
        assertTrue(f1.cachedFile!!.exists())

        // Skip first conflict
        val firstId = manager.state.value.items[0].id
        manager.skipConflict(firstId)
        assertEquals(UploadStatus.SKIPPED, manager.state.value.items[0].status)
        assertEquals(2, manager.state.value.conflictCount)
        assertFalse(f1.cachedFile.exists())

        // Bulk force-upload remaining two conflicts
        manager.forceUploadAllConflicts()
        advanceUntilIdle()

        assertEquals(0, manager.state.value.conflictCount)
        assertEquals(UploadStatus.SKIPPED, manager.state.value.items[0].status)
        assertEquals(UploadStatus.DONE, manager.state.value.items[1].status)
        assertEquals(UploadStatus.DONE, manager.state.value.items[2].status)
        assertTrue(calls.contains("book2.pdf" to true))
        assertTrue(calls.contains("book3.pdf" to true))
    }

    @Test
    fun retryItem_retriesFailedUploadAndClearFinishedKeepsActiveAndConflicts() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var attempts = 0
        val manager = UploadQueueManager(
            uploadExecutor = { file, _, _ ->
                attempts++
                if (file.displayName == "conflict.pdf") {
                    UploadBookOutcome.PotentialDuplicate(sampleConflict("Conflict"))
                } else if (attempts == 1) {
                    UploadBookOutcome.Failure("Server unavailable")
                } else {
                    UploadBookOutcome.Ingested(sampleIngestResult("Recovered"))
                }
            },
            stageUri = { _, _ -> null },
            onBookIngested = {},
            clearAllStagedDir = {},
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        val flaky = createStagedFile("flaky.pdf")
        val conflict = createStagedFile("conflict.pdf")
        manager.enqueueStagedFiles(listOf(flaky, conflict))
        advanceUntilIdle()

        val flakyItem = manager.state.value.items.first { it.file.displayName == "flaky.pdf" }
        assertEquals(UploadStatus.ERROR, flakyItem.status)
        assertEquals("Server unavailable", flakyItem.error)
        assertTrue(flaky.cachedFile!!.exists())

        manager.retryItem(flakyItem.id)
        advanceUntilIdle()

        val retried = manager.state.value.items.first { it.id == flakyItem.id }
        assertEquals(UploadStatus.DONE, retried.status)
        assertEquals("Recovered", retried.result?.book?.title)

        manager.clearFinished()
        assertEquals(1, manager.state.value.items.size)
        assertEquals(UploadStatus.CONFLICT, manager.state.value.items.single().status)
    }

    @Test
    fun embeddedHighlightsPrompt_resolvesSequentiallyAndHandlesErrors() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val highlightChoicesSent = mutableListOf<Pair<String, UploadHighlightsChoice?>>()
        var failFirstChoice = true

        val manager = UploadQueueManager(
            uploadExecutor = { file, highlights, force ->
                highlightChoicesSent.add(file.displayName to highlights)
                when {
                    highlights == null -> UploadBookOutcome.Ingested(
                        sampleIngestResult(
                            title = file.displayName,
                            embeddedHighlightCount = 4,
                        )
                    )
                    failFirstChoice -> {
                        failFirstChoice = false
                        UploadBookOutcome.Failure("Temporary error")
                    }
                    else -> {
                        assertFalse(force)
                        UploadBookOutcome.Ingested(
                            sampleIngestResult(
                                title = file.displayName,
                                embeddedHighlightCount = 0,
                            )
                        )
                    }
                }
            },
            stageUri = { _, _ -> null },
            onBookIngested = {},
            clearAllStagedDir = {},
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        val pdf = createStagedFile("annotated.pdf")
        manager.enqueueStagedFiles(listOf(pdf))
        advanceUntilIdle()

        assertEquals(1, manager.state.value.highlightPrompts.size)
        assertEquals(1, manager.state.value.attentionCount)
        assertTrue(pdf.cachedFile!!.exists())

        // First attempt fails -> keeps prompt open with inline error
        manager.resolveHighlightPrompt(UploadHighlightsChoice.RESET)
        advanceUntilIdle()

        assertEquals(1, manager.state.value.highlightPrompts.size)
        assertEquals("Temporary error", manager.state.value.highlightChoiceError)

        // Second attempt succeeds -> clears prompt, updates badge, cleans temp file
        manager.resolveHighlightPrompt(UploadHighlightsChoice.PRESERVE)
        advanceUntilIdle()

        assertTrue(manager.state.value.highlightPrompts.isEmpty())
        assertNull(manager.state.value.highlightChoiceError)
        assertEquals(UploadHighlightsChoice.PRESERVE, manager.state.value.items.single().highlightsChoice)
        assertFalse(pdf.cachedFile.exists())
    }

    @Test
    fun reset_clearsQueueAndCallsDirectoryCleanup() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var cleanedDir = false
        val manager = UploadQueueManager(
            uploadExecutor = { file, _, _ ->
                UploadBookOutcome.PotentialDuplicate(sampleConflict(file.displayName))
            },
            stageUri = { _, _ -> null },
            onBookIngested = {},
            clearAllStagedDir = { cleanedDir = true },
            scope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        val file = createStagedFile("pending.pdf")
        manager.enqueueStagedFiles(listOf(file))
        advanceUntilIdle()
        assertEquals(1, manager.state.value.items.size)

        manager.reset()
        advanceUntilIdle()

        assertTrue(manager.state.value.items.isEmpty())
        assertTrue(manager.state.value.highlightPrompts.isEmpty())
        assertTrue(cleanedDir)
        assertFalse(file.cachedFile!!.exists())
    }
}
