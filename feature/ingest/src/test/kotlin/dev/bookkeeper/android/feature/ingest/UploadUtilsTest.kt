package dev.bookkeeper.android.feature.ingest

import dev.bookkeeper.android.core.network.generated.models.DuplicateMatch
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadUtilsTest {

    @Test
    fun isSupportedBookFile_acceptsPdfAndEpubByExtensionOrMime() {
        assertTrue(isSupportedBookFile("book.pdf", "application/octet-stream"))
        assertTrue(isSupportedBookFile("BOOK.EPUB", null))
        assertTrue(isSupportedBookFile("document", "application/pdf"))
        assertTrue(isSupportedBookFile("document", "application/epub+zip; charset=utf-8"))
        assertFalse(isSupportedBookFile("notes.txt", "text/plain"))
        assertFalse(isSupportedBookFile("archive.zip", "application/zip"))
    }

    @Test
    fun formatBytes_formatsUnitsConsistentlyWithWeb() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("512 B", formatBytes(512L))
        assertEquals("1.5 KB", formatBytes(1536L))
        assertEquals("2.5 MB", formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun formatDuplicateMatchReason_returnsExpectedLabels() {
        assertEquals("Same ISBN-13", formatDuplicateMatchReason(DuplicateMatch.MatchReason.ISBN_13))
        assertEquals("Same ISBN-10", formatDuplicateMatchReason(DuplicateMatch.MatchReason.ISBN_10))
        assertEquals("Same title & author", formatDuplicateMatchReason(DuplicateMatch.MatchReason.TITLE_AUTHOR))
        assertEquals("Same title", formatDuplicateMatchReason(DuplicateMatch.MatchReason.TITLE))
    }

    @Test
    fun formatMetadataProvider_returnsExpectedNames() {
        assertEquals("Open Library", formatMetadataProvider(MetadataSuggestion.Provider.OPENLIBRARY))
        assertEquals("Google Books", formatMetadataProvider(MetadataSuggestion.Provider.GOOGLEBOOKS))
    }
}
