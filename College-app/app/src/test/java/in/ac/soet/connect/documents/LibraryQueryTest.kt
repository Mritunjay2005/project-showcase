package `in`.ac.soet.connect.documents

import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryQueryTest {

    private fun document(
        id: String,
        title: String,
        fileName: String = "$id.pdf",
        category: DocumentCategory = DocumentCategory.OTHER,
        origin: DocumentOrigin = DocumentOrigin.DOWNLOAD,
        sizeBytes: Long = 1_000L,
        acquiredAt: Long = 1_000L,
        sourceHost: String? = "soet.ac.in",
        sourcePageTitle: String? = null,
    ): LibraryDocument = LibraryDocument(
        id = id,
        title = title,
        fileName = fileName,
        mimeType = "application/pdf",
        sizeBytes = sizeBytes,
        category = category,
        origin = origin,
        sourceUrl = null,
        sourcePageUrl = null,
        sourcePageTitle = sourcePageTitle,
        sourceHost = sourceHost,
        acquiredAt = acquiredAt,
        lastOpenedAt = null,
    )

    private val documents = listOf(
        document(
            id = "a",
            title = "Fee Receipt October",
            fileName = "fee-receipt-oct.pdf",
            category = DocumentCategory.FEE_RECEIPTS,
            sizeBytes = 5_000L,
            acquiredAt = 300L,
            sourceHost = "api.soet.ac.in",
            sourcePageTitle = "Fee Payment",
        ),
        document(
            id = "b",
            title = "CE III Scheme",
            fileName = "ce-iii-scheme.pdf",
            category = DocumentCategory.SYLLABUS,
            sizeBytes = 2_000L,
            acquiredAt = 100L,
            sourceHost = "drive.google.com",
        ),
        document(
            id = "c",
            title = "Imported Assignments",
            fileName = "assignment-1.pdf",
            category = DocumentCategory.ASSIGNMENTS,
            origin = DocumentOrigin.IMPORT,
            sizeBytes = 9_000L,
            acquiredAt = 200L,
            sourceHost = null,
        ),
    )

    @Test
    fun searchIsCaseInsensitiveAndMatchesTitleFileNamePageTitleAndHost() {
        assertEquals(listOf("a"), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "FEE RECEIPT"))))
        assertEquals(listOf("c"), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "assignment"))))
        assertEquals(listOf("b"), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "drive.google.com"))))
        assertEquals(listOf("a"), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "payment"))))
        assertEquals(emptyList<String>(), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "missing"))))
    }

    @Test
    fun searchTermsUseAndSemantics() {
        assertEquals(listOf("a"), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "fee october"))))
        assertEquals(emptyList<String>(), ids(LibraryQuery.apply(documents, LibraryFilterState(query = "fee scheme"))))
        assertTrue(LibraryQuery.apply(documents, LibraryFilterState(query = "   ")).size == 3)
    }

    @Test
    fun categoryFilterShowsOnlySelectedCategory() {
        assertEquals(
            listOf("b"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(category = DocumentCategory.SYLLABUS))),
        )
        assertEquals(
            listOf("c"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(category = DocumentCategory.ASSIGNMENTS))),
        )
        assertEquals(
            emptyList<String>(),
            ids(LibraryQuery.apply(documents, LibraryFilterState(category = DocumentCategory.NOTICES))),
        )
        assertEquals(3, LibraryQuery.apply(documents, LibraryFilterState(category = null)).size)
    }

    @Test
    fun categoryFilterCombinesWithSearchAndSort() {
        val filtered = LibraryQuery.apply(
            documents,
            LibraryFilterState(
                query = "pdf",
                category = DocumentCategory.FEE_RECEIPTS,
                sort = LibrarySortOption.NAME,
            ),
        )
        assertEquals(listOf("a"), ids(filtered))
    }

    @Test
    fun sortingSupportsNewestOldestNameAndLargest() {
        assertEquals(
            listOf("a", "c", "b"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(sort = LibrarySortOption.NEWEST))),
        )
        assertEquals(
            listOf("b", "c", "a"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(sort = LibrarySortOption.OLDEST))),
        )
        assertEquals(
            listOf("b", "a", "c"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(sort = LibrarySortOption.NAME))),
        )
        assertEquals(
            listOf("c", "a", "b"),
            ids(LibraryQuery.apply(documents, LibraryFilterState(sort = LibrarySortOption.LARGEST))),
        )
    }

    @Test
    fun formattingUsesReadableSizesAndDates() {
        assertEquals("0 B", DocumentFormatting.formatSize(0L))
        assertEquals("512 B", DocumentFormatting.formatSize(512L))
        assertEquals("1.0 KB", DocumentFormatting.formatSize(1024L))
        assertEquals("1.5 MB", DocumentFormatting.formatSize(1024L * 1024L + 512L * 1024L))
        assertEquals("100 MB", DocumentFormatting.formatSize(100L * 1024L * 1024L))
        assertEquals(
            "25 Dec 2026",
            DocumentFormatting.formatDate(
                epochMillis = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli(),
                zone = ZoneOffset.UTC,
                locale = Locale.US,
            ),
        )
    }

    private fun ids(documents: List<LibraryDocument>): List<String> = documents.map { it.id }
}
