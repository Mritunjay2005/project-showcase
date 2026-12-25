package `in`.ac.soet.connect.downloads

/** Lifecycle states of a download record. */
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED,
}
