package `in`.ac.soet.connect.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import `in`.ac.soet.connect.downloads.DownloadStatus

@Entity(
    tableName = "download_records",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("document_id"),
        Index("created_at"),
        Index("status"),
        Index("canonical_key"),
    ],
)
data class DownloadRecordEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_url") val sourceUrl: String,
    @ColumnInfo(name = "canonical_key") val canonicalKey: String,
    @ColumnInfo(name = "source_page_url") val sourcePageUrl: String?,
    @ColumnInfo(name = "source_page_title") val sourcePageTitle: String?,
    @ColumnInfo(name = "resolved_file_name") val resolvedFileName: String?,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    val status: DownloadStatus,
    @ColumnInfo(name = "bytes_downloaded") val bytesDownloaded: Long,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "error_message") val errorMessage: String?,
    @ColumnInfo(name = "document_id") val documentId: String?,
    @ColumnInfo(name = "work_id") val workId: String?,
    @ColumnInfo(name = "attempt_count") val attemptCount: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "started_at") val startedAt: Long?,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
)
