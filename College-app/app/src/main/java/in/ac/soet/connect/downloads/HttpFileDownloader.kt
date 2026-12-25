package `in`.ac.soet.connect.downloads

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import `in`.ac.soet.connect.website.ApprovedDomains

/** Raised when a redirect or response would leave HTTPS. */
class InsecureRedirectException : IOException("Insecure download redirect blocked")

/**
 * Streams an HTTPS document response into a private staging file.
 *
 * Security properties: no Authorization header is ever constructed; WebView cookies are sent
 * only to college-owned hosts and are stripped on host changes; every redirect must remain HTTPS;
 * response bytes are size-checked, written to staging and hashed while streaming.
 */
class HttpFileDownloader(
    private val client: OkHttpClient = defaultClient(),
) {

    suspend fun download(
        request: ResolvedDownloadRequest,
        hints: DownloadHints,
        destination: File,
        sourcePageUrl: String?,
        cookieProvider: suspend (String) -> String?,
        fallbackUserAgent: String,
        availableBytes: () -> Long,
        onHeaders: suspend (provisionalFileName: String?, mimeType: String?, totalBytes: Long?) -> Unit,
        onProgress: suspend (bytesWritten: Long, totalBytes: Long?) -> Unit,
    ): StreamedDownload = withContext(Dispatchers.IO) {
        val initialHost = DownloadHeadersPolicy.hostOf(request.requestUrl)
        val siteCookie = if (DownloadHeadersPolicy.isSiteHost(initialHost)) {
            sanitizeHeaderValue(cookieProvider(request.requestUrl))
        } else {
            ""
        }
        var requestUrl = request.requestUrl
        var interstitialAttempt = 0

        while (true) {
            val httpRequest = buildRequest(
                url = requestUrl,
                hints = hints,
                siteCookie = siteCookie,
                sourcePageUrl = sourcePageUrl,
                fallbackUserAgent = fallbackUserAgent,
                originalHost = initialHost,
            )
            val call = client.newCall(httpRequest)
            // A child coroutine is cancelled as soon as this coroutine starts cancelling, even
            // while the IO thread is blocked in a socket read; cancelling the call closes the
            // socket and unblocks that read.
            val cancellationWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            try {
                val response = try {
                    call.execute()
                } catch (error: IOException) {
                    ensureActive()
                    throw mapIOException(error)
                }
                try {
                    val statusCode = response.code
                    if (statusCode != 200) {
                        throw DownloadHttpStatusPolicy.errorFor(statusCode)
                    }
                    val responseUrl = response.request.url.toString()
                    if (!response.request.url.isHttps) {
                        throw DownloadException(DownloadErrorCode.INSECURE_REDIRECT)
                    }

                    val responseMime = MimeTypes.normalize(response.header("Content-Type"))
                    val contentDisposition = response.header("Content-Disposition")

                    // Drive sometimes answers with a virus-scan confirmation form. Resolve its
                    // action + hidden inputs once; never save that HTML as the document.
                    if (request.isDrive && MimeTypes.isHtmlMime(responseMime)) {
                        if (interstitialAttempt >= 1) {
                            throw DownloadException(DownloadErrorCode.DRIVE_INTERSTITIAL)
                        }
                        val html = try {
                            readBoundedHtml(response, DriveInterstitialHandler.MAX_INTERSTITIAL_HTML_CHARS)
                        } catch (error: IOException) {
                            ensureActive()
                            throw mapIOException(error)
                        }
                        val nextUrl = DriveInterstitialHandler.parseConfirmUrl(html, responseUrl)
                            ?: request.driveFileId?.let(DriveResolver::fallbackDownloadUrl)
                            ?: throw DownloadException(DownloadErrorCode.DRIVE_INTERSTITIAL)
                        if (!isAllowedDriveInterstitialTarget(nextUrl)) {
                            throw DownloadException(DownloadErrorCode.DRIVE_INTERSTITIAL)
                        }
                        requestUrl = nextUrl
                        interstitialAttempt++
                        continue
                    }

                    if (MimeTypes.isHtmlMime(responseMime)) {
                        throw DownloadException(DownloadErrorCode.UNEXPECTED_HTML)
                    }
                    if (MimeTypes.isBlockedContentMime(responseMime)) {
                        throw DownloadException(DownloadErrorCode.UNEXPECTED_CONTENT)
                    }
                    val effectiveMime = responseMime ?: MimeTypes.normalize(hints.mimeType)
                    if (MimeTypes.isHtmlMime(effectiveMime)) {
                        throw DownloadException(DownloadErrorCode.UNEXPECTED_HTML)
                    }
                    if (MimeTypes.isBlockedContentMime(effectiveMime)) {
                        throw DownloadException(DownloadErrorCode.UNEXPECTED_CONTENT)
                    }

                    val body = response.body
                    val declaredLength = body.contentLength().takeIf { it >= 0L }
                    val totalBytes = DownloadSizePolicy.validateDeclaredLength(declaredLength, availableBytes())
                    val dispositionName = ContentDispositionParser.fileName(contentDisposition)
                        ?: ContentDispositionParser.fileName(hints.contentDisposition)
                    val provisionalName = FileNames.sanitize(dispositionName ?: request.suggestedFileName)
                    onHeaders(provisionalName, effectiveMime, totalBytes)

                    val (written, sha256) = streamBody(
                        response = response,
                        destination = destination,
                        totalBytes = totalBytes,
                        availableBytes = availableBytes,
                        onProgress = onProgress,
                    )
                    DownloadSizePolicy.ensureReserve(availableBytes())
                    return@withContext StreamedDownload(
                        mimeType = effectiveMime,
                        contentDisposition = contentDisposition ?: hints.contentDisposition,
                        provisionalFileName = provisionalName,
                        totalBytes = totalBytes ?: written,
                        bytesWritten = written,
                        sha256 = sha256,
                        finalUrl = responseUrl,
                    )
                } finally {
                    response.close()
                }
            } finally {
                cancellationWatcher.cancel()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    private fun buildRequest(
        url: String,
        hints: DownloadHints,
        siteCookie: String,
        sourcePageUrl: String?,
        fallbackUserAgent: String,
        originalHost: String?,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")

        val userAgent = sanitizeHeaderValue(hints.userAgent)
            .takeIf { it.isNotBlank() }
            ?: sanitizeHeaderValue(fallbackUserAgent).ifBlank { "SOETConnect/1.0" }
        builder.header("User-Agent", userAgent.take(512))

        val targetHost = DownloadHeadersPolicy.hostOf(url)
        if (DownloadHeadersPolicy.isSiteHost(targetHost) && siteCookie.isNotBlank()) {
            builder.header("Cookie", siteCookie)
        }
        DownloadHeadersPolicy.refererFor(url, sourcePageUrl)
            ?.let(::sanitizeHeaderValue)
            ?.takeIf { it.isNotBlank() }
            ?.let { builder.header("Referer", it) }

        if (originalHost != null) {
            builder.tag(OriginalHost::class, OriginalHost(originalHost))
        }
        return builder.build()
    }

    private suspend fun streamBody(
        response: Response,
        destination: File,
        totalBytes: Long?,
        availableBytes: () -> Long,
        onProgress: suspend (Long, Long?) -> Unit,
    ): Pair<Long, String> {
        val body = response.body
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        try {
            body.byteStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = try {
                            input.read(buffer)
                        } catch (error: IOException) {
                            coroutineContext.ensureActive()
                            throw mapIOException(error)
                        }
                        if (read < 0) break
                        if (read == 0) continue
                        val nextWritten = written + read
                        if (nextWritten > MAX_DOCUMENT_BYTES) {
                            throw DownloadException(DownloadErrorCode.TOO_LARGE)
                        }
                        if (totalBytes != null && nextWritten > totalBytes) {
                            throw DownloadException(DownloadErrorCode.UNEXPECTED_CONTENT)
                        }
                        DownloadSizePolicy.ensureCanWriteChunk(availableBytes(), read.toLong())
                        try {
                            output.write(buffer, 0, read)
                        } catch (_: IOException) {
                            throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
                        }
                        digest.update(buffer, 0, read)
                        written = nextWritten
                        onProgress(written, totalBytes)
                    }
                    try {
                        output.flush()
                    } catch (_: IOException) {
                        throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
                    }
                    // Best-effort durability before the atomic move to the document directory.
                    runCatching { output.fd.sync() }
                }
            }
        } catch (error: DownloadException) {
            destination.delete()
            throw error
        } catch (error: IOException) {
            coroutineContext.ensureActive()
            destination.delete()
            throw DownloadException(DownloadErrorCode.STORAGE_ERROR)
        }

        if (written == 0L) {
            destination.delete()
            throw DownloadException(DownloadErrorCode.EMPTY_FILE)
        }
        if (totalBytes != null && written != totalBytes) {
            destination.delete()
            throw DownloadException(DownloadErrorCode.INTERRUPTED, retryable = true)
        }
        val hex = digest.digest().joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
        return written to hex
    }

    private fun readBoundedHtml(response: Response, maxBytes: Int): String {
        val input = response.body.byteStream()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        input.use { stream ->
            while (total < maxBytes) {
                val toRead = minOf(buffer.size, maxBytes - total)
                val read = stream.read(buffer, 0, toRead)
                if (read <= 0) break
                output.write(buffer, 0, read)
                total += read
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun isAllowedDriveInterstitialTarget(url: String): Boolean {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        if (!"https".equals(uri.scheme, ignoreCase = true) || uri.rawUserInfo != null) return false
        val host = uri.host?.let(ApprovedDomains::normalizeHost) ?: return false
        return DriveResolver.isDriveHost(host)
    }

    private fun mapIOException(error: IOException): DownloadException = when (error) {
        is InsecureRedirectException -> DownloadException(DownloadErrorCode.INSECURE_REDIRECT)
        is InterruptedIOException -> DownloadException(DownloadErrorCode.TIMEOUT, retryable = true)
        else -> DownloadException(DownloadErrorCode.NETWORK, retryable = true)
    }

    private fun sanitizeHeaderValue(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return value.replace('\r', ' ').replace('\n', ' ').trim().take(4096)
    }

    private data class OriginalHost(val host: String)

    private class SiteHeaderSanitizingInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url: HttpUrl = request.url
            if (!url.isHttps) {
                throw InsecureRedirectException()
            }
            val originalHost = request.tag(OriginalHost::class)?.host
            val builder = request.newBuilder().removeHeader("Authorization")
            if (DownloadHeadersPolicy.shouldStripSiteHeaders(originalHost, url.toString())) {
                builder.removeHeader("Cookie").removeHeader("Referer")
            }
            return chain.proceed(builder.build())
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .cookieJar(CookieJar.NO_COOKIES)
            .addNetworkInterceptor(SiteHeaderSanitizingInterceptor())
            .build()
    }
}
