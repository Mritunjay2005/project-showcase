package `in`.ac.soet.connect.downloads

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import `in`.ac.soet.connect.database.DownloadRecordEntity
import `in`.ac.soet.connect.storage.DocumentStore

/**
 * Single entry point for user-initiated downloads.
 *
 * Deduplicates active downloads and already-downloaded documents by canonical key, persists a
 * QUEUED record, and schedules uniquely named WorkManager work. A mutex serializes submission so
 * a double trigger from LinkPolicy and WebView's DownloadListener for the same click cannot start
 * two downloads: the second submission sees the first record already in Room.
 */
class DownloadCoordinator(
    private val workManager: WorkManager,
    private val repository: DownloadRepository,
    private val documentStore: DocumentStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {

    private val mutex = Mutex()

    suspend fun submit(submission: DownloadSubmission): DownloadSubmitResult = withContext(Dispatchers.IO) {
        val resolved = try {
            DownloadResolver.resolve(submission.url)
        } catch (error: DownloadException) {
            return@withContext DownloadSubmitResult.Rejected(error.code)
        }
        mutex.withLock {
            val now = clock()

            repository.findActiveByCanonicalKey(resolved.canonicalKey)?.let { active ->
                return@withLock DownloadSubmitResult.AlreadyDownloading(active.id)
            }
            repository.findLatestCompletedByCanonicalKey(resolved.canonicalKey)?.let { completed ->
                val document = completed.documentId?.let { repository.getDocument(it) }
                if (document != null) {
                    val file = documentStore.resolve(document.relativePath)
                    if (file != null && file.isFile && file.length() == document.sizeBytes) {
                        return@withLock DownloadSubmitResult.AlreadyInLibrary(document.id, document.fileName)
                    }
                }
            }

            val recordId = idGenerator()
            val workRequest = buildWorkRequest(recordId, submission.hints)
            val record = DownloadRecordEntity(
                id = recordId,
                sourceUrl = resolved.sourceUrl,
                canonicalKey = resolved.canonicalKey,
                sourcePageUrl = submission.sourcePageUrl?.trim()?.takeIf { it.isNotBlank() },
                sourcePageTitle = submission.sourcePageTitle?.trim()?.takeIf { it.isNotBlank() },
                resolvedFileName = null,
                mimeType = null,
                status = DownloadStatus.QUEUED,
                bytesDownloaded = 0L,
                totalBytes = null,
                errorCode = null,
                errorMessage = null,
                documentId = null,
                workId = workRequest.id.toString(),
                attemptCount = 0,
                createdAt = now,
                updatedAt = now,
                startedAt = null,
                completedAt = null,
            )
            try {
                repository.insertQueued(record)
                workManager.enqueueUniqueWork(workName(recordId), ExistingWorkPolicy.KEEP, workRequest)
                DownloadSubmitResult.Started(recordId)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                runCatching {
                    repository.markFailed(recordId, DownloadErrorCode.UNKNOWN, null, clock())
                }
                DownloadSubmitResult.Rejected(DownloadErrorCode.UNKNOWN)
            }
        }
    }

    private fun buildWorkRequest(recordId: String, hints: DownloadHints): OneTimeWorkRequest {
        val dataBuilder = Data.Builder()
            .putString(DownloadWorker.KEY_RECORD_ID, recordId)
        sanitizeInput(hints.userAgent, 1024)?.let { dataBuilder.putString(DownloadWorker.KEY_USER_AGENT, it) }
        sanitizeInput(hints.contentDisposition, 2048)?.let {
            dataBuilder.putString(DownloadWorker.KEY_CONTENT_DISPOSITION, it)
        }
        sanitizeInput(hints.mimeType, 255)?.let { dataBuilder.putString(DownloadWorker.KEY_MIME_TYPE, it) }
        hints.contentLength?.takeIf { it >= 0L }?.let {
            dataBuilder.putLong(DownloadWorker.KEY_CONTENT_LENGTH, it)
        }
        return OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(dataBuilder.build())
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_SECONDS,
                TimeUnit.SECONDS,
            )
            .addTag(TAG_DOWNLOAD)
            .build()
    }

    private fun sanitizeInput(value: String?, maxLength: Int): String? {
        if (value.isNullOrBlank()) return null
        val cleaned = value.replace('\r', ' ').replace('\n', ' ').trim().take(maxLength)
        return cleaned.ifBlank { null }
    }

    companion object {
        const val TAG_DOWNLOAD = "download"
        const val BACKOFF_SECONDS = 15L

        fun workName(recordId: String): String = "download-$recordId"
    }
}
