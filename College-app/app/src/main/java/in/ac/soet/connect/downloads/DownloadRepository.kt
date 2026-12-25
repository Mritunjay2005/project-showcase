package `in`.ac.soet.connect.downloads

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.database.DownloadRecordEntity
import `in`.ac.soet.connect.database.SoetDatabase

/** UI-facing snapshot of a download record. */
data class DownloadItem(
    val id: String,
    val sourceUrl: String,
    val sourcePageUrl: String?,
    val sourcePageTitle: String?,
    val fileName: String?,
    val mimeType: String?,
    val status: DownloadStatus,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
    val errorCode: DownloadErrorCode?,
    val errorMessage: String?,
    val documentId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
)

private fun DownloadRecordEntity.toItem(): DownloadItem = DownloadItem(
    id = id,
    sourceUrl = sourceUrl,
    sourcePageUrl = sourcePageUrl,
    sourcePageTitle = sourcePageTitle,
    fileName = resolvedFileName,
    mimeType = mimeType,
    status = status,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    errorCode = errorCode?.let { runCatching { DownloadErrorCode.valueOf(it) }.getOrNull() },
    errorMessage = errorMessage,
    documentId = documentId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    completedAt = completedAt,
)

/** Room-backed repository for download records and completion transactions. */
class DownloadRepository(private val database: SoetDatabase) {

    private val recordDao = database.downloadRecordDao()
    private val documentDao = database.documentDao()

    fun observeAll(): Flow<List<DownloadItem>> =
        recordDao.observeAll().map { records -> records.map(DownloadRecordEntity::toItem) }

    suspend fun getRecord(id: String): DownloadRecordEntity? = recordDao.getById(id)

    suspend fun findActiveByCanonicalKey(canonicalKey: String): DownloadRecordEntity? =
        recordDao.findActiveByCanonicalKey(canonicalKey)

    suspend fun findLatestCompletedByCanonicalKey(canonicalKey: String): DownloadRecordEntity? =
        recordDao.findLatestCompletedByCanonicalKey(canonicalKey)

    suspend fun getActiveRecords(): List<DownloadRecordEntity> = recordDao.getActiveRecords()

    suspend fun insertQueued(record: DownloadRecordEntity) = recordDao.insert(record)

    suspend fun markDownloading(id: String, now: Long): Boolean =
        recordDao.markDownloading(id, now, now) == 1

    suspend fun updateHeaderMetadata(
        id: String,
        fileName: String?,
        mimeType: String?,
        totalBytes: Long?,
        now: Long,
    ): Boolean = recordDao.updateHeaderMetadata(id, fileName, mimeType, totalBytes, now) == 1

    suspend fun updateProgress(
        id: String,
        bytesDownloaded: Long,
        totalBytes: Long?,
        now: Long,
    ): Boolean = recordDao.updateProgress(id, bytesDownloaded, totalBytes, now) == 1

    suspend fun markQueuedForNextAttempt(id: String, now: Long): Boolean =
        recordDao.markQueuedForNextAttempt(id, now) == 1

    suspend fun markFailed(id: String, code: DownloadErrorCode, message: String?, now: Long): Boolean =
        recordDao.markFailed(id, code.name, message, now) == 1

    suspend fun markCancelled(id: String, now: Long): Boolean =
        recordDao.markCancelled(id, now) == 1

    suspend fun resetForRetry(id: String, now: Long): Boolean =
        recordDao.resetForRetry(id, now) == 1

    suspend fun findDocumentBySha256(sha256: String): DocumentEntity? =
        documentDao.findBySha256(sha256)

    suspend fun getDocument(id: String): DocumentEntity? = documentDao.getById(id)

    suspend fun deleteDocumentRow(document: DocumentEntity) = documentDao.delete(document)

    /**
     * Inserts the new document and completes the download record in one transaction.
     * Returns false (and rolls back) if the record was cancelled or is no longer downloading.
     */
    suspend fun completeWithNewDocument(
        recordId: String,
        document: DocumentEntity,
        finalFileName: String,
        mimeType: String,
        sizeBytes: Long,
        now: Long,
    ): Boolean = database.withTransaction {
        val record = recordDao.getById(recordId) ?: return@withTransaction false
        if (record.status != DownloadStatus.DOWNLOADING) return@withTransaction false
        documentDao.insert(document)
        val updated = recordDao.markCompleted(
            id = recordId,
            documentId = document.id,
            fileName = finalFileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            completedAt = now,
            updatedAt = now,
        )
        if (updated != 1) {
            throw IllegalStateException("Download record changed during completion")
        }
        true
    }

    /** Completes a record by linking it to an existing document with identical SHA-256. */
    suspend fun completeWithExistingDocument(
        recordId: String,
        documentId: String,
        finalFileName: String,
        mimeType: String,
        sizeBytes: Long,
        now: Long,
    ): Boolean = database.withTransaction {
        val record = recordDao.getById(recordId) ?: return@withTransaction false
        if (record.status != DownloadStatus.DOWNLOADING) return@withTransaction false
        val updated = recordDao.markCompleted(
            id = recordId,
            documentId = documentId,
            fileName = finalFileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            completedAt = now,
            updatedAt = now,
        )
        updated == 1
    }
}
