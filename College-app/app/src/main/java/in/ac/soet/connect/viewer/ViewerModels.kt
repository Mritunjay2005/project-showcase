package `in`.ac.soet.connect.viewer

import java.io.File
import java.util.Locale
import `in`.ac.soet.connect.documents.LibraryDocument
import `in`.ac.soet.connect.downloads.FileNames
import `in`.ac.soet.connect.downloads.MimeTypes

/** Viewer pipelines supported offline without WebView or third-party document libraries. */
enum class ViewerFormat {
    PDF,
    IMAGE,
    CSV,
    XLSX,
    DOCX,
    ODT,
    TEXT,
    UNSUPPORTED,
}

/** Safety limits for parsing untrusted documents in memory. */
object ViewerLimits {
    const val MAX_TEXT_CHARS = 200_000
    const val MAX_TEXT_BYTES = 4L * 1024L * 1024L
    const val MAX_TABLE_ROWS = 250
    const val MAX_TABLE_COLUMNS = 24
    const val MAX_XML_BYTES = 8L * 1024L * 1024L
    const val MAX_ZIP_TEXT_BYTES = 4L * 1024L * 1024L
    const val MAX_SHARED_STRINGS = 50_000
    const val MAX_SHARED_STRING_CHARS = 1_000_000
    const val MAX_CELL_CHARS = 4_096
    const val MAX_IMAGE_DIMENSION = 2_048
    const val MAX_PDF_RENDER_WIDTH = 1_600
    const val MAX_PDF_RENDER_HEIGHT = 3_000
}

/** Raised when a document cannot be parsed for in-app preview. */
class ViewerParseException(message: String) : Exception(message)

/** Parsed tabular content (CSV or first sheet of an XLSX workbook). */
data class SpreadsheetTable(
    val sheetName: String?,
    val rows: List<List<String>>,
    val truncated: Boolean,
)

/** Bounded plain-text extraction result. */
data class ExtractedText(
    val text: String,
    val truncated: Boolean,
)

/** Reason a document could not be shown in the in-app viewer. */
enum class ViewerErrorReason {
    DOCUMENT_NOT_FOUND,
    FILE_MISSING,
    FILE_MISMATCH,
    CORRUPT_OR_UNSUPPORTED,
    TOO_LARGE,
    UNREADABLE,
}

/** In-app preview content prepared for a document. */
sealed interface ViewerContent {
    data object Pdf : ViewerContent
    data object Image : ViewerContent
    data class Table(val table: SpreadsheetTable) : ViewerContent
    data class Text(val text: ExtractedText) : ViewerContent
    data object Unsupported : ViewerContent
}

/** UI state for the full-screen offline document viewer. */
sealed interface ViewerUiState {
    data object Idle : ViewerUiState

    data class Loading(val documentId: String) : ViewerUiState

    data class Ready(
        val document: LibraryDocument,
        val format: ViewerFormat,
        val file: File,
        val content: ViewerContent,
    ) : ViewerUiState

    data class Error(
        val document: LibraryDocument?,
        val format: ViewerFormat,
        val file: File?,
        val reason: ViewerErrorReason,
    ) : ViewerUiState
}

/** Chooses the offline viewer pipeline from the immutable file name and optional stored MIME. */
object ViewerFormats {

    fun classify(fileName: String, mimeType: String?): ViewerFormat {
        val extension = FileNames.extensionOf(fileName).lowercase(Locale.ROOT)
        formatForExtension(extension)?.let { return it }
        return formatForMime(MimeTypes.normalize(mimeType))
    }

    private fun formatForExtension(extension: String): ViewerFormat? = when (extension) {
        "pdf" -> ViewerFormat.PDF
        "png", "jpg", "jpeg", "gif", "webp", "bmp" -> ViewerFormat.IMAGE
        "csv" -> ViewerFormat.CSV
        "xlsx" -> ViewerFormat.XLSX
        "docx" -> ViewerFormat.DOCX
        "odt" -> ViewerFormat.ODT
        "txt" -> ViewerFormat.TEXT
        else -> null
    }

    private fun formatForMime(mime: String?): ViewerFormat = when (mime) {
        "application/pdf" -> ViewerFormat.PDF
        "image/png", "image/jpeg", "image/jpg", "image/gif", "image/webp", "image/bmp" ->
            ViewerFormat.IMAGE
        "text/csv", "application/csv" -> ViewerFormat.CSV
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> ViewerFormat.XLSX
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
            ViewerFormat.DOCX
        "application/vnd.oasis.opendocument.text" -> ViewerFormat.ODT
        "text/plain" -> ViewerFormat.TEXT
        else -> ViewerFormat.UNSUPPORTED
    }
}

/** MIME type used for content:// sharing and "Open with" intents. */
object ViewerMime {

    const val FALLBACK = "application/octet-stream"

    fun forSharing(fileName: String, storedMime: String?): String {
        val normalized = MimeTypes.normalize(storedMime)
        val extension = FileNames.extensionOf(fileName)
        val fromExtension = MimeTypes.mimeForExtension(extension)
        if (normalized == null || normalized == MimeTypes.OCTET_STREAM || normalized == "*/*") {
            return fromExtension ?: normalized ?: FALLBACK
        }
        return normalized
    }
}

/** Pure downsampling calculation for the image viewer (JVM-testable). */
object ImageDecodePolicy {

    fun calculateSampleSize(
        width: Int,
        height: Int,
        maxDimension: Int = ViewerLimits.MAX_IMAGE_DIMENSION,
    ): Int {
        if (width <= 0 || height <= 0) return 1
        val target = maxDimension.coerceAtLeast(1)
        var sample = 1
        while (width / sample > target || height / sample > target) {
            if (sample >= 1 shl 30) break
            sample *= 2
        }
        return sample
    }
}
