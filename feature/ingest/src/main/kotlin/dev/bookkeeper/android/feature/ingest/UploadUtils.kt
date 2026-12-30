package dev.bookkeeper.android.feature.ingest

import dev.bookkeeper.android.core.network.generated.models.DuplicateMatch
import dev.bookkeeper.android.core.network.generated.models.MetadataSuggestion
import java.util.Locale

enum class UploadHighlightsChoice(val apiValue: String) {
    PRESERVE("preserve"),
    RESET("reset"),
}

private val SUPPORTED_EXTENSIONS = setOf(".epub", ".pdf")
private val SUPPORTED_MIME_TYPES = setOf("application/epub+zip", "application/pdf")

internal fun isSupportedBookFile(displayName: String, mimeType: String?): Boolean {
    val lowerName = displayName.lowercase(Locale.ROOT)
    if (SUPPORTED_EXTENSIONS.any { lowerName.endsWith(it) }) {
        return true
    }
    val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    return normalizedMime != null && normalizedMime in SUPPORTED_MIME_TYPES
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

internal fun formatDuplicateMatchReason(reason: DuplicateMatch.MatchReason): String = when (reason) {
    DuplicateMatch.MatchReason.ISBN_13 -> "Same ISBN-13"
    DuplicateMatch.MatchReason.ISBN_10 -> "Same ISBN-10"
    DuplicateMatch.MatchReason.TITLE_AUTHOR -> "Same title & author"
    DuplicateMatch.MatchReason.TITLE -> "Same title"
}

internal fun formatMetadataProvider(provider: MetadataSuggestion.Provider): String = when (provider) {
    MetadataSuggestion.Provider.OPENLIBRARY -> "Open Library"
    MetadataSuggestion.Provider.GOOGLEBOOKS -> "Google Books"
}
