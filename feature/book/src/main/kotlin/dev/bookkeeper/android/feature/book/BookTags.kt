package dev.bookkeeper.android.feature.book

import dev.bookkeeper.android.core.network.generated.models.TagSummary

internal fun parseTagsSummary(tagsSummary: String): List<String> =
    normalizeTags(tagsSummary.split(","))

internal fun normalizeTags(tags: Iterable<String>): List<String> {
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<String>()
    for (raw in tags) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) continue
        if (seen.add(trimmed.lowercase())) {
            result.add(trimmed)
        }
    }
    return result
}

internal fun addTagsFromInput(
    currentTags: List<String>,
    rawInput: String,
): List<String> {
    val incoming = rawInput.split(",")
    return normalizeTags(currentTags + incoming)
}

internal fun removeTag(
    currentTags: List<String>,
    tagToRemove: String,
): List<String> {
    val target = tagToRemove.trim().lowercase()
    return currentTags.filterNot { it.trim().lowercase() == target }
}

internal fun filterTagSuggestions(
    availableTags: List<String>,
    selectedTags: List<String>,
    query: String,
    maxResults: Int = 8,
): List<String> {
    if (maxResults <= 0) return emptyList()
    val selectedNormalized = selectedTags.mapTo(HashSet()) { it.trim().lowercase() }
    val candidates = normalizeTags(availableTags)
        .filterNot { it.lowercase() in selectedNormalized }

    val trimmedQuery = query.trim().lowercase()
    if (trimmedQuery.isEmpty()) {
        return candidates.take(maxResults)
    }

    val prefixMatches = mutableListOf<String>()
    val containsMatches = mutableListOf<String>()
    for (candidate in candidates) {
        val lower = candidate.lowercase()
        when {
            lower.startsWith(trimmedQuery) -> prefixMatches.add(candidate)
            lower.contains(trimmedQuery) -> containsMatches.add(candidate)
        }
    }
    return (prefixMatches + containsMatches).take(maxResults)
}

internal fun sortAvailableTags(tags: List<TagSummary>): List<String> =
    normalizeTags(
        tags.sortedWith(
            compareByDescending<TagSummary> { it.bookCount }
                .thenBy { it.name.trim().lowercase() }
        ).map { it.name }
    )
