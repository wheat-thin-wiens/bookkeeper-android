package dev.bookkeeper.android.feature.library

import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.storage.LibrarySortOption
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortTest {

    private fun entry(
        id: String,
        title: String,
        sortTitle: String = title,
        authorsSummary: String = "",
        authorSortName: String = "",
        createdAt: String = "",
        updatedAt: String = "",
    ): Pair<BookEntity, LibraryBookItem> {
        val entity = BookEntity(
            id = id,
            title = title,
            sortTitle = sortTitle,
            authorsSummary = authorsSummary,
            authorSortName = authorSortName,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
        val item = LibraryBookItem(
            id = id,
            title = title,
            authors = authorsSummary,
            coverUrl = null,
            primaryFormat = "pdf",
            pageCount = 100,
            isDownloaded = false,
            progress = null,
            currentPage = null,
        )
        return entity to item
    }

    @Test
    fun sortByTitleUsesSortTitleCaseInsensitively() {
        val books = listOf(
            entry(id = "1", title = "The Hobbit", sortTitle = "Hobbit, The"),
            entry(id = "2", title = "Dune", sortTitle = "Dune"),
            entry(id = "3", title = "foundation", sortTitle = "foundation"),
        )

        val sorted = sortBookEntries(books, LibrarySortOption.TITLE).map { it.second.id }

        assertEquals(listOf("2", "3", "1"), sorted)
    }

    @Test
    fun sortByAuthorLastNameUsesServerSortNameAndFallbackAndPutsAuthorlessLast() {
        val books = listOf(
            entry(id = "1", title = "No Author Book"),
            entry(id = "2", title = "Dune", authorsSummary = "Frank Herbert", authorSortName = "Herbert, Frank"),
            entry(id = "3", title = "Foundation", authorsSummary = "Isaac Asimov"),
            entry(id = "4", title = "The Hobbit", authorsSummary = "J. R. R. Tolkien", authorSortName = "Tolkien, J. R. R."),
        )

        val sorted = sortBookEntries(books, LibrarySortOption.AUTHOR_LAST_NAME).map { it.second.id }

        assertEquals(listOf("3", "2", "4", "1"), sorted)
    }

    @Test
    fun sortByRecentlyAddedOrdersNewestFirst() {
        val books = listOf(
            entry(id = "1", title = "Oldest", createdAt = "2025-01-10T10:00:00Z"),
            entry(id = "2", title = "Newest", createdAt = "2026-12-28T15:00:00Z"),
            entry(id = "3", title = "Middle", createdAt = "2026-06-01T12:00:00Z"),
        )

        val sorted = sortBookEntries(books, LibrarySortOption.RECENTLY_ADDED).map { it.second.id }

        assertEquals(listOf("2", "3", "1"), sorted)
    }
}
