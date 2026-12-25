package `in`.ac.soet.connect.downloads

import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.documents.DocumentCategory
import `in`.ac.soet.connect.documents.DocumentOrigin

class DownloadHistoryTest {

    private fun item(
        status: DownloadStatus = DownloadStatus.COMPLETED,
        documentId: String? = "doc-1",
        fileName: String? = "Syllabus.pdf",
        totalBytes: Long? = 1_024L,
        bytesDownloaded: Long = 1_024L,
        errorCode: DownloadErrorCode? = null,
        errorMessage: String? = null,
        completedAt: Long? = 1_700_000_000_000L,
        updatedAt: Long = 1_699_999_000_000L,
        sourcePageTitle: String? = "Syllabus",
        sourcePageUrl: String? = "https://soet.ac.in/syllabus",
    ): DownloadItem = DownloadItem(
        id = "record-1",
        sourceUrl = "https://api.soet.ac.in/uploads/syllabus.pdf",
        sourcePageUrl = sourcePageUrl,
        sourcePageTitle = sourcePageTitle,
        fileName = fileName,
        mimeType = "application/pdf",
        status = status,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        errorCode = errorCode,
        errorMessage = errorMessage,
        documentId = documentId,
        createdAt = 1_699_998_000_000L,
        updatedAt = updatedAt,
        completedAt = completedAt,
    )

    private fun documentEntity(): DocumentEntity = DocumentEntity(
        id = "doc-1",
        title = "Syllabus",
        fileName = "Syllabus.pdf",
        relativePath = "doc-1/Syllabus.pdf",
        mimeType = "application/pdf",
        sizeBytes = 1_024L,
        sha256 = "sha",
        origin = DocumentOrigin.DOWNLOAD,
        sourceUrl = "https://api.soet.ac.in/uploads/syllabus.pdf",
        sourcePageUrl = "https://soet.ac.in/syllabus",
        sourcePageTitle = "Syllabus",
        sourceHost = "api.soet.ac.in",
        category = DocumentCategory.SYLLABUS,
        acquiredAt = 1_700_000_000_000L,
        lastOpenedAt = null,
        openCount = 0,
        isFavorite = false,
    )

    @Test
    fun completedAvailableDocumentMapsAllFields() {
        val history = DownloadHistoryMapper.toHistoryItem(
            item = item(),
            document = documentEntity(),
            fileExists = true,
            fileSizeMatches = true,
        )

        assertEquals("Syllabus.pdf", history.documentName)
        assertEquals("api.soet.ac.in", history.sourceHost)
        assertEquals("https://soet.ac.in/syllabus", history.sourcePageUrl)
        assertEquals("Syllabus", history.sourcePageTitle)
        assertEquals(1_024L, history.sizeBytes)
        assertEquals(DownloadStatus.COMPLETED, history.status)
        assertEquals("doc-1", history.documentId)
        assertEquals(HistoryFileState.AVAILABLE, history.fileState)
        assertNull(history.errorCode)
        assertNull(history.errorMessage)
    }

    @Test
    fun deletedLibraryDocumentIsDistinguishedFromMissingFile() {
        val deleted = DownloadHistoryMapper.toHistoryItem(
            item = item(documentId = null),
            document = null,
            fileExists = false,
            fileSizeMatches = false,
        )
        assertEquals(HistoryFileState.DELETED, deleted.fileState)

        val missingFile = DownloadHistoryMapper.toHistoryItem(
            item = item(),
            document = null,
            fileExists = false,
            fileSizeMatches = false,
        )
        assertEquals(HistoryFileState.MISSING, missingFile.fileState)

        val wrongSize = DownloadHistoryMapper.toHistoryItem(
            item = item(),
            document = null,
            fileExists = true,
            fileSizeMatches = false,
        )
        assertEquals(HistoryFileState.MISSING, wrongSize.fileState)
    }

    @Test
    fun failedRecordKeepsErrorDetailsAndIsNotApplicableToFileState() {
        val history = DownloadHistoryMapper.toHistoryItem(
            item = item(
                status = DownloadStatus.FAILED,
                documentId = null,
                completedAt = null,
                totalBytes = null,
                bytesDownloaded = 256L,
                errorCode = DownloadErrorCode.NETWORK,
                errorMessage = "Connection reset",
            ),
            document = null,
            fileExists = false,
            fileSizeMatches = false,
        )

        assertEquals(DownloadStatus.FAILED, history.status)
        assertEquals(DownloadErrorCode.NETWORK, history.errorCode)
        assertEquals("Connection reset", history.errorMessage)
        assertEquals(HistoryFileState.NOT_APPLICABLE, history.fileState)
        assertEquals(256L, history.sizeBytes)
    }

    @Test
    fun blankOptionalMetadataIsNormalizedToNull() {
        val history = DownloadHistoryMapper.toHistoryItem(
            item = item(
                status = DownloadStatus.CANCELLED,
                documentId = null,
                fileName = "   ",
                sourcePageTitle = " ",
                sourcePageUrl = "",
                totalBytes = 0L,
                bytesDownloaded = 0L,
                errorMessage = "  ",
                completedAt = null,
            ),
            document = null,
            fileExists = false,
            fileSizeMatches = false,
        )

        assertNull(history.documentName)
        assertNull(history.sourcePageTitle)
        assertNull(history.sourcePageUrl)
        assertNull(history.sizeBytes)
        assertNull(history.errorMessage)
        assertEquals(HistoryFileState.NOT_APPLICABLE, history.fileState)
    }

    @Test
    fun timestampPrefersCompletionTimeAndFormatterIsDeterministic() {
        val completed = DownloadHistoryMapper.toHistoryItem(
            item = item(completedAt = 1_700_000_000_000L, updatedAt = 1_699_999_000_000L),
            document = null,
            fileExists = true,
            fileSizeMatches = true,
        )
        assertEquals(1_700_000_000_000L, DownloadHistoryFormatting.timestamp(completed))

        val failed = DownloadHistoryMapper.toHistoryItem(
            item = item(
                status = DownloadStatus.FAILED,
                completedAt = null,
                updatedAt = 1_700_000_500_000L,
            ),
            document = null,
            fileExists = false,
            fileSizeMatches = false,
        )
        assertEquals(1_700_000_500_000L, DownloadHistoryFormatting.timestamp(failed))
        assertEquals(
            "14 Nov 2023, 22:13",
            DownloadHistoryFormatting.formatDateTime(
                epochMillis = 1_700_000_000_000L,
                zone = ZoneOffset.UTC,
                locale = Locale.UK,
            ),
        )
    }
}
