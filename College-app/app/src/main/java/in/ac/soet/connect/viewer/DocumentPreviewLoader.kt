package `in`.ac.soet.connect.viewer

import kotlinx.coroutines.CancellationException
import `in`.ac.soet.connect.documents.DocumentRepository
import `in`.ac.soet.connect.documents.toLibraryDocument
import `in`.ac.soet.connect.storage.DocumentStore

/**
 * Resolves a library document to an offline preview. All file access stays inside the private
 * documents directory; missing or size-mismatched files become typed viewer errors instead of
 * crashes. Parsing is bounded by [ViewerLimits].
 */
class DocumentPreviewLoader(
    private val documentRepository: DocumentRepository,
    private val documentStore: DocumentStore,
) {

    suspend fun load(documentId: String): ViewerUiState {
        val entity = try {
            documentRepository.getEntity(documentId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return ViewerUiState.Error(
                document = null,
                format = ViewerFormat.UNSUPPORTED,
                file = null,
                reason = ViewerErrorReason.UNREADABLE,
            )
        } ?: return ViewerUiState.Error(
            document = null,
            format = ViewerFormat.UNSUPPORTED,
            file = null,
            reason = ViewerErrorReason.DOCUMENT_NOT_FOUND,
        )

        val document = entity.toLibraryDocument()
        val format = ViewerFormats.classify(document.fileName, document.mimeType)
        val file = documentStore.resolve(entity.relativePath)
        if (file == null || !file.isFile) {
            return ViewerUiState.Error(
                document = document,
                format = format,
                file = null,
                reason = ViewerErrorReason.FILE_MISSING,
            )
        }
        if (file.length() != document.sizeBytes) {
            return ViewerUiState.Error(
                document = document,
                format = format,
                file = file,
                reason = ViewerErrorReason.FILE_MISMATCH,
            )
        }

        return try {
            val content = when (format) {
                ViewerFormat.PDF -> ViewerContent.Pdf
                ViewerFormat.IMAGE -> ViewerContent.Image
                ViewerFormat.CSV -> ViewerContent.Table(CsvParser.parse(file))
                ViewerFormat.XLSX -> ViewerContent.Table(XlsxParser.parse(file))
                ViewerFormat.DOCX -> ViewerContent.Text(DocxOdtParser.extractDocx(file))
                ViewerFormat.ODT -> ViewerContent.Text(DocxOdtParser.extractOdt(file))
                ViewerFormat.TEXT -> {
                    val decoded = TextFileReader.read(file)
                    ViewerContent.Text(
                        ExtractedText(text = decoded.text, truncated = decoded.truncated),
                    )
                }
                ViewerFormat.UNSUPPORTED -> ViewerContent.Unsupported
            }
            val openedAt = documentRepository.currentTimeMillis()
            val markedOpened = runCatching {
                documentRepository.markOpened(document.id, openedAt)
            }.getOrDefault(false)
            ViewerUiState.Ready(
                document = if (markedOpened) document.copy(lastOpenedAt = openedAt) else document,
                format = format,
                file = file,
                content = content,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: OutOfMemoryError) {
            ViewerUiState.Error(
                document = document,
                format = format,
                file = file,
                reason = ViewerErrorReason.TOO_LARGE,
            )
        } catch (_: ViewerParseException) {
            ViewerUiState.Error(
                document = document,
                format = format,
                file = file,
                reason = ViewerErrorReason.CORRUPT_OR_UNSUPPORTED,
            )
        } catch (_: Exception) {
            ViewerUiState.Error(
                document = document,
                format = format,
                file = file,
                reason = ViewerErrorReason.CORRUPT_OR_UNSUPPORTED,
            )
        }
    }
}
