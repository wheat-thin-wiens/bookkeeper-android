package dev.bookkeeper.android.feature.book

import androidx.compose.ui.graphics.Color
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.network.generated.models.Annotation
import java.time.Instant

private val PageRangeRegex = Regex("""^(?:pages?:?)?\s*(\d+)\s*[-–]\s*(\d+)$""", RegexOption.IGNORE_CASE)
private val SinglePageRegex = Regex("""^page:?\s*(\d+)$""", RegexOption.IGNORE_CASE)
private val HexColorRegex = Regex("""^#([0-9a-f]{3}|[0-9a-f]{6})$""", RegexOption.IGNORE_CASE)

private val NamedHighlightColors = mapOf(
    "yellow" to Color(0xFFEAB308),
    "amber" to Color(0xFFF59E0B),
    "orange" to Color(0xFFF97316),
    "green" to Color(0xFF22C55E),
    "blue" to Color(0xFF3B82F6),
    "purple" to Color(0xFFA855F7),
    "pink" to Color(0xFFEC4899),
    "red" to Color(0xFFEF4444),
)

private val DefaultHighlightColor = Color(0xFFEAB308)

internal const val PDF_IMPORT_SOURCE = "pdf_import"

internal fun resolveHighlightColor(color: String): Color {
    val normalized = color.trim().lowercase()
    NamedHighlightColors[normalized]?.let { return it }

    val hexMatch = HexColorRegex.matchEntire(normalized)
    if (hexMatch != null) {
        val digits = hexMatch.groupValues[1]
        val expanded = if (digits.length == 3) {
            buildString(6) {
                for (ch in digits) {
                    append(ch)
                    append(ch)
                }
            }
        } else {
            digits
        }
        val rgb = expanded.toLongOrNull(16)
        if (rgb != null) {
            return Color(0xFF000000L or rgb)
        }
    }

    return DefaultHighlightColor
}

internal fun formatAnnotationPages(annotation: AnnotationEntity): String? =
    formatAnnotationPages(location = annotation.location, page = annotation.page)

internal fun formatAnnotationPages(location: String, page: Int?): String? {
    val trimmedLocation = location.trim()
    val rangeMatch = PageRangeRegex.matchEntire(trimmedLocation)
    if (rangeMatch != null) {
        val start = rangeMatch.groupValues[1].toIntOrNull()
        val end = rangeMatch.groupValues[2].toIntOrNull()
        if (start != null && end != null) {
            return if (start == end) "Page $start" else "Pages $start–$end"
        }
    }

    if (page != null) {
        return "Page $page"
    }

    val singleMatch = SinglePageRegex.matchEntire(trimmedLocation)
    if (singleMatch != null) {
        val singlePage = singleMatch.groupValues[1].toIntOrNull()
        if (singlePage != null) {
            return "Page $singlePage"
        }
    }

    return null
}

internal fun sortAnnotationsByPage(annotations: List<AnnotationEntity>): List<AnnotationEntity> =
    annotations.sortedWith(
        compareBy<AnnotationEntity> { it.page ?: Int.MAX_VALUE }
            .thenBy { parseCreatedAtMillis(it.createdAt) }
            .thenBy { it.createdAt }
    )

internal fun filterHighlightedQuotes(annotations: List<AnnotationEntity>): List<AnnotationEntity> =
    sortAnnotationsByPage(annotations.filter { !it.quote.isNullOrBlank() })

private fun parseCreatedAtMillis(isoTimestamp: String): Long =
    runCatching { Instant.parse(isoTimestamp).toEpochMilli() }.getOrDefault(Long.MAX_VALUE)

internal data class PdfImportSummary(
    val newIds: Set<String>,
    val addedCount: Int,
    val alreadyRegisteredCount: Int,
    val message: String,
)

private fun annotationContentKey(page: Int?, quote: String?): String =
    "${page ?: ""}:${quote.orEmpty().trim().lowercase()}"

internal fun summarizePdfImport(
    previous: List<AnnotationEntity>,
    importedItems: List<Annotation>,
): PdfImportSummary {
    val previousIds = previous.map { it.id }.toSet()
    val previousContentKeys = previous
        .filter { !it.quote.isNullOrBlank() }
        .map { annotationContentKey(it.page, it.quote) }
        .toSet()

    val pdfItems = importedItems.filter { it.source.value == PDF_IMPORT_SOURCE }
    val newIds = LinkedHashSet<String>()
    var alreadyRegisteredCount = 0

    for (item in importedItems) {
        val itemId = item.id.toString()
        val isNewById = itemId !in previousIds
        val hasQuote = !item.quote.isNullOrBlank()
        val isDuplicateContent =
            hasQuote && annotationContentKey(item.page, item.quote) in previousContentKeys

        if (isNewById && !isDuplicateContent) {
            newIds.add(itemId)
        } else if (item.source.value == PDF_IMPORT_SOURCE) {
            alreadyRegisteredCount += 1
        }
    }

    val addedCount = newIds.size
    val message = when {
        addedCount > 0 && alreadyRegisteredCount > 0 ->
            "Imported $addedCount new ${if (addedCount == 1) "highlight" else "highlights"} ($alreadyRegisteredCount already registered)."
        addedCount > 0 ->
            "Imported $addedCount new ${if (addedCount == 1) "highlight" else "highlights"} from PDF."
        alreadyRegisteredCount > 0 ->
            if (alreadyRegisteredCount == 1) {
                "1 PDF highlight is already registered; no new highlights found."
            } else {
                "All $alreadyRegisteredCount PDF highlights are already registered; no new highlights found."
            }
        pdfItems.isEmpty() -> "No embedded highlights found in this PDF."
        else -> "No new PDF highlights found."
    }

    return PdfImportSummary(
        newIds = newIds,
        addedCount = addedCount,
        alreadyRegisteredCount = alreadyRegisteredCount,
        message = message,
    )
}
