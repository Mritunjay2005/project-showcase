package `in`.ac.soet.connect.downloads

/** Maps HTTP response statuses to typed download failures. */
object DownloadHttpStatusPolicy {

    fun errorFor(statusCode: Int): DownloadException = when (statusCode) {
        200 -> DownloadException(DownloadErrorCode.UNKNOWN, detail = "Unexpected success status check")
        401, 403 -> DownloadException(DownloadErrorCode.UNAUTHORIZED)
        404, 410 -> DownloadException(DownloadErrorCode.NOT_FOUND)
        408 -> DownloadException(DownloadErrorCode.TIMEOUT, retryable = true)
        429 -> DownloadException(DownloadErrorCode.HTTP_ERROR, retryable = true)
        in 500..599 -> DownloadException(DownloadErrorCode.HTTP_ERROR, retryable = true)
        else -> DownloadException(DownloadErrorCode.HTTP_ERROR)
    }
}

/** Size, max-document and free-space checks shared by preflight and streaming. */
object DownloadSizePolicy {

    /**
     * Validates a declared Content-Length. Returns the declared length, or null when unknown.
     * Throws a typed [DownloadException] when the transfer must be refused before writing.
     */
    fun validateDeclaredLength(length: Long?, availableBytes: Long): Long? {
        if (length == null || length < 0) return null
        if (length == 0L) throw DownloadException(DownloadErrorCode.EMPTY_FILE)
        if (length > MAX_DOCUMENT_BYTES) throw DownloadException(DownloadErrorCode.TOO_LARGE)
        ensureCanWriteChunk(availableBytes, length)
        return length
    }

    /** Checks that writing [incomingBytes] still leaves the configured free-space reserve. */
    fun ensureCanWriteChunk(availableBytes: Long, incomingBytes: Long) {
        if (incomingBytes < 0) return
        if (availableBytes < 0 || incomingBytes > Long.MAX_VALUE - FREE_SPACE_RESERVE_BYTES) {
            throw DownloadException(DownloadErrorCode.INSUFFICIENT_SPACE)
        }
        if (availableBytes < incomingBytes + FREE_SPACE_RESERVE_BYTES) {
            throw DownloadException(DownloadErrorCode.INSUFFICIENT_SPACE)
        }
    }

    fun ensureReserve(availableBytes: Long) {
        if (availableBytes < FREE_SPACE_RESERVE_BYTES) {
            throw DownloadException(DownloadErrorCode.INSUFFICIENT_SPACE)
        }
    }

    fun ensureTotalSize(totalBytes: Long) {
        if (totalBytes > MAX_DOCUMENT_BYTES) {
            throw DownloadException(DownloadErrorCode.TOO_LARGE)
        }
    }
}
