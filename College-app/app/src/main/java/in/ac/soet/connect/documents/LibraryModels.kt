package `in`.ac.soet.connect.documents

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import `in`.ac.soet.connect.database.DocumentEntity

/** UI-facing snapshot of a document stored in the private library. */
data class LibraryDocument(
    val id: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val category: DocumentCategory,
    val origin: DocumentOrigin,
    val sourceUrl: String?,
    val sourcePageUrl: String?,
    val sourcePageTitle: String?,
    val sourceHost: String?,
    val acquiredAt: Long,
    val lastOpenedAt: Long?,
    val importSourceUri: String? = null,
    val importProvider: String? = null,
    val importProviderLabel: String? = null,
    val importDisplayName: String? = null,
    val importLastModified: Long? = null,
)

internal fun DocumentEntity.toLibraryDocument(): LibraryDocument = LibraryDocument(
    id = id,
    title = title,
    fileName = fileName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    category = category,
    origin = origin,
    sourceUrl = sourceUrl,
    sourcePageUrl = sourcePageUrl,
    sourcePageTitle = sourcePageTitle,
    sourceHost = sourceHost,
    acquiredAt = acquiredAt,
    lastOpenedAt = lastOpenedAt,
    importSourceUri = importSourceUri,
    importProvider = importProvider,
    importProviderLabel = importProviderLabel,
    importDisplayName = importDisplayName,
    importLastModified = importLastModified,
)

enum class LibrarySortOption {
    NEWEST,
    OLDEST,
    NAME,
    LARGEST,
}

data class LibraryFilterState(
    val query: String = "",
    val category: DocumentCategory? = null,
    val sort: LibrarySortOption = LibrarySortOption.NEWEST,
)

/**
 * Pure search/filter/sort logic for the library list. Kept free of Android types so it can be
 * unit-tested on the JVM.
 */
object LibraryQuery {

    private val whitespace = Regex("\\s+")

    fun apply(
        documents: List<LibraryDocument>,
        filter: LibraryFilterState,
    ): List<LibraryDocument> {
        val terms = searchTerms(filter.query)
        val filtered = documents.asSequence()
            .filter { filter.category == null || it.category == filter.category }
            .filter { matches(it, terms) }

        val comparator: Comparator<LibraryDocument> = when (filter.sort) {
            LibrarySortOption.NEWEST -> compareByDescending<LibraryDocument> { it.acquiredAt }
                .thenBy { it.title.lowercase(Locale.ROOT) }
            LibrarySortOption.OLDEST -> compareBy<LibraryDocument> { it.acquiredAt }
                .thenBy { it.title.lowercase(Locale.ROOT) }
            LibrarySortOption.NAME -> compareBy<LibraryDocument> { it.title.lowercase(Locale.ROOT) }
                .thenByDescending { it.acquiredAt }
            LibrarySortOption.LARGEST -> compareByDescending<LibraryDocument> { it.sizeBytes }
                .thenByDescending { it.acquiredAt }
        }
        return filtered.sortedWith(comparator).toList()
    }

    fun searchTerms(query: String): List<String> =
        query.trim().lowercase(Locale.ROOT).split(whitespace).filter { it.isNotEmpty() }

    /**
     * Case-insensitive search across title, file name, source page title/host and preserved
     * import metadata (original display name, provider label/authority and source URI).
     */
    fun matches(document: LibraryDocument, terms: List<String>): Boolean {
        if (terms.isEmpty()) return true
        val haystack = buildString {
            append(document.title)
            append(' ')
            append(document.fileName)
            append(' ')
            append(document.sourcePageTitle.orEmpty())
            append(' ')
            append(document.sourceHost.orEmpty())
            append(' ')
            append(document.importDisplayName.orEmpty())
            append(' ')
            append(document.importProviderLabel.orEmpty())
            append(' ')
            append(document.importProvider.orEmpty())
            append(' ')
            append(document.importSourceUri.orEmpty())
        }.lowercase(Locale.ROOT)
        return terms.all { haystack.contains(it) }
    }
}

/** Locale-aware display formatting helpers for the library list. */
object DocumentFormatting {

    private val sizeUnits = arrayOf("KB", "MB", "GB", "TB")

    fun formatSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        var value = safe.toDouble()
        var unitIndex = -1
        while (value >= 1024.0 && unitIndex < sizeUnits.lastIndex) {
            value /= 1024.0
            unitIndex++
        }
        val pattern = if (value >= 100.0) "%.0f" else "%.1f"
        return "${String.format(Locale.US, pattern, value)} ${sizeUnits[unitIndex]}"
    }

    fun formatDate(
        epochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        return DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(date)
    }

    fun formatDateTime(
        epochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val dateTime = Instant.ofEpochMilli(epochMillis).atZone(zone)
        return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale).format(dateTime)
    }
}
