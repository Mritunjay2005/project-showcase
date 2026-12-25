package `in`.ac.soet.connect.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadRecordDao {

    @Query("SELECT * FROM download_records ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM download_records WHERE id = :id")
    suspend fun getById(id: String): DownloadRecordEntity?

    @Query(
        "SELECT * FROM download_records WHERE canonical_key = :canonicalKey " +
            "AND status IN ('QUEUED', 'DOWNLOADING') ORDER BY created_at DESC LIMIT 1",
    )
    suspend fun findActiveByCanonicalKey(canonicalKey: String): DownloadRecordEntity?

    @Query(
        "SELECT * FROM download_records WHERE canonical_key = :canonicalKey " +
            "AND status = 'COMPLETED' ORDER BY completed_at DESC LIMIT 1",
    )
    suspend fun findLatestCompletedByCanonicalKey(canonicalKey: String): DownloadRecordEntity?

    @Query("SELECT * FROM download_records WHERE status IN ('QUEUED', 'DOWNLOADING') ORDER BY created_at ASC")
    suspend fun getActiveRecords(): List<DownloadRecordEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: DownloadRecordEntity)

    @Update
    suspend fun update(record: DownloadRecordEntity)

    @Delete
    suspend fun delete(record: DownloadRecordEntity)

    @Query(
        "UPDATE download_records SET status = 'DOWNLOADING', attempt_count = attempt_count + 1, " +
            "started_at = :startedAt, updated_at = :updatedAt, error_code = NULL, error_message = NULL " +
            "WHERE id = :id AND status IN ('QUEUED', 'DOWNLOADING')",
    )
    suspend fun markDownloading(id: String, startedAt: Long, updatedAt: Long): Int

    @Query(
        "UPDATE download_records SET resolved_file_name = :fileName, mime_type = :mimeType, " +
            "total_bytes = :totalBytes, updated_at = :updatedAt WHERE id = :id AND status = 'DOWNLOADING'",
    )
    suspend fun updateHeaderMetadata(
        id: String,
        fileName: String?,
        mimeType: String?,
        totalBytes: Long?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE download_records SET bytes_downloaded = :bytesDownloaded, " +
            "total_bytes = COALESCE(:totalBytes, total_bytes), updated_at = :updatedAt " +
            "WHERE id = :id AND status = 'DOWNLOADING'",
    )
    suspend fun updateProgress(
        id: String,
        bytesDownloaded: Long,
        totalBytes: Long?,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE download_records SET status = 'QUEUED', bytes_downloaded = 0, total_bytes = NULL, " +
            "error_code = NULL, error_message = NULL, updated_at = :updatedAt " +
            "WHERE id = :id AND status IN ('QUEUED', 'DOWNLOADING')",
    )
    suspend fun markQueuedForNextAttempt(id: String, updatedAt: Long): Int

    @Query(
        "UPDATE download_records SET status = 'FAILED', error_code = :errorCode, " +
            "error_message = :errorMessage, updated_at = :updatedAt " +
            "WHERE id = :id AND status IN ('QUEUED', 'DOWNLOADING')",
    )
    suspend fun markFailed(id: String, errorCode: String, errorMessage: String?, updatedAt: Long): Int

    @Query(
        "UPDATE download_records SET status = 'CANCELLED', updated_at = :updatedAt " +
            "WHERE id = :id AND status IN ('QUEUED', 'DOWNLOADING')",
    )
    suspend fun markCancelled(id: String, updatedAt: Long): Int

    @Query(
        "UPDATE download_records SET status = 'QUEUED', bytes_downloaded = 0, total_bytes = NULL, " +
            "error_code = NULL, error_message = NULL, document_id = NULL, started_at = NULL, " +
            "completed_at = NULL, updated_at = :updatedAt " +
            "WHERE id = :id AND status IN ('FAILED', 'CANCELLED')",
    )
    suspend fun resetForRetry(id: String, updatedAt: Long): Int

    @Query(
        "UPDATE download_records SET status = 'COMPLETED', document_id = :documentId, " +
            "resolved_file_name = :fileName, mime_type = :mimeType, bytes_downloaded = :sizeBytes, " +
            "total_bytes = :sizeBytes, error_code = NULL, error_message = NULL, " +
            "completed_at = :completedAt, updated_at = :updatedAt " +
            "WHERE id = :id AND status = 'DOWNLOADING'",
    )
    suspend fun markCompleted(
        id: String,
        documentId: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        completedAt: Long,
        updatedAt: Long,
    ): Int
}
