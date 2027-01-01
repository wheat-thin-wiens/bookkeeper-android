package dev.bookkeeper.android.feature.book

import dev.bookkeeper.android.core.network.generated.models.TagSummary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class BookTagsTest {

    @Test
    fun parseTagsSummary_trimsDropsBlanksAndDeduplicatesCaseInsensitively() {
        assertEquals(
            listOf("Sci-Fi", "classic", "space"),
            parseTagsSummary(" Sci-Fi , , classic , sci-fi , space "),
        )
        assertEquals(emptyList<String>(), parseTagsSummary("   , ,  "))
    }

    @Test
    fun addTagsFromInput_addsSingleOrCommaSeparatedTagsWithoutDuplicates() {
        val initial = listOf("Science", "Kotlin")
        assertEquals(
            listOf("Science", "Kotlin", "Android", "Compose"),
            addTagsFromInput(initial, " kotlin, Android , Compose , "),
        )
        assertEquals(initial, addTagsFromInput(initial, "   "))
    }

    @Test
    fun removeTag_removesMatchingTagCaseInsensitively() {
        val initial = listOf("Science", "Kotlin", "Android")
        assertEquals(
            listOf("Science", "Android"),
            removeTag(initial, "kotlin"),
        )
        assertEquals(initial, removeTag(initial, "nonexistent"))
    }

    @Test
    fun filterTagSuggestions_excludesSelectedAndPrioritizesPrefixMatches() {
        val available = listOf("Science", "Computer Science", "Sci-Fi", "Fantasy", "Scifi Classics")
        val selected = listOf("science")

        assertEquals(
            listOf("Computer Science", "Sci-Fi", "Fantasy", "Scifi Classics"),
            filterTagSuggestions(available, selected, query = ""),
        )
        assertEquals(
            listOf("Sci-Fi", "Scifi Classics", "Computer Science"),
            filterTagSuggestions(available, selected, query = "sci"),
        )
        assertEquals(
            listOf("Sci-Fi", "Scifi Classics"),
            filterTagSuggestions(available, selected, query = "sci", maxResults = 2),
        )
    }

    @Test
    fun sortAvailableTags_sortsByBookCountDescThenNameAsc() {
        val tags = listOf(
            TagSummary(UUID.randomUUID(), "zeta", 2L, "2026-01-01T00:00:00Z"),
            TagSummary(UUID.randomUUID(), "Alpha", 2L, "2026-01-01T00:00:00Z"),
            TagSummary(UUID.randomUUID(), "popular", 10L, "2026-01-01T00:00:00Z"),
            TagSummary(UUID.randomUUID(), "beta", 5L, "2026-01-01T00:00:00Z"),
        )

        assertEquals(
            listOf("popular", "beta", "Alpha", "zeta"),
            sortAvailableTags(tags),
        )
    }
}
