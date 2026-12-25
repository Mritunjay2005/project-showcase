package `in`.ac.soet.connect.website

import androidx.annotation.StringRes
import `in`.ac.soet.connect.downloads.DownloadItem

enum class WebsiteErrorKind {
    NO_CONNECTION,
    TIMEOUT,
    SSL,
    SERVER,
    RENDERER,
    GENERIC,
}

data class WebsiteError(
    val kind: WebsiteErrorKind,
    val failedUrl: String?,
)

/** One-shot user-visible message (Toast) with optional format arguments. */
data class UiMessage(
    @param:StringRes val resId: Int,
    val formatArgs: List<Any> = emptyList(),
)

data class WebsiteUiState(
    val isLoading: Boolean = true,
    val progress: Int = 0,
    val error: WebsiteError? = null,
    val hasLoadedOnce: Boolean = false,
    val isRefreshing: Boolean = false,
    val activeDownloads: List<DownloadItem> = emptyList(),
)
