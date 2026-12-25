package `in`.ac.soet.connect.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class DownloadResolverTest {

    private val driveId = "1AbCDefGhIjKlMnOpQrStUvWxYz123456"

    @Test
    fun relativeUrlsResolveAgainstApiHostAndKeepQuery() {
        val resolved = DownloadResolver.resolve("uploads/2026/notice%20final.pdf?token=abc")
        assertEquals("https://api.soet.ac.in/uploads/2026/notice%20final.pdf?token=abc", resolved.sourceUrl)
        assertEquals(resolved.sourceUrl, resolved.requestUrl)
        assertEquals("https://api.soet.ac.in/uploads/2026/notice%20final.pdf?token=abc", resolved.canonicalKey)
        assertEquals("notice final.pdf", resolved.suggestedFileName)
        assertEquals("application/pdf", resolved.expectedMime)
        assertTrue(resolved.requiresSiteCookies)
        assertFalse(resolved.isDrive)
    }

    @Test
    fun rootRelativeUrlsResolveAgainstApiHost() {
        val resolved = DownloadResolver.resolve("/uploads/notice.docx")
        assertEquals("https://api.soet.ac.in/uploads/notice.docx", resolved.requestUrl)
        assertEquals("notice.docx", resolved.suggestedFileName)
    }

    @Test
    fun siteHttpDownloadsUpgradeToHttpsAndFragmentsAreStripped() {
        val resolved = DownloadResolver.resolve("http://soet.ac.in/uploads/notice.pdf#page=2")
        assertEquals("https://soet.ac.in/uploads/notice.pdf", resolved.sourceUrl)
        assertEquals("https://soet.ac.in/uploads/notice.pdf", resolved.requestUrl)
        assertEquals("https://soet.ac.in/uploads/notice.pdf", resolved.canonicalKey)
    }

    @Test
    fun externalHttpDownloadsAreRejected() {
        val error = assertThrows(DownloadException::class.java) {
            DownloadResolver.resolve("http://example.com/file.pdf")
        }
        assertEquals(DownloadErrorCode.UNSUPPORTED_SCHEME, error.code)
    }

    @Test
    fun driveVariantsResolveToSameCanonicalKeyAndDirectEndpoint() {
        val variants = listOf(
            "https://drive.google.com/file/d/$driveId/view?usp=drive_link",
            "https://drive.google.com/file/d/$driveId/edit",
            "https://drive.google.com/file/u/0/d/$driveId/view",
            "https://drive.google.com/open?id=$driveId",
            "https://drive.google.com/uc?export=download&id=$driveId",
            "https://docs.google.com/uc?export=download&id=$driveId",
            "https://drive.usercontent.google.com/download?id=$driveId&export=download&confirm=t",
        )
        variants.forEach { source ->
            val resolved = DownloadResolver.resolve(source)
            assertTrue("Expected Drive resolution for $source", resolved.isDrive)
            assertEquals("drive:$driveId", resolved.canonicalKey)
            assertEquals(driveId, resolved.driveFileId)
            assertEquals(
                "https://drive.usercontent.google.com/download?id=$driveId&export=download&confirm=t",
                resolved.requestUrl,
            )
            assertFalse(resolved.requiresSiteCookies)
        }
    }

    @Test
    fun driveDocumentsAndShortIdsAreNotTreatedAsDriveFiles() {
        assertNull(DriveResolver.driveFileId("https://docs.google.com/document/d/$driveId/edit"))
        assertNull(DriveResolver.driveFileId("https://drive.google.com/file/d/short/view"))
        assertNull(DriveResolver.driveFileId("https://example.com/file/d/$driveId/view"))
        assertNull(DriveResolver.driveFileId("http://drive.google.com/file/d/$driveId/view"))
        assertNull(DriveResolver.driveFileId("https://user@drive.google.com/file/d/$driveId/view"))
    }

    @Test
    fun invalidAndUnsupportedUrlsAreRejected() {
        val cases = mapOf(
            "javascript:alert(1)" to DownloadErrorCode.UNSUPPORTED_SCHEME,
            "data:application/pdf;base64,JVBERi0=" to DownloadErrorCode.UNSUPPORTED_SCHEME,
            "blob:https://soet.ac.in/1234" to DownloadErrorCode.UNSUPPORTED_SCHEME,
            "ftp://soet.ac.in/file.pdf" to DownloadErrorCode.UNSUPPORTED_SCHEME,
            "https://user:pass@soet.ac.in/file.pdf" to DownloadErrorCode.INVALID_URL,
            "https://soet..ac.in/file.pdf" to DownloadErrorCode.INVALID_URL,
            "https://soet.ac.in:99999/file.pdf" to DownloadErrorCode.INVALID_URL,
            "https://soet.ac.in:0/file.pdf" to DownloadErrorCode.INVALID_URL,
            "https://soet.ac.in/file with space.pdf" to DownloadErrorCode.INVALID_URL,
            "   " to DownloadErrorCode.INVALID_URL,
            "https://soet.ac.in/" + "a".repeat(9000) + ".pdf" to DownloadErrorCode.INVALID_URL,
        )
        cases.forEach { (url, expected) ->
            val error = assertThrows("Expected rejection for $url", DownloadException::class.java) {
                DownloadResolver.resolve(url)
            }
            assertEquals("Wrong error for $url", expected, error.code)
        }
    }

    @Test
    fun looksLikeDownloadRecognizesDriveAndSupportedDocumentExtensions() {
        val downloads = listOf(
            "https://drive.google.com/file/d/$driveId/view",
            "https://drive.google.com/open?id=$driveId",
            "https://drive.usercontent.google.com/download?id=$driveId&export=download&confirm=t",
            "https://soet.ac.in/uploads/notice.pdf",
            "https://soet.ac.in/uploads/NOTICE.PDF#page=2",
            "https://soet.ac.in/uploads/report.docx?download=1",
            "https://soet.ac.in/uploads/report.xlsx",
            "https://soet.ac.in/uploads/report.xls",
            "https://soet.ac.in/uploads/report.ppt",
            "https://soet.ac.in/uploads/report.pptx",
            "https://soet.ac.in/uploads/data.csv",
            "https://soet.ac.in/uploads/readme.txt",
            "https://soet.ac.in/uploads/archive.zip",
            "https://soet.ac.in/uploads/photo.jpeg",
            "https://soet.ac.in/uploads/photo.png",
            "https://soet.ac.in/uploads/photo.webp",
            "https://soet.ac.in/uploads/photo.gif",
        )
        downloads.forEach { url ->
            assertTrue("Expected download hint for $url", DownloadResolver.looksLikeDownload(url))
        }
    }

    @Test
    fun looksLikeDownloadRejectsNormalPagesAndUnsafeUrls() {
        val notDownloads = listOf(
            "https://soet.ac.in/",
            "https://soet.ac.in/login",
            "https://soet.ac.in/uploads/view?file=notice.pdf",
            "https://soet.ac.in/uploads/notice.pdf/",
            "https://soet.ac.in/uploads/notice.exe",
            "http://soet.ac.in/uploads/notice.pdf",
            "https://user@soet.ac.in/uploads/notice.pdf",
            "https://soet.ac.in:99999/uploads/notice.pdf",
            "blob:https://soet.ac.in/123",
            "data:application/pdf;base64,JVBERi0=",
            "",
        )
        notDownloads.forEach { url ->
            assertFalse("Did not expect download hint for $url", DownloadResolver.looksLikeDownload(url))
        }
    }

    @Test
    fun directDownloadFilenameIsUrlDecoded() {
        assertEquals("notice final.pdf", DownloadResolver.fileNameFromUrl("https://soet.ac.in/uploads/notice%20final.pdf?x=1"))
        assertNull(DownloadResolver.fileNameFromUrl("https://soet.ac.in/"))
    }

    @Test
    fun driveInterstitialConfirmFormIsParsedIntoBoundedDriveUrl() {
        val html = """
            <html><body>
            <form id="download-form" action="/download" method="get">
              <input type="hidden" name="id" value="$driveId">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
              <input type="hidden" name="uuid" value="abc-123">
              <input type="submit" value="Download anyway">
            </form>
            </body></html>
        """.trimIndent()
        val url = DriveInterstitialHandler.parseConfirmUrl(
            html,
            "https://drive.usercontent.google.com/download?id=$driveId&export=download",
        )
        assertNotNull(url)
        assertTrue(url!!.startsWith("https://drive.usercontent.google.com/download?"))
        assertTrue(url.contains("id=$driveId"))
        assertTrue(url.contains("export=download"))
        assertTrue(url.contains("confirm=t"))
        assertTrue(url.contains("uuid=abc-123"))
        assertFalse(url.contains("submit"))
    }

    @Test
    fun driveInterstitialRejectsMissingInputsExternalActionAndOversizedHtml() {
        val externalAction = """
            <form action="https://evil.example/download">
              <input type="hidden" name="id" value="$driveId">
            </form>
        """.trimIndent()
        assertNull(
            DriveInterstitialHandler.parseConfirmUrl(
                externalAction,
                "https://drive.usercontent.google.com/download",
            ),
        )
        val noHidden = """<form action="/download"><input name="id" value="$driveId"></form>"""
        assertNull(
            DriveInterstitialHandler.parseConfirmUrl(
                noHidden,
                "https://drive.usercontent.google.com/download",
            ),
        )
        val oversized = """<form action="/download"><input type="hidden" name="id" value="x"></form>""" +
            "a".repeat(DriveInterstitialHandler.MAX_INTERSTITIAL_HTML_CHARS + 1)
        assertNull(
            DriveInterstitialHandler.parseConfirmUrl(
                oversized,
                "https://drive.usercontent.google.com/download",
            ),
        )
    }
}
