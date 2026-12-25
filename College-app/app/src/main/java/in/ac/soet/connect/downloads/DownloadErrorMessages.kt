package `in`.ac.soet.connect.downloads

import androidx.annotation.StringRes
import `in`.ac.soet.connect.R

/** Maps typed download/import failures to user-facing string resources. */
@StringRes
fun DownloadErrorCode.messageRes(): Int = when (this) {
    DownloadErrorCode.NETWORK -> R.string.download_error_network
    DownloadErrorCode.TIMEOUT -> R.string.download_error_timeout
    DownloadErrorCode.INTERRUPTED -> R.string.download_error_interrupted
    DownloadErrorCode.UNAUTHORIZED -> R.string.download_error_unauthorized
    DownloadErrorCode.NOT_FOUND -> R.string.download_error_not_found
    DownloadErrorCode.HTTP_ERROR -> R.string.download_error_http
    DownloadErrorCode.UNEXPECTED_HTML -> R.string.download_error_html
    DownloadErrorCode.UNEXPECTED_CONTENT -> R.string.download_error_content
    DownloadErrorCode.EMPTY_FILE -> R.string.download_error_empty
    DownloadErrorCode.TOO_LARGE -> R.string.download_error_too_large
    DownloadErrorCode.INSUFFICIENT_SPACE -> R.string.download_error_space
    DownloadErrorCode.INVALID_URL -> R.string.download_error_invalid_url
    DownloadErrorCode.UNSUPPORTED_SCHEME -> R.string.download_error_unsupported
    DownloadErrorCode.UNSUPPORTED_TYPE -> R.string.download_error_unsupported_type
    DownloadErrorCode.INVALID_FILE -> R.string.download_error_invalid_file
    DownloadErrorCode.DRIVE_INTERSTITIAL -> R.string.download_error_drive
    DownloadErrorCode.INSECURE_REDIRECT -> R.string.download_error_insecure
    DownloadErrorCode.STORAGE_ERROR -> R.string.download_error_storage
    DownloadErrorCode.UNKNOWN -> R.string.download_error_generic
}
