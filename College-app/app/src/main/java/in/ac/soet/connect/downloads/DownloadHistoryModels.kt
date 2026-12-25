package `in`.ac.soet.connect.downloads

import java.time.ZoneId
import java.util.Locale
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.documents.DocumentFormatting

/** Availability of the library file referenced by a completed download record. */
enum class HistoryFileState {
    AVAILABLE,
    MISSING,
    DELETED,
    NOT_APPLICABLE,
}

/** UI-facing snapshot of one download history record. */
data class DownloadHistoryItem(
    val id: String,
    val documentName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
    val sourceUrl: String,
    val sourceHost: String?,
    val sourcePageUrl: String?,
    val sourcePageTitle: String?,
    val sizeBytes: Long?,
    val status: DownloadStatus,
    val errorCode: DownloadErrorCode?,
    val errorMessage: String?,
    val documentId: String?,
    val fileState: HistoryFileState,
)

/**
 * Pure mapping from a Room download record snapshot to a history item. File availability is
 * resolved by the caller and passed in so this logic stays JVM-testable.
 */
object DownloadHistoryMapper {

    fun toHistoryItem(
        item: DownloadItem,
        document: DocumentEntity?,
        fileExists: Boolean,
        fileSizeMatches: Boolean,
    ): DownloadHistoryItem {
        val fileState = when {
            item.status != DownloadStatus.COMPLETED -> HistoryFileState.NOT_APPLICABLE
            item.documentId == null -> HistoryFileState.DELETED
            document == null -> HistoryFileState.MISSING
            !fileExists || !fileSizeMatches -> HistoryFileState.MISSING
            else -> HistoryFileState.AVAILABLE
        }
        return DownloadHistoryItem(
            id = item.id,
            documentName = item.fileName?.takeIf { it.isNotBlank() },
            createdAt = item.createdAt,
            updatedAt = item.updatedAt,
            completedAt = item.completedAt,
            sourceUrl = item.sourceUrl,
            sourceHost = DownloadHeadersPolicy.hostOf(item.sourceUrl),
            sourcePageUrl = item.sourcePageUrl?.takeIf { it.isNotBlank() },
            sourcePageTitle = item.sourcePageTitle?.takeIf { it.isNotBlank() },
            sizeBytes = item.totalBytes?.takeIf { it > 0L }
                ?: item.bytesDownloaded.takeIf { it > 0L },
            status = item.status,
            errorCode = item.errorCode,
            errorMessage = item.errorMessage?.takeIf { it.isNotBlank() },
            documentId = item.documentId,
            fileState = fileState,
        )
    }
}

/** Formatting helpers for download history rows. */
object DownloadHistoryFormatting {

    /** Completed records show completion time; other records show their last update time. */
    fun timestamp(item: DownloadHistoryItem): Long = item.completedAt ?: item.updatedAt

    fun formatDateTime(
        epochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String = DocumentFormatting.formatDateTime(epochMillis, zone, locale)
}
