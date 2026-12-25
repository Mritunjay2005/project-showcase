package `in`.ac.soet.connect.website

import android.annotation.SuppressLint
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.SoetConnectApp
import `in`.ac.soet.connect.downloads.DownloadErrorCode
import `in`.ac.soet.connect.downloads.DownloadHints
import `in`.ac.soet.connect.downloads.DownloadItem
import `in`.ac.soet.connect.downloads.DownloadStatus
import `in`.ac.soet.connect.downloads.DownloadSubmission
import `in`.ac.soet.connect.downloads.DownloadSubmitResult
import `in`.ac.soet.connect.downloads.messageRes

/**
 * Owns the single retained WebView for the Website tab and exposes its UI state.
 *
 * The WebView uses the application context and survives tab switches and configuration changes.
 * Website content, authentication and sessions remain entirely owned by the live website.
 */
class WebsiteViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application = application
    private val appContainer = (application as SoetConnectApp).container
    private val downloadCoordinator = appContainer.downloadCoordinator
    private val downloadRepository = appContainer.downloadRepository

    private val _uiState = MutableStateFlow(WebsiteUiState())
    val uiState: StateFlow<WebsiteUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    // The WebView uses the application context. The container is only referenced while the
    // Website tab is composed and is cleared in unbindContainer/onCleared.
    @SuppressLint("StaticFieldLeak")
    private var webView: WebView? = null

    @SuppressLint("StaticFieldLeak")
    private var container: ViewGroup? = null

    private var lastUrl: String = WebsiteConfig.HOME_URL
    private var lastTitle: String? = null
    private var terminalIdsSeen: Set<String>? = null

    init {
        val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        WebView.setWebContentsDebuggingEnabled(debuggable)
        CookieManager.getInstance().setAcceptCookie(true)
        viewModelScope.launch {
            downloadRepository.observeAll().collect { items ->
                onDownloadsChanged(items)
            }
        }
    }

    fun bindContainer(viewGroup: ViewGroup) {
        container = viewGroup
        val view = getOrCreateWebView()
        attachToContainer(view)
    }

    fun unbindContainer(viewGroup: ViewGroup) {
        if (container === viewGroup) {
            container = null
        }
        val view = webView
        if (view != null && view.parent === viewGroup) {
            viewGroup.removeView(view)
        }
    }

    fun refresh() {
        val state = _uiState.value
        if (state.error != null) {
            retry()
            return
        }
        if (state.isRefreshing) {
            return
        }
        val view = webView
        if (view == null) {
            return
        }
        _uiState.update { it.copy(isRefreshing = true) }
        if (view.url.isNullOrBlank() || view.url == "about:blank") {
            view.loadUrl(WebsiteConfig.HOME_URL)
        } else {
            view.reload()
        }
    }

    fun retry() {
        val target = retryTarget()
        _uiState.update {
            it.copy(
                isLoading = true,
                progress = 0,
                error = null,
                hasLoadedOnce = false,
                isRefreshing = false,
            )
        }
        val existing = webView
        if (existing == null) {
            val recreated = createWebView()
            webView = recreated
            attachToContainer(recreated)
            recreated.loadUrl(target)
        } else {
            existing.loadUrl(target)
        }
    }

    fun goBack(): Boolean {
        val view = webView ?: return false
        if (!view.canGoBack()) {
            return false
        }
        view.goBack()
        _uiState.update { it.copy(error = null) }
        return true
    }

    /**
     * Explicit user escape hatch to open the current approved page in the system browser.
     * Cookies and login sessions are not transferred between WebView and the browser.
     */
    fun openCurrentPageInBrowser() {
        val target = when (val decision = LinkPolicy.decide(lastUrl, isMainFrame = true)) {
            is LinkDecision.LoadInWebView -> decision.url
            is LinkDecision.OpenExternal -> decision.url
            is LinkDecision.StartNativeDownload,
            is LinkDecision.LaunchSystemIntent,
            is LinkDecision.Block -> null
        }
        if (target == null || !target.startsWith("https://", ignoreCase = true)) {
            emitMessage(R.string.link_unsupported)
            return
        }
        if (launchExternal(target)) {
            emitMessage(R.string.link_browser_session_notice)
        }
    }

    fun onStop() {
        flushCookies()
    }

    fun onResume() {
        webView?.let { view ->
            view.resumeTimers()
            view.onResume()
        }
    }

    fun onPause() {
        webView?.let { view ->
            view.onPause()
            view.pauseTimers()
        }
    }

    /**
     * Routes a document URL (LinkPolicy decision or WebView DownloadListener) to the native
     * download coordinator. Cookies remain owned by the WebView/CookieManager and are read only
     * inside the worker for college-owned hosts.
     */
    fun requestDownload(url: String, hints: DownloadHints = DownloadHints()) {
        val sourcePageUrl = lastUrl.takeIf { it.startsWith("https://", ignoreCase = true) }
        val sourcePageTitle = lastTitle
        viewModelScope.launch {
            val result = runCatching {
                downloadCoordinator.submit(
                    DownloadSubmission(
                        url = url,
                        sourcePageUrl = sourcePageUrl,
                        sourcePageTitle = sourcePageTitle,
                        hints = hints,
                    ),
                )
            }.getOrElse {
                DownloadSubmitResult.Rejected(DownloadErrorCode.UNKNOWN)
            }
            when (result) {
                is DownloadSubmitResult.Started -> emitMessage(UiMessage(R.string.download_started))
                is DownloadSubmitResult.AlreadyDownloading ->
                    emitMessage(UiMessage(R.string.download_already_in_progress))
                is DownloadSubmitResult.AlreadyInLibrary -> emitMessage(
                    UiMessage(R.string.download_already_in_library, listOf(result.fileName)),
                )
                is DownloadSubmitResult.Rejected ->
                    emitMessage(UiMessage(result.code.messageRes()))
            }
        }
    }

    private fun onDownloadsChanged(items: List<DownloadItem>) {
        val active = items
            .filter { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
            .sortedBy { it.createdAt }
        _uiState.update { it.copy(activeDownloads = active) }

        val terminal = items.filter {
            it.status == DownloadStatus.COMPLETED ||
                it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.CANCELLED
        }
        val seen = terminalIdsSeen
        if (seen == null) {
            terminalIdsSeen = terminal.map { it.id }.toSet()
            return
        }
        val newlyFinished = terminal.filter { it.id !in seen }
        if (newlyFinished.isEmpty()) return
        terminalIdsSeen = seen + newlyFinished.map { it.id }
        newlyFinished.sortedBy { it.updatedAt }.forEach { item ->
            when (item.status) {
                DownloadStatus.COMPLETED -> emitMessage(
                    UiMessage(
                        R.string.download_complete,
                        listOf(item.fileName ?: app.getString(R.string.download_document_fallback)),
                    ),
                )
                DownloadStatus.FAILED -> emitMessage(
                    UiMessage((item.errorCode ?: DownloadErrorCode.UNKNOWN).messageRes()),
                )
                DownloadStatus.CANCELLED -> emitMessage(UiMessage(R.string.download_cancelled))
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> Unit
            }
        }
    }

    override fun onCleared() {
        flushCookies()
        container = null
        webView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        webView = null
        super.onCleared()
    }

    private fun getOrCreateWebView(): WebView {
        webView?.let { return it }
        val view = createWebView()
        webView = view
        _uiState.update { it.copy(isLoading = true, progress = 0, error = null) }
        view.loadUrl(WebsiteConfig.HOME_URL)
        return view
    }

    private fun attachToContainer(view: WebView) {
        val parent = container ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        if (view.parent == null) {
            parent.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    private fun retryTarget(): String {
        val failedUrl = _uiState.value.error?.failedUrl
        if (!failedUrl.isNullOrBlank() && !failedUrl.startsWith("about:", ignoreCase = true)) {
            return failedUrl
        }
        return lastUrl.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: WebsiteConfig.HOME_URL
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun createWebView(): WebView {
        val view = WebView(app)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            setSafeBrowsingEnabled(true)
        }
        view.webViewClient = SoetWebViewClient()
        view.webChromeClient = SoetWebChromeClient()
        view.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            requestDownload(
                url = url,
                hints = DownloadHints(
                    contentDisposition = contentDisposition,
                    mimeType = mimetype,
                    contentLength = contentLength.takeIf { it >= 0L },
                    userAgent = userAgent,
                ),
            )
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        return view
    }

    private fun flushCookies() {
        CookieManager.getInstance().flush()
    }

    private fun showError(kind: WebsiteErrorKind, failedUrl: String?) {
        _uiState.update {
            it.copy(
                isLoading = false,
                isRefreshing = false,
                progress = 0,
                error = WebsiteError(kind = kind, failedUrl = failedUrl),
            )
        }
    }

    private fun emitMessage(@StringRes messageRes: Int) {
        _messages.tryEmit(UiMessage(messageRes))
    }

    private fun emitMessage(message: UiMessage) {
        _messages.tryEmit(message)
    }

    private fun launchExternal(url: String): Boolean {
        val parsed = url.toUri()
        if (!"https".equals(parsed.scheme, ignoreCase = true) || parsed.host.isNullOrBlank()) {
            emitMessage(R.string.link_unsupported)
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startExternalIntent(intent)
    }

    private fun launchSystemIntent(uri: String): Boolean {
        val parsed = uri.toUri()
        val action = when (parsed.scheme?.lowercase(Locale.ROOT)) {
            "tel" -> Intent.ACTION_DIAL
            "mailto", "sms" -> Intent.ACTION_SENDTO
            else -> return false
        }
        val intent = Intent(action, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startExternalIntent(intent)
    }

    private fun startExternalIntent(intent: Intent): Boolean {
        return try {
            if (intent.resolveActivity(app.packageManager) == null) {
                emitMessage(R.string.link_open_failed)
                false
            } else {
                app.startActivity(intent)
                true
            }
        } catch (_: ActivityNotFoundException) {
            emitMessage(R.string.link_open_failed)
            false
        } catch (_: SecurityException) {
            emitMessage(R.string.link_open_failed)
            false
        }
    }

    private inner class SoetWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?,
        ): Boolean {
            if (request == null) {
                return true
            }
            val rawUrl = request.url.toString()
            return when (val decision = LinkPolicy.decide(rawUrl, request.isForMainFrame)) {
                is LinkDecision.LoadInWebView -> {
                    if (decision.url != rawUrl && request.isForMainFrame) {
                        view?.loadUrl(decision.url)
                        true
                    } else {
                        false
                    }
                }
                is LinkDecision.StartNativeDownload -> {
                    requestDownload(decision.url)
                    true
                }
                is LinkDecision.OpenExternal -> {
                    launchExternal(decision.url)
                    true
                }
                is LinkDecision.LaunchSystemIntent -> {
                    launchSystemIntent(decision.uri)
                    true
                }
                is LinkDecision.Block -> {
                    if (request.isForMainFrame) {
                        val messageRes = when (decision.reason) {
                            BlockReason.INSECURE_SCHEME -> R.string.link_insecure_blocked
                            BlockReason.MALFORMED_URL,
                            BlockReason.UNSUPPORTED_SCHEME,
                            BlockReason.UNSAFE_URL,
                            BlockReason.UNSAFE_INTENT -> R.string.link_unsupported
                        }
                        emitMessage(messageRes)
                    }
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (url.isNullOrBlank() || url == "about:blank") {
                return
            }
            lastUrl = url
            _uiState.update { state ->
                state.copy(
                    isLoading = true,
                    progress = 0,
                    error = null,
                )
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (url.isNullOrBlank() || url == "about:blank") {
                return
            }
            lastUrl = url
            flushCookies()
            _uiState.update { state ->
                val hasError = state.error != null
                state.copy(
                    isLoading = false,
                    isRefreshing = false,
                    progress = 100,
                    hasLoadedOnce = state.hasLoadedOnce || !hasError,
                )
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            super.onReceivedError(view, request, error)
            if (request == null || error == null || !request.isForMainFrame) {
                return
            }
            val kind = when (error.errorCode) {
                WebViewClient.ERROR_HOST_LOOKUP,
                WebViewClient.ERROR_CONNECT,
                WebViewClient.ERROR_IO -> WebsiteErrorKind.NO_CONNECTION
                WebViewClient.ERROR_TIMEOUT -> WebsiteErrorKind.TIMEOUT
                WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> WebsiteErrorKind.SSL
                else -> WebsiteErrorKind.GENERIC
            }
            showError(kind, request.url.toString())
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?,
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            if (request == null || errorResponse == null || !request.isForMainFrame) {
                return
            }
            if (errorResponse.statusCode >= 500) {
                showError(WebsiteErrorKind.SERVER, request.url.toString())
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?,
        ) {
            handler?.cancel()
            showError(WebsiteErrorKind.SSL, error?.url ?: view?.url ?: lastUrl)
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?,
        ): Boolean {
            if (view != null && webView === view) {
                flushCookies()
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                webView = null
                showError(WebsiteErrorKind.RENDERER, lastUrl)
            }
            return true
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            if (url.isNullOrBlank() || url == "about:blank") {
                return
            }
            lastUrl = url
        }
    }

    private inner class SoetWebChromeClient : WebChromeClient() {

        override fun onReceivedTitle(view: WebView?, title: String?) {
            super.onReceivedTitle(view, title)
            lastTitle = title?.trim()?.takeIf { it.isNotEmpty() && it != view?.url }
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            _uiState.update { state ->
                if (state.error != null) {
                    state
                } else {
                    state.copy(
                        progress = newProgress.coerceIn(0, 100),
                        isLoading = newProgress < 100,
                    )
                }
            }
        }
    }
}
