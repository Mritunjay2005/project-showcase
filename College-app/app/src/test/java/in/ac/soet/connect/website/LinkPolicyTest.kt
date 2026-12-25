package `in`.ac.soet.connect.website

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPolicyTest {

    @Test
    fun collegeHttpsPagesStayInWebView() {
        val internalUrls = listOf(
            "https://soet.ac.in/",
            "https://www.soet.ac.in/login?next=%2Fstudent-dashboard#top",
            "https://soet.ac.in/register/student",
            "https://www.soet.ac.in/awaiting-approval",
            "https://soet.ac.in/student-dashboard",
            "https://SOET.AC.IN/Sitemap",
            "https://soet.ac.in./about",
        )
        internalUrls.forEach { url ->
            assertEquals(
                "Expected WebView load for $url",
                LinkDecision.LoadInWebView(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
        }
    }

    @Test
    fun collegeHttpPagesAreUpgradedToHttps() {
        assertEquals(
            LinkDecision.LoadInWebView("https://soet.ac.in/login?x=1#section"),
            LinkPolicy.decide("http://soet.ac.in/login?x=1#section", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.LoadInWebView("https://www.soet.ac.in/"),
            LinkPolicy.decide("http://www.soet.ac.in/", isMainFrame = true),
        )
    }

    @Test
    fun collegeApiHttpUpgradesAndOpensExternally() {
        assertEquals(
            LinkDecision.OpenExternal("https://api.soet.ac.in/api/announcements"),
            LinkPolicy.decide("http://api.soet.ac.in/api/announcements", isMainFrame = true),
        )
    }

    @Test
    fun approvedInAppExternalPortalsStayInWebView() {
        val approvedInAppUrls = listOf(
            "https://vikramuniv.ac.in/page/ordinance",
            "https://www.vikramuniv.ac.in/page/syllabus",
            "https://btechresults.vikramuniv.ac.in/public/index.php",
            "https://accounts.google.com/gsi/client",
        )
        approvedInAppUrls.forEach { url ->
            assertEquals(
                "Expected in-app load for approved host $url",
                LinkDecision.LoadInWebView(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
        }
    }

    @Test
    fun approvedExternalServicesOpenInBrowser() {
        val externalUrls = listOf(
            "https://api.soet.ac.in/api/branches",
            "https://vikram.mponline.gov.in/",
            "https://dte.mponline.gov.in/portal/services/onlinecounselling/counshomepage/home.aspx",
            "https://docs.google.com/document/d/1AbCDefGhIjKlMnOpQrStUvWxYz123456/edit",
            "https://maps.google.com/?q=Vikram+University+Ujjain",
            "https://www.google.com/maps?q=Vikram+University+Ujjain",
            "https://wa.me/919999999999",
            "https://api.whatsapp.com/send?phone=919999999999",
            "https://www.aicte.gov.in/",
            "https://www.instagram.com/",
            "https://www.youtube.com/",
            "https://m.youtube.com/",
            "https://www.facebook.com/",
            "https://x.com/",
            "https://www.linkedin.com/",
            "https://www.codedcode.tech/society",
        )
        externalUrls.forEach { url ->
            assertEquals(
                "Expected external browser for $url",
                LinkDecision.OpenExternal(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
        }
    }

    @Test
    fun unknownAndLookalikeHttpsHostsOpenExternallyNeverInWebView() {
        val lookalikes = listOf(
            "https://soet.ac.in.evil.example/",
            "https://evilsoet.ac.in/",
            "https://www-soet.ac.in/",
            "https://api.soet.ac.in.evil.example/",
            "https://vikramuniv.ac.in.evil.example/",
            "https://sub.vikramuniv.ac.in/",
            "https://example.com/",
        )
        lookalikes.forEach { url ->
            assertEquals(
                "Expected external browser for $url",
                LinkDecision.OpenExternal(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
            assertTrue(ApprovedDomains.classify(java.net.URI(url).host) != ApprovedDomainCategory.COLLEGE)
            assertTrue(ApprovedDomains.classify(java.net.URI(url).host) != ApprovedDomainCategory.APPROVED_IN_APP)
        }
    }

    @Test
    fun externalHttpLinksAreBlocked() {
        assertEquals(
            LinkDecision.Block(BlockReason.INSECURE_SCHEME),
            LinkPolicy.decide("http://example.com/", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.INSECURE_SCHEME),
            LinkPolicy.decide("http://vikramuniv.ac.in/page/ordinance", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.INSECURE_SCHEME),
            LinkPolicy.decide("http://drive.google.com/file/d/abc/view", isMainFrame = true),
        )
    }

    @Test
    fun httpsSubframesStayInWebViewAndInsecureSubframesAreBlocked() {
        assertEquals(
            LinkDecision.LoadInWebView("https://accounts.google.com/gsi/client"),
            LinkPolicy.decide("https://accounts.google.com/gsi/client", isMainFrame = false),
        )
        assertEquals(
            LinkDecision.LoadInWebView("https://www.google.com/maps?q=Ujjain"),
            LinkPolicy.decide("https://www.google.com/maps?q=Ujjain", isMainFrame = false),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.INSECURE_SCHEME),
            LinkPolicy.decide("http://soet.ac.in/frame", isMainFrame = false),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.INSECURE_SCHEME),
            LinkPolicy.decide("http://accounts.google.com/gsi/client", isMainFrame = false),
        )
    }

    @Test
    fun validSystemIntentsLaunchWithoutExternalIntentsFromSubframes() {
        assertEquals(
            LinkDecision.LaunchSystemIntent("tel:+919999999999"),
            LinkPolicy.decide("tel:+919999999999", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.LaunchSystemIntent("mailto:info@soet.ac.in"),
            LinkPolicy.decide("mailto:info@soet.ac.in", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.LaunchSystemIntent("mailto:info@soet.ac.in?subject=Admission"),
            LinkPolicy.decide("mailto:info@soet.ac.in?subject=Admission", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.LaunchSystemIntent("sms:+919999999999"),
            LinkPolicy.decide("sms:+919999999999", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.UNSUPPORTED_SCHEME),
            LinkPolicy.decide("mailto:info@soet.ac.in", isMainFrame = false),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.UNSUPPORTED_SCHEME),
            LinkPolicy.decide("tel:+919999999999", isMainFrame = false),
        )
    }

    @Test
    fun unsafeSystemIntentPayloadsAreBlocked() {
        listOf("tel:", "sms:", "mailto:").forEach { url ->
            assertTrue(
                "Expected empty intent URI to be blocked: $url",
                LinkPolicy.decide(url, isMainFrame = true) is LinkDecision.Block,
            )
        }
        val unsafeIntents = listOf(
            "tel:abc",
            "tel:+91;123",
            "sms:not-a-number",
            "mailto:not-an-email",
            "mailto:info@soet",
            "mailto:info@soet.ac.in%0d%0aBcc:attacker@example.com",
            "mailto:info@soet.ac.in%0ABcc:attacker@example.com",
        )
        unsafeIntents.forEach { url ->
            val decision = LinkPolicy.decide(url, isMainFrame = true)
            assertEquals(
                "Expected unsafe intent block for $url",
                LinkDecision.Block(BlockReason.UNSAFE_INTENT),
                decision,
            )
        }
    }

    @Test
    fun dangerousAndUnsupportedSchemesAreBlocked() {
        val blockedUrls = listOf(
            "javascript:alert(1)",
            "JaVaScRiPt:alert(1)",
            "file:///etc/hosts",
            "content://media/external/images/1",
            "intent://scan/#Intent;scheme=zxing;end",
            "data:text/html,<h1>hi</h1>",
            "blob:https://soet.ac.in/1234",
            "ftp://soet.ac.in/file",
            "chrome://settings",
            "market://details?id=example",
            "whatsapp://send?text=hi",
            "soet.ac.in/no-scheme",
            "",
            "   ",
            "https:///missing-host",
        )
        blockedUrls.forEach { url ->
            val decision = LinkPolicy.decide(url, isMainFrame = true)
            assertEquals(
                "Expected unsupported/malformed block for $url",
                BlockReason::class.java,
                (decision as? LinkDecision.Block)?.reason?.javaClass,
            )
        }
    }

    @Test
    fun credentialBearingAndMalformedHostsAreBlocked() {
        val unsafeUrls = listOf(
            "https://soet.ac.in@evil.example/",
            "https://user:pass@soet.ac.in/",
            "https://user@www.soet.ac.in/login",
            "https://soet..ac.in/",
            "https://-soet.ac.in/",
            "https://soet.ac.in:99999/",
            "https://soet.ac.in:0/",
        )
        unsafeUrls.forEach { url ->
            val decision = LinkPolicy.decide(url, isMainFrame = true)
            assertTrue("Expected unsafe/malformed block for $url, got $decision", decision is LinkDecision.Block)
        }
        assertEquals(
            LinkDecision.Block(BlockReason.UNSAFE_URL),
            LinkPolicy.decide("https://soet.ac.in@evil.example/", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.MALFORMED_URL),
            LinkPolicy.decide("https://soet.ac.in:99999/", isMainFrame = true),
        )
        assertEquals(
            LinkDecision.Block(BlockReason.MALFORMED_URL),
            LinkPolicy.decide("https://" + "a".repeat(9000) + ".example/", isMainFrame = true),
        )
    }

    @Test
    fun aboutBlankIsAllowed() {
        assertEquals(
            LinkDecision.LoadInWebView("about:blank"),
            LinkPolicy.decide("about:blank", isMainFrame = true),
        )
    }

    @Test
    fun googleDriveFileLinksStartNativeDownloadInsteadOfOpeningBrowser() {
        val id = "1AbCDefGhIjKlMnOpQrStUvWxYz123456"
        val driveUrls = listOf(
            "https://drive.google.com/file/d/$id/view?usp=drive_link",
            "https://drive.google.com/file/d/$id/edit",
            "https://drive.google.com/open?id=$id",
            "https://drive.google.com/uc?export=download&id=$id",
            "https://docs.google.com/uc?export=download&id=$id",
            "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t",
        )
        driveUrls.forEach { url ->
            assertEquals(
                "Expected native download for $url",
                LinkDecision.StartNativeDownload(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
        }
    }

    @Test
    fun directDocumentLinksStartNativeDownload() {
        val documentUrls = listOf(
            "https://soet.ac.in/uploads/notice.pdf",
            "https://www.soet.ac.in/files/Syllabus.PDF?download=1#page=2",
            "https://api.soet.ac.in/uploads/resume.docx",
            "https://api.soet.ac.in/uploads/sheet.xlsx",
            "https://api.soet.ac.in/uploads/deck.pptx",
            "https://example.edu/docs/archive.zip",
            "https://soet.ac.in/images/notice.png",
            "https://soet.ac.in/images/photo.jpeg",
        )
        documentUrls.forEach { url ->
            assertEquals(
                "Expected native download for $url",
                LinkDecision.StartNativeDownload(url),
                LinkPolicy.decide(url, isMainFrame = true),
            )
        }
        assertEquals(
            LinkDecision.StartNativeDownload("https://soet.ac.in/uploads/notice.pdf"),
            LinkPolicy.decide("http://soet.ac.in/uploads/notice.pdf", isMainFrame = true),
        )
    }

    @Test
    fun documentLikeSubframeUrlsStayInWebView() {
        val pdfUrl = "https://soet.ac.in/uploads/notice.pdf"
        assertEquals(
            LinkDecision.LoadInWebView(pdfUrl),
            LinkPolicy.decide(pdfUrl, isMainFrame = false),
        )
        val driveUrl = "https://drive.google.com/file/d/1AbCDefGhIjKlMnOpQrStUvWxYz123456/view"
        assertEquals(
            LinkDecision.LoadInWebView(driveUrl),
            LinkPolicy.decide(driveUrl, isMainFrame = false),
        )
    }
}
