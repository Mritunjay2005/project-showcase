package `in`.ac.soet.connect.ads

import `in`.ac.soet.connect.downloads.DownloadStatus

/**
 * Pure visibility policy for the native banner. The banner is allowed only on the Library and
 * History screens, and is suppressed on document viewing/sharing flows (where the viewer and
 * sharing actions live) and whenever a download is active.
 */
object AdBannerPolicy {
    fun isActiveDownload(status: DownloadStatus): Boolean =
        status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    fun hasActiveDownloads(statuses: Iterable<DownloadStatus>): Boolean =
        statuses.any(::isActiveDownload)

    fun shouldShowBanner(
        adsEnabled: Boolean,
        downloadsLoaded: Boolean,
        hasActiveDownloads: Boolean,
        isDocumentOrSharingScreenOpen: Boolean,
        isLibraryOrHistoryScreen: Boolean,
    ): Boolean = adsEnabled &&
        downloadsLoaded &&
        !hasActiveDownloads &&
        !isDocumentOrSharingScreenOpen &&
        isLibraryOrHistoryScreen
}
