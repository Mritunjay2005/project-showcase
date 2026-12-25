package `in`.ac.soet.connect.website

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import `in`.ac.soet.connect.downloads.DownloadResolver

/**
 * Result of deciding how a navigation request from the website should be handled.
 */
sealed interface LinkDecision {
    data class LoadInWebView(val url: String) : LinkDecision
    data class StartNativeDownload(val url: String) : LinkDecision
    data class OpenExternal(val url: String) : LinkDecision
    data class LaunchSystemIntent(val uri: String) : LinkDecision
    data class Block(val reason: BlockReason) : LinkDecision
}

enum class BlockReason {
    MALFORMED_URL,
    INSECURE_SCHEME,
    UNSUPPORTED_SCHEME,
    UNSAFE_URL,
    UNSAFE_INTENT,
}

/**
 * Classification of hosts referenced by the college website (Phase 2 inspection).
 */
enum class ApprovedDomainCategory {
    /** Canonical college pages that are always loaded inside the app WebView. */
    COLLEGE,

    /** College JSON backend; direct top-level navigation goes to the external browser. */
    COLLEGE_API,

    /** Approved external services that work well and safely inside the app WebView. */
    APPROVED_IN_APP,

    /** Approved external services that need the system browser or a native app. */
    APPROVED_EXTERNAL,

    /** Any other HTTPS host; opened in the external browser, never in the app WebView. */
    UNKNOWN_EXTERNAL,
}

/**
 * Explicit domain registry derived from the live website inspection.
 *
 * Host matching is exact after case and trailing-dot normalization. Unknown hosts are never
 * allowed to load inside the app WebView.
 */
object ApprovedDomains {

    private val collegeHosts = setOf(
        "soet.ac.in",
        "www.soet.ac.in",
    )

    private val collegeApiHosts = setOf(
        "api.soet.ac.in",
    )

    private val approvedInAppHosts = setOf(
        "vikramuniv.ac.in",
        "www.vikramuniv.ac.in",
        "btechresults.vikramuniv.ac.in",
        // Google Identity Services / OAuth attempt must stay in the WebView so the website's
        // own login flow can complete if Google permits this WebView.
        "accounts.google.com",
    )

    private val approvedExternalHosts = setOf(
        // Parent university / results services that are not part of api.soet.ac.in
        "vikram.mponline.gov.in",
        "dte.mponline.gov.in",
        "mponline.gov.in",
        // Google Drive/document links (PDF/Drive viewer is not supported by WebView)
        "drive.google.com",
        "drive.usercontent.google.com",
        "docs.google.com",
        // Maps, WhatsApp, AICTE and social links
        "maps.google.com",
        "www.google.com",
        "google.com",
        "wa.me",
        "api.whatsapp.com",
        "www.aicte.gov.in",
        "aicte.gov.in",
        "portal.aicte.gov.in",
        "betaportal.aicte.gov.in",
        "instagram.com",
        "www.instagram.com",
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "facebook.com",
        "www.facebook.com",
        "x.com",
        "www.x.com",
        "twitter.com",
        "www.twitter.com",
        "linkedin.com",
        "www.linkedin.com",
        "codedcode.tech",
        "www.codedcode.tech",
    )

    // HTTP is upgraded to HTTPS only for the college's own hosts.
    internal val collegeUpgradeHosts: Set<String> = collegeHosts + collegeApiHosts
    internal val collegeInAppHosts: Set<String> = collegeHosts

    fun normalizeHost(host: String): String = host.lowercase(Locale.ROOT).trimEnd('.')

    fun classify(host: String): ApprovedDomainCategory {
        val normalized = normalizeHost(host)
        return when {
            normalized in collegeHosts -> ApprovedDomainCategory.COLLEGE
            normalized in collegeApiHosts -> ApprovedDomainCategory.COLLEGE_API
            normalized in approvedInAppHosts -> ApprovedDomainCategory.APPROVED_IN_APP
            normalized in approvedExternalHosts -> ApprovedDomainCategory.APPROVED_EXTERNAL
            else -> ApprovedDomainCategory.UNKNOWN_EXTERNAL
        }
    }
}

/**
 * Pure navigation policy for the website WebView.
 *
 * - Document and Google Drive file links start a native download instead of loading in WebView.
 * - College pages and approved in-app services stay inside the WebView over HTTPS.
 * - Approved external services (and unknown HTTPS hosts) open in the system browser.
 * - System intents are limited to validated tel/mailto/sms URIs.
 * - Insecure, malformed, credential-bearing and unsupported URLs are blocked.
 * - Subframes may only load HTTPS inside the WebView and never launch external apps or downloads.
 */
object LinkPolicy {

    private const val MAX_URL_LENGTH = 8192
    private const val MAX_INTENT_PAYLOAD_LENGTH = 4096

    private val systemIntentSchemes = setOf("tel", "mailto", "sms")
    private val phoneRegex = Regex("^\\+?[0-9()\\- .]{3,}$")
    private val smsRegex = Regex("^\\+?[0-9*#(),.\\- ]{3,}$")
    private val emailRegex = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun decide(url: String, isMainFrame: Boolean): LinkDecision {
        val raw = url.trim()
        if (
            raw.isEmpty() ||
            raw.length > MAX_URL_LENGTH ||
            raw.any { it.isISOControl() }
        ) {
            return LinkDecision.Block(BlockReason.MALFORMED_URL)
        }
        if (raw.equals("about:blank", ignoreCase = true)) {
            return LinkDecision.LoadInWebView(raw)
        }

        val uri = try {
            URI(raw)
        } catch (_: URISyntaxException) {
            return LinkDecision.Block(BlockReason.MALFORMED_URL)
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
            ?: return LinkDecision.Block(BlockReason.MALFORMED_URL)

        if (scheme in systemIntentSchemes) {
            if (!isMainFrame) {
                return LinkDecision.Block(BlockReason.UNSUPPORTED_SCHEME)
            }
            if (!isSafeSystemIntent(scheme, raw, uri)) {
                return LinkDecision.Block(BlockReason.UNSAFE_INTENT)
            }
            return LinkDecision.LaunchSystemIntent(raw)
        }

        // Only HTTP(S) pages are navigable; javascript/file/content/intent/data/blob and
        // unknown custom schemes are all rejected here.
        if (scheme != "http" && scheme != "https") {
            return LinkDecision.Block(BlockReason.UNSUPPORTED_SCHEME)
        }

        // Embedded credentials and lookalike userinfo hosts are not allowed.
        if (uri.rawUserInfo != null) {
            return LinkDecision.Block(BlockReason.UNSAFE_URL)
        }
        if (uri.port != -1 && uri.port !in 1..65535) {
            return LinkDecision.Block(BlockReason.MALFORMED_URL)
        }

        val rawHost = uri.host ?: return LinkDecision.Block(BlockReason.MALFORMED_URL)
        val host = ApprovedDomains.normalizeHost(rawHost)
        if (!isValidHost(host)) {
            return LinkDecision.Block(BlockReason.MALFORMED_URL)
        }

        if (!isMainFrame) {
            return if (scheme == "https") {
                LinkDecision.LoadInWebView(raw)
            } else {
                LinkDecision.Block(BlockReason.INSECURE_SCHEME)
            }
        }

        val targetUrl = if (scheme == "http") {
            if (host !in ApprovedDomains.collegeUpgradeHosts) {
                return LinkDecision.Block(BlockReason.INSECURE_SCHEME)
            }
            val remainder = raw.substringAfter("://", missingDelimiterValue = "")
            if (remainder.isEmpty()) {
                return LinkDecision.Block(BlockReason.MALFORMED_URL)
            }
            "https://$remainder"
        } else {
            raw
        }

        if (DownloadResolver.looksLikeDownload(targetUrl)) {
            return LinkDecision.StartNativeDownload(targetUrl)
        }

        return if (scheme == "http") {
            if (host in ApprovedDomains.collegeInAppHosts) {
                LinkDecision.LoadInWebView(targetUrl)
            } else {
                LinkDecision.OpenExternal(targetUrl)
            }
        } else {
            when (ApprovedDomains.classify(host)) {
                ApprovedDomainCategory.COLLEGE,
                ApprovedDomainCategory.APPROVED_IN_APP -> LinkDecision.LoadInWebView(raw)
                ApprovedDomainCategory.COLLEGE_API,
                ApprovedDomainCategory.APPROVED_EXTERNAL,
                ApprovedDomainCategory.UNKNOWN_EXTERNAL -> LinkDecision.OpenExternal(raw)
            }
        }
    }

    private fun isValidHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) {
            return false
        }
        return host.split('.').all { label ->
            label.isNotEmpty() &&
                label.length <= 63 &&
                label.first() != '-' &&
                label.last() != '-' &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        }
    }

    private fun isSafeSystemIntent(scheme: String, raw: String, uri: URI): Boolean {
        if (raw.contains("%0d", ignoreCase = true) || raw.contains("%0a", ignoreCase = true)) {
            return false
        }
        val payload = uri.schemeSpecificPart
            ?.takeIf { it.length <= MAX_INTENT_PAYLOAD_LENGTH }
            ?.takeIf { it.isNotBlank() }
            ?: return false
        val target = payload.substringBefore('?')
        if (target.isBlank()) {
            return false
        }
        return when (scheme) {
            "tel" -> phoneRegex.matches(target) && target.any { it.isDigit() }
            "sms" -> smsRegex.matches(target) && target.any { it.isDigit() }
            "mailto" -> {
                val recipients = target.split(',')
                recipients.isNotEmpty() && recipients.all { emailRegex.matches(it.trim()) }
            }
            else -> false
        }
    }
}
