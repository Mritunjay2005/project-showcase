package `in`.ac.soet.connect.downloads

/** Hard limit for a single downloaded document/import (250 MiB). */
const val MAX_DOCUMENT_BYTES: Long = 250L * 1024L * 1024L

/** Free space that must remain on the internal storage after a download completes. */
const val FREE_SPACE_RESERVE_BYTES: Long = 50L * 1024L * 1024L

/** Size of the streaming buffer used for downloads. */
const val DOWNLOAD_BUFFER_BYTES: Int = 64 * 1024

enum class DownloadErrorCode {
    NETWORK,
    TIMEOUT,
    INTERRUPTED,
    UNAUTHORIZED,
    NOT_FOUND,
    HTTP_ERROR,
    UNEXPECTED_HTML,
    UNEXPECTED_CONTENT,
    EMPTY_FILE,
    TOO_LARGE,
    INSUFFICIENT_SPACE,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    UNSUPPORTED_TYPE,
    INVALID_FILE,
    DRIVE_INTERSTITIAL,
    INSECURE_REDIRECT,
    STORAGE_ERROR,
    UNKNOWN,
}

class DownloadException(
    val code: DownloadErrorCode,
    val retryable: Boolean = false,
    val detail: String? = null,
) : Exception(detail ?: code.name)

/**
 * A validated download request after resolving Drive/relative URLs.
 *
 * [sourceUrl] is the original absolute URL shown/stored as the source; [requestUrl] is the URL
 * that is actually fetched.
 */
data class ResolvedDownloadRequest(
    val sourceUrl: String,
    val requestUrl: String,
    val canonicalKey: String,
    val driveFileId: String? = null,
    val suggestedFileName: String? = null,
    val expectedMime: String? = null,
    val isDrive: Boolean = false,
    val requiresSiteCookies: Boolean = false,
)

/** WebView-originated download hints, available before any network response. */
data class DownloadHints(
    val contentDisposition: String? = null,
    val mimeType: String? = null,
    val contentLength: Long? = null,
    val userAgent: String? = null,
)

/** A user-triggered request to save the document at [url] into private storage. */
data class DownloadSubmission(
    val url: String,
    val sourcePageUrl: String? = null,
    val sourcePageTitle: String? = null,
    val hints: DownloadHints = DownloadHints(),
)

/** Metadata collected while streaming a response body to staging. */
data class StreamedDownload(
    val mimeType: String?,
    val contentDisposition: String?,
    val provisionalFileName: String?,
    val totalBytes: Long?,
    val bytesWritten: Long,
    val sha256: String,
    val finalUrl: String,
)

sealed interface DownloadSubmitResult {
    data class Started(val recordId: String) : DownloadSubmitResult
    data class AlreadyDownloading(val recordId: String) : DownloadSubmitResult
    data class AlreadyInLibrary(val documentId: String, val fileName: String) : DownloadSubmitResult
    data class Rejected(val code: DownloadErrorCode) : DownloadSubmitResult
}

/** Result of validating and resolving the final filename/MIME of a downloaded staging file. */
data class ValidatedDownload(
    val fileName: String,
    val mimeType: String,
)
