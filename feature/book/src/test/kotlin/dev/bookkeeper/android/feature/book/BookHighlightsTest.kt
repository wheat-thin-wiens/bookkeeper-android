package dev.bookkeeper.android.feature.book

import androidx.compose.ui.graphics.Color
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.network.generated.models.Annotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class BookHighlightsTest {

    private val bookId = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val userId = UUID.fromString("33333333-3333-3333-3333-333333333333")

    private fun makeEntity(
        id: String = "ann-1",
        location: String = "",
        page: Int? = null,
        quote: String? = "Sample quote",
        note: String? = null,
        color: String = "yellow",
        source: String = "user",
        createdAt: String = "2026-01-01T00:00:00Z",
    ): AnnotationEntity = AnnotationEntity(
        id = id,
        bookId = bookId.toString(),
        location = location,
        page = page,
        quote = quote,
        note = note,
        color = color,
        source = source,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun makeApiAnnotation(
        id: UUID = UUID.randomUUID(),
        location: String = "",
        page: Int? = null,
        quote: String? = "Sample quote",
        note: String? = null,
        color: String = "yellow",
        source: Annotation.Source = Annotation.Source.USER,
        createdAt: String = "2026-01-01T00:00:00Z",
    ): Annotation = Annotation(
        id = id,
        userId = userId,
        bookId = bookId,
        location = location,
        color = color,
        source = source,
        createdAt = createdAt,
        updatedAt = createdAt,
        page = page,
        quote = quote,
        note = note,
    )

    @Test
    fun formatAnnotationPages_formatsSinglePageNumber() {
        assertEquals("Page 42", formatAnnotationPages(makeEntity(page = 42)))
    }

    @Test
    fun formatAnnotationPages_formatsMultiPageRangeFromLocation() {
        assertEquals("Pages 12–13", formatAnnotationPages(makeEntity(page = 12, location = "12-13")))
        assertEquals("Pages 5–7", formatAnnotationPages(makeEntity(location = "pages:5-7")))
    }

    @Test
    fun formatAnnotationPages_collapsesIdenticalStartAndEndRange() {
        assertEquals("Page 9", formatAnnotationPages(makeEntity(location = "page:9-9")))
    }

    @Test
    fun formatAnnotationPages_parsesSinglePageFromLocationFallback() {
        assertEquals("Page 18", formatAnnotationPages(makeEntity(page = null, location = "page:18")))
    }

    @Test
    fun formatAnnotationPages_returnsNullWhenNoPageInfoAvailable() {
        assertNull(formatAnnotationPages(makeEntity(page = null, location = "epubcfi(/6/4!/4/2)")))
    }

    @Test
    fun sortAnnotationsByPage_sortsAscendingWithPagelessLastAndCreatedAtTieBreaker() {
        val a = makeEntity(id = "a", page = 20, createdAt = "2026-01-01T00:00:00Z")
        val b = makeEntity(id = "b", page = null, createdAt = "2026-01-01T00:00:00Z")
        val cLate = makeEntity(id = "c-late", page = 5, createdAt = "2026-01-02T00:00:00Z")
        val cEarly = makeEntity(id = "c-early", page = 5, createdAt = "2026-01-01T00:00:00Z")

        assertEquals(
            listOf("c-early", "c-late", "a", "b"),
            sortAnnotationsByPage(listOf(a, b, cLate, cEarly)).map { it.id },
        )
    }

    @Test
    fun filterHighlightedQuotes_dropsBlankQuotesAndSortsByPage() {
        val blank = makeEntity(id = "blank", page = 1, quote = "   ")
        val missing = makeEntity(id = "missing", page = 2, quote = null)
        val p10 = makeEntity(id = "p10", page = 10, quote = "Later quote")
        val p3 = makeEntity(id = "p3", page = 3, quote = "Earlier quote")

        assertEquals(
            listOf("p3", "p10"),
            filterHighlightedQuotes(listOf(blank, p10, missing, p3)).map { it.id },
        )
    }

    @Test
    fun resolveHighlightColor_handlesNamedShortHexFullHexAndFallback() {
        assertEquals(Color(0xFF22C55E), resolveHighlightColor("green"))
        assertEquals(Color(0xFF3B82F6), resolveHighlightColor("  BLUE "))
        assertEquals(Color(0xFFFF00AA), resolveHighlightColor("#f0a"))
        assertEquals(Color(0xFF123456), resolveHighlightColor("#123456"))
        assertEquals(Color(0xFFEAB308), resolveHighlightColor("unknown"))
    }

    @Test
    fun summarizePdfImport_reportsNewlyImportedHighlightsWhenNoneExisted() {
        val importedId = UUID.randomUUID()
        val imported = makeApiAnnotation(
            id = importedId,
            page = 10,
            quote = "First quote",
            source = Annotation.Source.PDF_IMPORT,
        )

        val summary = summarizePdfImport(emptyList(), listOf(imported))

        assertEquals(1, summary.addedCount)
        assertEquals(0, summary.alreadyRegisteredCount)
        assertTrue(importedId.toString() in summary.newIds)
        assertEquals("Imported 1 new highlight from PDF.", summary.message)
    }

    @Test
    fun summarizePdfImport_distinguishesAlreadyRegisteredHighlightsOnReimport() {
        val existingId = UUID.randomUUID()
        val existingEntity = makeEntity(
            id = existingId.toString(),
            page = 10,
            quote = "First quote",
            source = PDF_IMPORT_SOURCE,
        )
        val existingApi = makeApiAnnotation(
            id = existingId,
            page = 10,
            quote = "First quote",
            source = Annotation.Source.PDF_IMPORT,
        )

        val summary = summarizePdfImport(listOf(existingEntity), listOf(existingApi))

        assertEquals(0, summary.addedCount)
        assertEquals(1, summary.alreadyRegisteredCount)
        assertEquals(
            "1 PDF highlight is already registered; no new highlights found.",
            summary.message,
        )
    }

    @Test
    fun summarizePdfImport_reportsBothNewAndAlreadyRegisteredHighlights() {
        val existingId = UUID.randomUUID()
        val addedId = UUID.randomUUID()
        val existingEntity = makeEntity(
            id = existingId.toString(),
            page = 10,
            quote = "First quote",
            source = PDF_IMPORT_SOURCE,
        )
        val existingApi = makeApiAnnotation(
            id = existingId,
            page = 10,
            quote = "First quote",
            source = Annotation.Source.PDF_IMPORT,
        )
        val addedApi = makeApiAnnotation(
            id = addedId,
            page = 22,
            quote = "Second quote",
            source = Annotation.Source.PDF_IMPORT,
        )

        val summary = summarizePdfImport(listOf(existingEntity), listOf(existingApi, addedApi))

        assertEquals(1, summary.addedCount)
        assertEquals(1, summary.alreadyRegisteredCount)
        assertTrue(addedId.toString() in summary.newIds)
        assertFalse(existingId.toString() in summary.newIds)
        assertEquals("Imported 1 new highlight (1 already registered).", summary.message)
    }

    @Test
    fun summarizePdfImport_reportsWhenNoEmbeddedHighlightsExist() {
        val summary = summarizePdfImport(emptyList(), emptyList())

        assertEquals(0, summary.addedCount)
        assertEquals(0, summary.alreadyRegisteredCount)
        assertEquals("No embedded highlights found in this PDF.", summary.message)
    }
}
