package `in`.ac.soet.connect.documents

import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.downloads.DOWNLOAD_BUFFER_BYTES
import `in`.ac.soet.connect.downloads.DownloadErrorCode
import `in`.ac.soet.connect.downloads.DownloadException
import `in`.ac.soet.connect.downloads.DownloadSizePolicy
import `in`.ac.soet.connect.downloads.DownloadValidator
import `in`.ac.soet.connect.downloads.FileNames
import `in`.ac.soet.connect.downloads.MAX_DOCUMENT_BYTES
import `in`.ac.soet.connect.storage.DocumentStore

sealed interface ImportResult {
    data class Imported(val documentId: String, val fileName: String) : ImportResult
    data class Duplicate(val fileName: String, val existingDocumentId: String) : ImportResult
    data class Failed(val fileName: String, val errorCode: DownloadErrorCode) : ImportResult
}

/**
 * Copies documents chosen through the system document picker (SAF) into private app storage.
 *
 * Picked URIs are read immediately; no persistable URI permission is requested. Files are copied
 * into staging, hashed, validated with the same rules as downloads, deduplicated by SHA-256, and
 * stored as [DocumentOrigin.IMPORT] documents without creating download history records.
 *
 * Import metadata (original display name, provider authority/label, source URI and provider
 * last-modified time) is preserved on the document row. Each import gets its own document
 * directory, so two different files with the same display name can coexist without overwriting.
 */
class ImportManager(
    private val importSource: ImportSource,
    private val documentRepository: DocumentRepository,
    private val documentStore: DocumentStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {

    suspend fun importAll(sourceKeys: List<String>): List<ImportResult> = withContext(Dispatchers.IO) {
        sourceKeys.map { sourceKey -> importOne(sourceKey) }
    }

    private suspend fun importOne(sourceKey: String): ImportResult {
        val stagingKey = "import-${UUID.randomUUID()}"
        var displayName: String? = null
        try {
            val metadata = importSource.readMetadata(sourceKey)
            displayName = metadata.displayName
            val provisionalName = FileNames.sanitize(
                metadata.displayName
                    ?: sourceKey.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                    ?: "document",
            )
            val staging = documentStore.stagingFile(stagingKey)
            val sha256 = copyToStaging(sourceKey, staging, metadata.sizeBytes)
            val validated = DownloadValidator.validate(
                file = staging,
                declaredMime = metadata.mimeType,
                provisionalFileName = provisionalName,
            )

            documentRepository.findBySha256(sha256)?.let { existing ->
                return ImportResult.Duplicate(validated.fileName, existing.id)
            }

            val documentId = idGenerator()
            val finalized = try {
                documentStore.finalize(stagingKey, documentId, validated.fileName)
            } catch (_: IOException) {
                throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
            }
            val now = clock()
            val category = CategoryClassifier.classify(
                origin = DocumentOrigin.IMPORT,
                sourceHost = null,
                sourceUrl = null,
                sourcePageUrl = null,
                sourcePageTitle = null,
                fileName = validated.fileName,
                mimeType = validated.mimeType,
            )
            val originalDisplayName = metadata.displayName?.trim()?.takeIf { it.isNotEmpty() }
            val title = (originalDisplayName ?: validated.fileName)
                .take(DocumentRepository.MAX_TITLE_LENGTH)
            val document = DocumentEntity(
                id = documentId,
                title = title,
                fileName = validated.fileName,
                relativePath = finalized.relativePath,
                mimeType = validated.mimeType,
                sizeBytes = finalized.sizeBytes,
                sha256 = sha256,
                origin = DocumentOrigin.IMPORT,
                sourceUrl = null,
                sourcePageUrl = null,
                sourcePageTitle = null,
                sourceHost = null,
                category = category,
                acquiredAt = now,
                lastOpenedAt = null,
                openCount = 0,
                isFavorite = false,
                importSourceUri = metadata.sourceUri?.takeIf { it.isNotBlank() } ?: sourceKey,
                importProvider = metadata.providerAuthority?.takeIf { it.isNotBlank() },
                importProviderLabel = metadata.providerLabel?.takeIf { it.isNotBlank() }
                    ?: ImportProviderLabels.friendly(metadata.providerAuthority),
                importDisplayName = originalDisplayName,
                importLastModified = metadata.lastModified?.takeIf { it >= 0L },
            )
            return try {
                documentRepository.insert(document)
                ImportResult.Imported(documentId, validated.fileName)
            } catch (error: CancellationException) {
                documentStore.deleteDocument(documentId)
                throw error
            } catch (_: Exception) {
                // A concurrent download/import may have inserted the same content first. Always
                // remove the finalized file so a failed insert cannot leave an orphan document.
                documentStore.deleteDocument(documentId)
                val existing = documentRepository.findBySha256(sha256)
                if (existing != null) {
                    ImportResult.Duplicate(validated.fileName, existing.id)
                } else {
                    ImportResult.Failed(validated.fileName, DownloadErrorCode.STORAGE_ERROR)
                }
            }
        } catch (error: DownloadException) {
            return ImportResult.Failed(displayName ?: "document", error.code)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ImportResult.Failed(displayName ?: "document", DownloadErrorCode.STORAGE_ERROR)
        } finally {
            documentStore.deleteStaging(stagingKey)
        }
    }

    private suspend fun copyToStaging(sourceKey: String, staging: java.io.File, declaredSize: Long?): String {
        DownloadSizePolicy.validateDeclaredLength(declaredSize, documentStore.availableBytes())
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        val input = try {
            importSource.openInputStream(sourceKey)
        } catch (_: IOException) {
            null
        } ?: throw DownloadException(DownloadErrorCode.UNSUPPORTED_TYPE)

        try {
            input.use { source ->
                FileOutputStream(staging).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = try {
                            source.read(buffer)
                        } catch (_: IOException) {
                            throw DownloadException(DownloadErrorCode.UNKNOWN)
                        }
                        if (read < 0) break
                        if (read == 0) continue
                        val nextWritten = written + read
                        if (nextWritten > MAX_DOCUMENT_BYTES) {
                            throw DownloadException(DownloadErrorCode.TOO_LARGE)
                        }
                        DownloadSizePolicy.ensureCanWriteChunk(
                            documentStore.availableBytes(),
                            read.toLong(),
                        )
                        try {
                            output.write(buffer, 0, read)
                        } catch (_: IOException) {
                            throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
                        }
                        digest.update(buffer, 0, read)
                        written = nextWritten
                    }
                    try {
                        output.flush()
                    } catch (_: IOException) {
                        throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
                    }
                    runCatching { output.fd.sync() }
                }
            }
        } finally {
            runCatching { input.close() }
        }

        if (written == 0L) throw DownloadException(DownloadErrorCode.EMPTY_FILE)
        DownloadSizePolicy.ensureReserve(documentStore.availableBytes())
        return digest.digest().joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }
}
