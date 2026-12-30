package dev.bookkeeper.android.core.network

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssetUrlProviderTest {
    private val provider = AssetUrlProvider(mockk(relaxed = true))

    @Test
    fun coverUrlForBase_constructsExpectedPath() {
        assertEquals(
            "https://books.local/api/v1/books/abc-123/cover",
            provider.coverUrlForBase("https://books.local/", "abc-123"),
        )
    }

    @Test
    fun coverUrlForBase_returnsNullForBlankBase() {
        assertNull(provider.coverUrlForBase("   ", "abc-123"))
    }

    @Test
    fun coverUrlForBase_appendsEncodedCacheBustVersion() {
        assertEquals(
            "https://books.local/api/v1/books/abc-123/cover?v=2026-12-30T10%3A15%3A00Z",
            provider.coverUrlForBase("https://books.local/", "abc-123", cacheBust = "2026-12-30T10:15:00Z"),
        )
    }

    @Test
    fun coverUrlForBase_ignoresBlankCacheBust() {
        assertEquals(
            "https://books.local/api/v1/books/abc-123/cover",
            provider.coverUrlForBase("https://books.local/", "abc-123", cacheBust = "   "),
        )
    }
}
