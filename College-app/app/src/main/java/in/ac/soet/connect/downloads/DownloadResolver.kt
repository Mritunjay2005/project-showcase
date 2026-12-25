package `in`.ac.soet.connect.downloads

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import `in`.ac.soet.connect.website.ApprovedDomains

/** Resolves a user-clicked/WebView download URL into a validated native fetch request. */
object DownloadResolver {

    const val API_BASE = "https://api.soet.ac.in/"
    private const val MAX_URL_LENGTH = 8192

    fun resolve(inputUrl: String): ResolvedDownloadRequest {
        val raw = toAbsoluteUrl(inputUrl) ?: throw DownloadException(DownloadErrorCode.INVALID_URL)
        if (raw.isEmpty() || raw.length > MAX_URL_LENGTH || raw.any { it.isISOControl() }) {
            throw DownloadException(DownloadErrorCode.INVALID_URL)
        }
        val uri = parseUri(raw) ?: throw DownloadException(DownloadErrorCode.INVALID_URL)
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
            ?: throw DownloadException(DownloadErrorCode.INVALID_URL)
        if (scheme != "http" && scheme != "https") {
            throw DownloadException(DownloadErrorCode.UNSUPPORTED_SCHEME)
        }
        if (uri.rawUserInfo != null) throw DownloadException(DownloadErrorCode.INVALID_URL)
        if (uri.port != -1 && uri.port !in 1..65535) {
            throw DownloadException(DownloadErrorCode.INVALID_URL)
        }
        val host = uri.host?.let(ApprovedDomains::normalizeHost)
            ?: throw DownloadException(DownloadErrorCode.INVALID_URL)
        if (!isValidHost(host)) throw DownloadException(DownloadErrorCode.INVALID_URL)

        val httpsUri: URI = if (scheme == "http") {
            if (!DownloadHeadersPolicy.isSiteHost(host)) {
                throw DownloadException(DownloadErrorCode.UNSUPPORTED_SCHEME)
            }
            val remainder = raw.substringAfter("://", missingDelimiterValue = "")
            if (remainder.isEmpty()) throw DownloadException(DownloadErrorCode.INVALID_URL)
            parseUri("https://$remainder") ?: throw DownloadException(DownloadErrorCode.INVALID_URL)
        } else {
            uri
        }
        val cleanSourceUrl = stripFragment(httpsUri.toString())

        val driveId = DriveResolver.driveFileId(httpsUri, host)
        if (driveId != null) {
            return ResolvedDownloadRequest(
                sourceUrl = cleanSourceUrl,
                requestUrl = DriveResolver.directDownloadUrl(driveId),
                canonicalKey = DriveResolver.canonicalKey(driveId),
                driveFileId = driveId,
                suggestedFileName = "drive-$driveId",
                expectedMime = null,
                isDrive = true,
                requiresSiteCookies = false,
            )
        }

        val urlName = fileNameFromUrl(cleanSourceUrl)
        val extension = urlName?.let(FileNames::extensionOf).orEmpty()
        return ResolvedDownloadRequest(
            sourceUrl = cleanSourceUrl,
            requestUrl = cleanSourceUrl,
            canonicalKey = canonicalDirectKey(httpsUri),
            driveFileId = null,
            suggestedFileName = urlName,
            expectedMime = MimeTypes.mimeForExtension(extension),
            isDrive = false,
            requiresSiteCookies = DownloadHeadersPolicy.isSiteHost(host),
        )
    }

    /** Fast pure predicate used by the WebView navigation policy. */
    fun looksLikeDownload(url: String): Boolean {
        val raw = url.trim()
        if (raw.isEmpty() || raw.length > MAX_URL_LENGTH || raw.any { it.isISOControl() }) return false
        val uri = parseUri(raw) ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1 && uri.port !in 1..65535) return false
        val host = uri.host?.let(ApprovedDomains::normalizeHost) ?: return false
        if (!isValidHost(host)) return false
        if (DriveResolver.driveFileId(uri, host) != null) return true
        val name = fileNameFromUrl(raw) ?: return false
        return FileNames.extensionOf(name) in MimeTypes.allowedExtensions
    }

    fun fileNameFromUrl(url: String): String? {
        val uri = parseUri(url) ?: return null
        val path = uri.rawPath ?: return null
        val segment = path.substringAfterLast('/')
        if (segment.isBlank()) return null
        return try {
            URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8.name())
        } catch (_: Exception) {
            segment
        }
    }

    private fun canonicalDirectKey(uri: URI): String {
        val host = ApprovedDomains.normalizeHost(uri.host ?: "")
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        return "https://$host$port$path$query"
    }

    private fun stripFragment(url: String): String = url.substringBefore('#')

    private fun toAbsoluteUrl(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("//")) return "https:$raw"
        if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(raw)) return raw
        // The website resolves relative attachments against its API host.
        val base = API_BASE.trimEnd('/')
        return if (raw.startsWith('/')) "$base$raw" else "$base/$raw"
    }

    private fun parseUri(value: String): URI? = try {
        URI(value)
    } catch (_: URISyntaxException) {
        null
    }

    private fun isValidHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        return host.split('.').all { label ->
            label.isNotEmpty() &&
                label.length <= 63 &&
                label.first() != '-' &&
                label.last() != '-' &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        }
    }
}

/** Google Drive public file-link resolution (verified against live site links in Phase 2). */
object DriveResolver {

    private val idRegex = Regex("^[A-Za-z0-9_-]{10,200}$")
    private val filePathRegex = Regex("^/file/(?:u/\\d+/)?d/([A-Za-z0-9_-]+)(?:/.*)?$")
    private val driveHosts = setOf("drive.google.com", "drive.usercontent.google.com", "docs.google.com")

    fun canonicalKey(fileId: String): String = "drive:$fileId"

    fun directDownloadUrl(fileId: String): String =
        "https://drive.usercontent.google.com/download?id=${encode(fileId)}&export=download&confirm=t"

    fun fallbackDownloadUrl(fileId: String): String =
        "https://drive.google.com/uc?export=download&confirm=t&id=${encode(fileId)}"

    fun isDriveHost(host: String?): Boolean =
        host?.let { ApprovedDomains.normalizeHost(it) } in driveHosts

    fun driveFileId(url: String): String? {
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return null
        }
        if (!"https".equals(uri.scheme, ignoreCase = true) || uri.rawUserInfo != null) return null
        val host = uri.host?.let(ApprovedDomains::normalizeHost) ?: return null
        return driveFileId(uri, host)
    }

    fun driveFileId(uri: URI, normalizedHost: String): String? {
        val host = ApprovedDomains.normalizeHost(normalizedHost)
        if (host !in driveHosts) return null
        val path = uri.rawPath ?: return null
        val fromPath = filePathRegex.matchEntire(path)?.groupValues?.getOrNull(1)
        if (fromPath != null && idRegex.matches(fromPath)) return fromPath
        val fromQuery = queryParameter(uri.rawQuery, "id")
        if (fromQuery != null && idRegex.matches(fromQuery)) {
            val hostAllowsQuery = when (host) {
                "drive.google.com", "docs.google.com", "drive.usercontent.google.com" -> {
                    path == "/open" || path == "/uc" || path == "/download" ||
                        path.startsWith("/uc") || path.startsWith("/download")
                }
                else -> false
            }
            if (hostAllowsQuery) return fromQuery
        }
        return null
    }

    private fun queryParameter(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split('&').firstNotNullOfOrNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) return@firstNotNullOfOrNull null
            val key = part.substring(0, eq)
            if (key != name) return@firstNotNullOfOrNull null
            val value = part.substring(eq + 1)
            try {
                URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
            } catch (_: Exception) {
                value
            }
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

/**
 * Handles Google Drive's large-file virus-scan confirmation form by extracting the form action
 * and hidden fields and turning them into one bounded follow-up GET URL.
 */
object DriveInterstitialHandler {

    const val MAX_INTERSTITIAL_HTML_CHARS = 512 * 1024

    private val formRegex = Regex("(?is)<form\\b([^>]*)>(.*?)</form>")
    private val inputRegex = Regex("(?is)<input\\b([^>]*)>")
    private val attrRegex = Regex("(?is)([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")

    fun parseConfirmUrl(html: String, baseUrl: String): String? {
        if (html.length > MAX_INTERSTITIAL_HTML_CHARS) return null
        val base = try {
            URI(baseUrl)
        } catch (_: Exception) {
            return null
        }
        for (form in formRegex.findAll(html)) {
            val formAttrs = parseAttributes(form.groupValues[1])
            val action = decodeEntities(formAttrs["action"] ?: continue).trim()
            if (action.isEmpty()) continue
            val body = form.groupValues[2]
            val hiddenFields = inputRegex.findAll(body).mapNotNull { match ->
                val attrs = parseAttributes(match.groupValues[1])
                val type = attrs["type"]?.lowercase(Locale.ROOT)
                val name = decodeEntities(attrs["name"] ?: return@mapNotNull null)
                val value = decodeEntities(attrs["value"] ?: "")
                if (type == "hidden" && name.isNotBlank()) name to value else null
            }.toList()
            if (hiddenFields.isEmpty()) continue
            val resolved = try {
                base.resolve(action)
            } catch (_: Exception) {
                continue
            }
            val host = resolved.host?.let(ApprovedDomains::normalizeHost) ?: continue
            if (!"https".equals(resolved.scheme, ignoreCase = true) || !DriveResolver.isDriveHost(host)) {
                continue
            }
            val queryParams = hiddenFields.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, Charsets.UTF_8.name())}=${URLEncoder.encode(value, Charsets.UTF_8.name())}"
            }
            val baseString = resolved.toString().substringBefore('#')
            val separator = if (baseString.contains('?')) "&" else "?"
            return "$baseString$separator$queryParams"
        }
        return null
    }

    private fun parseAttributes(tagAttributes: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (match in attrRegex.findAll(tagAttributes)) {
            val name = match.groupValues[1].lowercase(Locale.ROOT)
            val value = match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }
            if (name !in result) result[name] = value
        }
        return result
    }

    private fun decodeEntities(value: String): String = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

/**
 * Cookie/Referer policy for native downloads: only college-owned hosts receive the WebView
 * session cookies or a Referer; Google Drive and other hosts never do. No Authorization header is
 * ever constructed.
 */
object DownloadHeadersPolicy {

    private val siteCookieHosts = setOf("soet.ac.in", "www.soet.ac.in", "api.soet.ac.in")

    fun isSiteHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        return ApprovedDomains.normalizeHost(host) in siteCookieHosts
    }

    fun cookieFor(url: String, cookieLookup: (String) -> String?): String? {
        val host = hostOf(url) ?: return null
        if (!isSiteHost(host)) return null
        return cookieLookup(url)?.takeIf { it.isNotBlank() }
    }

    fun refererFor(targetUrl: String, sourcePageUrl: String?): String? {
        val targetHost = hostOf(targetUrl) ?: return null
        if (!isSiteHost(targetHost)) return null
        val source = sourcePageUrl?.trim()?.substringBefore('#')
        if (source.isNullOrBlank() || !source.startsWith("https://", ignoreCase = true)) return null
        val sourceHost = hostOf(source) ?: return null
        if (!isSiteHost(sourceHost)) return null
        return source
    }

    /**
     * Site-only headers must be dropped when a redirect changes host, even between two
     * college-owned hosts, because a Cookie header fetched for one host is not valid for another.
     */
    fun shouldStripSiteHeaders(originalHost: String?, targetUrl: String): Boolean {
        if (!targetUrl.startsWith("https://", ignoreCase = true)) return true
        val targetHost = hostOf(targetUrl) ?: return true
        if (!isSiteHost(targetHost)) return true
        val original = originalHost?.takeIf { it.isNotBlank() }
            ?.let(ApprovedDomains::normalizeHost)
            ?: return true
        return original != targetHost
    }

    fun hostOf(url: String): String? = try {
        URI(url).host?.let(ApprovedDomains::normalizeHost)
    } catch (_: Exception) {
        null
    }
}
