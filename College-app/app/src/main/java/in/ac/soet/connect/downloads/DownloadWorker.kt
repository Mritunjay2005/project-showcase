package `in`.ac.soet.connect.downloads

import android.content.Context
import android.database.sqlite.SQLiteException
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import `in`.ac.soet.connect.AppContainer
import `in`.ac.soet.connect.SoetConnectApp
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.database.DownloadRecordEntity
import `in`.ac.soet.connect.documents.CategoryClassifier
import `in`.ac.soet.connect.documents.DocumentOrigin
import `in`.ac.soet.connect.storage.DocumentStore

/**
 * WorkManager worker that performs one native download attempt.
 *
 * The Worker retrieves the manual-DI container from [SoetConnectApp] so WorkManager's default
 * factory can construct it without adding a custom WorkerFactory. Room remains the source of
 * truth for status/progress; WorkManager provides process-death-safe scheduling and retry.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val recordId = inputData.getString(KEY_RECORD_ID) ?: return Result.failure()
        val app = applicationContext as? SoetConnectApp ?: return Result.failure()
        val container = app.container
        val repository = container.downloadRepository
        val store = container.documentStore

        val record = repository.getRecord(recordId) ?: return Result.success()
        if (record.status != DownloadStatus.QUEUED && record.status != DownloadStatus.DOWNLOADING) {
            return Result.success()
        }
        if (!repository.markDownloading(recordId, System.currentTimeMillis())) {
            return Result.success()
        }

        val resolved = try {
            DownloadResolver.resolve(record.sourceUrl)
        } catch (error: DownloadException) {
            return handleFailure(repository, store, recordId, error)
        }
        val hints = readHints()
        val staging = store.stagingFile(recordId)

        try {
            val fallbackUserAgent = withContext(Dispatchers.Main) {
                runCatching { WebSettings.getDefaultUserAgent(applicationContext) }.getOrDefault("")
            }
            val cookieProvider: suspend (String) -> String? = { url ->
                withContext(Dispatchers.Main) {
                    runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                }
            }

            var lastProgressAt = 0L
            var lastFraction = -1
            val streamed = container.httpFileDownloader.download(
                request = resolved,
                hints = hints,
                destination = staging,
                sourcePageUrl = record.sourcePageUrl,
                cookieProvider = cookieProvider,
                fallbackUserAgent = fallbackUserAgent,
                availableBytes = { store.availableBytes() },
                onHeaders = { fileName, mimeType, totalBytes ->
                    val timestamp = System.currentTimeMillis()
                    repository.updateHeaderMetadata(recordId, fileName, mimeType, totalBytes, timestamp)
                    lastProgressAt = timestamp
                    lastFraction = -1
                },
                onProgress = { bytesWritten, totalBytes ->
                    val timestamp = System.currentTimeMillis()
                    val fraction = if (totalBytes != null && totalBytes > 0L) {
                        ((bytesWritten * 100L) / totalBytes).toInt()
                    } else {
                        null
                    }
                    val percentMoved = fraction != null && fraction != lastFraction
                    if (timestamp - lastProgressAt >= PROGRESS_INTERVAL_MS || percentMoved) {
                        repository.updateProgress(recordId, bytesWritten, totalBytes, timestamp)
                        lastProgressAt = timestamp
                        if (fraction != null) lastFraction = fraction
                    }
                },
            )

            val validated = DownloadValidator.validate(
                file = staging,
                declaredMime = streamed.mimeType,
                provisionalFileName = streamed.provisionalFileName,
            )
            withContext(NonCancellable) {
                completeDownload(
                    container = container,
                    record = record,
                    validated = validated,
                    streamed = streamed,
                )
            }
            return Result.success()
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                runCatching { store.deleteStaging(recordId) }
                // Batch 5 has no user-facing cancel action; cancellation here means the system
                // stopped the worker (constraints/process lifecycle), so record it as interrupted.
                repository.markFailed(
                    recordId,
                    DownloadErrorCode.INTERRUPTED,
                    null,
                    System.currentTimeMillis(),
                )
            }
            throw error
        } catch (error: DownloadException) {
            return handleFailure(repository, store, recordId, error)
        } catch (_: Exception) {
            return handleFailure(
                repository,
                store,
                recordId,
                DownloadException(DownloadErrorCode.UNKNOWN),
            )
        } finally {
            // No-op after a successful finalize (the staging file was moved), removes leftover
            // staging bytes on failure, cancellation, or duplicate-content completion.
            runCatching { store.deleteStaging(recordId) }
        }
    }

    private suspend fun completeDownload(
        container: AppContainer,
        record: DownloadRecordEntity,
        validated: ValidatedDownload,
        streamed: StreamedDownload,
    ): Boolean {
        val repository = container.downloadRepository
        val store = container.documentStore
        val now = System.currentTimeMillis()

        val existing = repository.findDocumentBySha256(streamed.sha256)
        if (existing != null) {
            val existingFile = store.resolve(existing.relativePath)
            if (existingFile == null || !existingFile.isFile || existingFile.length() != existing.sizeBytes) {
                throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
            }
            val completed = repository.completeWithExistingDocument(
                recordId = record.id,
                documentId = existing.id,
                finalFileName = validated.fileName,
                mimeType = validated.mimeType,
                sizeBytes = streamed.bytesWritten,
                now = now,
            )
            if (!completed) store.deleteStaging(record.id)
            return completed
        }

        val documentId = UUID.randomUUID().toString()
        val finalized = try {
            store.finalize(record.id, documentId, validated.fileName)
        } catch (_: IOException) {
            throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
        }
        val sourceHost = DownloadHeadersPolicy.hostOf(record.sourceUrl)
        val category = CategoryClassifier.classify(
            origin = DocumentOrigin.DOWNLOAD,
            sourceHost = sourceHost,
            sourceUrl = record.sourceUrl,
            sourcePageUrl = record.sourcePageUrl,
            sourcePageTitle = record.sourcePageTitle,
            fileName = validated.fileName,
            mimeType = validated.mimeType,
        )
        val document = DocumentEntity(
            id = documentId,
            title = validated.fileName,
            fileName = validated.fileName,
            relativePath = finalized.relativePath,
            mimeType = validated.mimeType,
            sizeBytes = finalized.sizeBytes,
            sha256 = streamed.sha256,
            origin = DocumentOrigin.DOWNLOAD,
            sourceUrl = record.sourceUrl,
            sourcePageUrl = record.sourcePageUrl,
            sourcePageTitle = record.sourcePageTitle,
            sourceHost = sourceHost,
            category = category,
            acquiredAt = now,
            lastOpenedAt = null,
            openCount = 0,
            isFavorite = false,
        )

        return try {
            val completed = repository.completeWithNewDocument(
                recordId = record.id,
                document = document,
                finalFileName = validated.fileName,
                mimeType = validated.mimeType,
                sizeBytes = finalized.sizeBytes,
                now = now,
            )
            if (!completed) {
                store.deleteDocument(documentId)
                store.deleteStaging(record.id)
            }
            completed
        } catch (_: SQLiteException) {
            // Two downloads of identical content can race after hashing; link to the winner.
            store.deleteDocument(documentId)
            val winner = repository.findDocumentBySha256(streamed.sha256)
            if (winner != null) {
                val winnerFile = store.resolve(winner.relativePath)
                if (winnerFile != null && winnerFile.isFile && winnerFile.length() == winner.sizeBytes) {
                    val completed = repository.completeWithExistingDocument(
                        recordId = record.id,
                        documentId = winner.id,
                        finalFileName = validated.fileName,
                        mimeType = validated.mimeType,
                        sizeBytes = streamed.bytesWritten,
                        now = System.currentTimeMillis(),
                    )
                    if (!completed) store.deleteStaging(record.id)
                    return completed
                }
            }
            throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
        } catch (error: Exception) {
            store.deleteDocument(documentId)
            store.deleteStaging(record.id)
            throw error
        }
    }

    private suspend fun handleFailure(
        repository: DownloadRepository,
        store: DocumentStore,
        recordId: String,
        error: DownloadException,
    ): Result {
        runCatching { store.deleteStaging(recordId) }
        val now = System.currentTimeMillis()
        return if (error.retryable && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            if (repository.markQueuedForNextAttempt(recordId, now)) {
                Result.retry()
            } else {
                Result.success()
            }
        } else {
            repository.markFailed(recordId, error.code, error.detail?.take(300), now)
            Result.failure(workDataOf(KEY_ERROR_CODE to error.code.name))
        }
    }

    private fun readHints(): DownloadHints = DownloadHints(
        contentDisposition = inputData.getString(KEY_CONTENT_DISPOSITION),
        mimeType = inputData.getString(KEY_MIME_TYPE),
        contentLength = inputData.getLong(KEY_CONTENT_LENGTH, -1L).takeIf { it >= 0L },
        userAgent = inputData.getString(KEY_USER_AGENT),
    )

    companion object {
        const val KEY_RECORD_ID = "record_id"
        const val KEY_USER_AGENT = "user_agent"
        const val KEY_CONTENT_DISPOSITION = "content_disposition"
        const val KEY_MIME_TYPE = "mime_type"
        const val KEY_CONTENT_LENGTH = "content_length"
        const val KEY_ERROR_CODE = "error_code"
        const val MAX_RETRY_ATTEMPTS = 2
        const val PROGRESS_INTERVAL_MS = 500L
    }
}
