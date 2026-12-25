package `in`.ac.soet.connect.downloads

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import `in`.ac.soet.connect.storage.DocumentStore

class DownloadValidationTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-download-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun contentDispositionPrefersExtendedFilenameAndHandlesQuoting() {
        assertEquals(
            "CE III Scheme & Syllabus.pdf",
            ContentDispositionParser.fileName("""attachment; filename="CE III Scheme & Syllabus.pdf""""),
        )
        assertEquals(
            "Syllabus Final.pdf",
            ContentDispositionParser.fileName(
                """attachment; filename="fallback.pdf"; filename*=UTF-8''Syllabus%20Final.pdf""",
            ),
        )
        assertEquals(
            "₹ report+1.pdf",
            ContentDispositionParser.fileName("""attachment; filename*=UTF-8''%E2%82%B9%20report%2B1.pdf"""),
        )
        assertEquals(
            "quoted \"name\".pdf",
            ContentDispositionParser.fileName("""attachment; filename="quoted \"name\".pdf""""),
        )
        assertEquals(
            "unquoted.pdf",
            ContentDispositionParser.fileName("attachment; FILENAME=unquoted.pdf"),
        )
        assertEquals(null, ContentDispositionParser.fileName(null))
        assertEquals(null, ContentDispositionParser.fileName("attachment"))
        assertEquals(null, ContentDispositionParser.fileName("attachment; filename="))
    }

    @Test
    fun fileNamesAreSanitizedSafelyAcrossPlatforms() {
        assertEquals("notice.pdf", FileNames.sanitize("../evil/notice.pdf"))
        assertEquals("a.pdf", FileNames.sanitize("""C:\temp\a.pdf"""))
        assertEquals("_CON.pdf", FileNames.sanitize("CON.pdf"))
        assertEquals("a_b_c.pdf", FileNames.sanitize("a:b|c?.pdf"))
        assertEquals("two words.pdf", FileNames.sanitize("  two   words.pdf...  "))
        assertEquals("document", FileNames.sanitize(".."))
        assertEquals("fallback", FileNames.sanitize("   ", "fallback"))
        val longName = "x".repeat(200) + ".pdf"
        val sanitized = FileNames.sanitize(longName)
        assertTrue(sanitized.length <= 120)
        assertTrue(sanitized.endsWith(".pdf"))
        assertEquals("pdf", FileNames.extensionOf("Notice.PDF"))
        assertEquals("", FileNames.extensionOf("README"))
        assertEquals("notice.pdf", FileNames.appendExtension("notice", "pdf"))
        assertEquals("notice.pdf", FileNames.appendExtension("notice.PDF", ".pdf"))
    }

    @Test
    fun acceptsSupportedFormatsWithMatchingMagicBytes() {
        val cases = listOf(
            Triple("notice.pdf", "%PDF-1.7\n1 0 obj\n".toByteArray(), "application/pdf"),
            Triple("report.doc", OLE_BYTES, "application/msword"),
            Triple("report.xls", OLE_BYTES, "application/vnd.ms-excel"),
            Triple("slides.ppt", OLE_BYTES, "application/vnd.ms-powerpoint"),
            Triple("report.rtf", "{\\rtf1\\ansi hello}".toByteArray(), "application/rtf"),
            Triple("data.csv", "name,value\nalice,1\n".toByteArray(), "text/csv"),
            Triple("readme.txt", "plain text\n".toByteArray(), "text/plain"),
            Triple("photo.png", PNG_BYTES, "image/png"),
            Triple("photo.jpg", JPEG_BYTES, "image/jpeg"),
            Triple("photo.jpeg", JPEG_BYTES, "image/jpeg"),
            Triple("icon.gif", "GIF89a".toByteArray() + byteArrayOf(0, 0), "image/gif"),
            Triple("photo.webp", WEBP_BYTES, "image/webp"),
            Triple("photo.bmp", "BM".toByteArray() + ByteArray(12), "image/bmp"),
        )
        cases.forEach { (name, bytes, expectedMime) ->
            val file = writeFile(name, bytes)
            val validated = DownloadValidator.validate(file, declaredMime = null, provisionalFileName = name)
            assertEquals("Name for $name", name, validated.fileName)
            assertEquals("MIME for $name", expectedMime, validated.mimeType)
        }
    }

    @Test
    fun acceptsZipAndOfficeOpenXmlContainersWithCorrectStructure() {
        val zip = writeZip("archive.zip", mapOf("hello.txt" to "hello"))
        assertEquals("application/zip", DownloadValidator.validate(zip, null, "archive.zip").mimeType)

        val docx = writeZip("report.docx", mapOf("word/document.xml" to "<w:document/>"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            DownloadValidator.validate(docx, null, "report.docx").mimeType,
        )

        val xlsx = writeZip("report.xlsx", mapOf("xl/workbook.xml" to "<workbook/>"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            DownloadValidator.validate(xlsx, null, "report.xlsx").mimeType,
        )

        val pptx = writeZip("slides.pptx", mapOf("ppt/presentation.xml" to "<p:presentation/>"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            DownloadValidator.validate(pptx, null, "slides.pptx").mimeType,
        )

        val odt = writeZip("notes.odt", mapOf("content.xml" to "<office:document/>"))
        assertEquals("application/vnd.oasis.opendocument.text", DownloadValidator.validate(odt, null, "notes.odt").mimeType)

        val epub = writeZip("book.epub", mapOf("META-INF/container.xml" to "<container/>"))
        assertEquals("application/epub+zip", DownloadValidator.validate(epub, null, "book.epub").mimeType)
    }

    @Test
    fun driveStyleOctetStreamPdfGetsExtensionFromMagicAndNameFromDisposition() {
        val file = writeFile("drive.part", "%PDF-1.4\nbody".toByteArray())
        val validated = DownloadValidator.validate(
            file = file,
            declaredMime = "application/octet-stream",
            provisionalFileName = "../Syllabus Final",
        )
        assertEquals("Syllabus Final.pdf", validated.fileName)
        assertEquals("application/pdf", validated.mimeType)
    }

    @Test
    fun htmlAndBlockedContentAreNeverAcceptedAsDocuments() {
        val html = writeFile("notice.pdf", "<!DOCTYPE html><html><body>Login</body></html>".toByteArray())
        val htmlError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(html, "application/pdf", "notice.pdf")
        }
        assertEquals(DownloadErrorCode.UNEXPECTED_HTML, htmlError.code)

        val htmlDeclared = writeFile("notice.bin", PDF_BYTES)
        val declaredError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(htmlDeclared, "text/html; charset=utf-8", "notice.bin")
        }
        assertEquals(DownloadErrorCode.UNEXPECTED_HTML, declaredError.code)

        val json = writeFile("data.txt", "{\"error\":\"unauthorized\"}".toByteArray())
        val jsonError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(json, "application/json", "data.txt")
        }
        assertEquals(DownloadErrorCode.UNEXPECTED_CONTENT, jsonError.code)
    }

    @Test
    fun mismatchedOrMalformedFilesAreRejected() {
        val mismatched = writeFile("fake.pdf", PNG_BYTES)
        val mismatchError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(mismatched, "application/pdf", "fake.pdf")
        }
        assertEquals(DownloadErrorCode.INVALID_FILE, mismatchError.code)

        val fakeDocx = writeZip("fake.docx", mapOf("hello.txt" to "not a word document"))
        val structureError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(fakeDocx, null, "fake.docx")
        }
        assertEquals(DownloadErrorCode.INVALID_FILE, structureError.code)

        val empty = writeFile("empty.pdf", ByteArray(0))
        val emptyError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(empty, "application/pdf", "empty.pdf")
        }
        assertEquals(DownloadErrorCode.EMPTY_FILE, emptyError.code)

        val unknown = writeFile("malware.exe", byteArrayOf(0, 1, 2, 3))
        val unsupportedError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(unknown, "application/octet-stream", "malware.exe")
        }
        assertEquals(DownloadErrorCode.UNSUPPORTED_TYPE, unsupportedError.code)

        val unknownClaimedPdf = writeFile("broken.pdf", byteArrayOf(0, 1, 2, 3))
        val invalidError = assertThrows(DownloadException::class.java) {
            DownloadValidator.validate(unknownClaimedPdf, "application/pdf", "broken.pdf")
        }
        assertEquals(DownloadErrorCode.INVALID_FILE, invalidError.code)
    }

    @Test
    fun headersPolicyOnlySharesCookiesAndRefererWithCollegeHosts() {
        assertTrue(DownloadHeadersPolicy.isSiteHost("soet.ac.in"))
        assertTrue(DownloadHeadersPolicy.isSiteHost("WWW.SOET.AC.IN."))
        assertTrue(DownloadHeadersPolicy.isSiteHost("api.soet.ac.in"))
        assertTrue(!DownloadHeadersPolicy.isSiteHost("drive.google.com"))
        assertTrue(!DownloadHeadersPolicy.isSiteHost("soet.ac.in.evil.example"))

        var cookieLookups = 0
        assertEquals(null, DownloadHeadersPolicy.cookieFor("https://drive.google.com/file") {
            cookieLookups++
            "secret=1"
        })
        assertEquals(0, cookieLookups)
        assertEquals("session=abc", DownloadHeadersPolicy.cookieFor("https://api.soet.ac.in/uploads/a.pdf") {
            cookieLookups++
            "session=abc"
        })
        assertEquals(1, cookieLookups)

        assertEquals(
            "https://soet.ac.in/announcements",
            DownloadHeadersPolicy.refererFor(
                "https://api.soet.ac.in/uploads/notice.pdf",
                "https://soet.ac.in/announcements#top",
            ),
        )
        assertEquals(
            null,
            DownloadHeadersPolicy.refererFor(
                "https://drive.usercontent.google.com/download?id=x",
                "https://soet.ac.in/announcements",
            ),
        )
        assertEquals(
            null,
            DownloadHeadersPolicy.refererFor(
                "https://api.soet.ac.in/uploads/notice.pdf",
                "https://evil.example/page",
            ),
        )
        assertEquals(
            null,
            DownloadHeadersPolicy.refererFor(
                "https://api.soet.ac.in/uploads/notice.pdf",
                "http://soet.ac.in/announcements",
            ),
        )

        assertTrue(!DownloadHeadersPolicy.shouldStripSiteHeaders("api.soet.ac.in", "https://api.soet.ac.in/uploads/a.pdf"))
        assertTrue(DownloadHeadersPolicy.shouldStripSiteHeaders("api.soet.ac.in", "https://soet.ac.in/uploads/a.pdf"))
        assertTrue(DownloadHeadersPolicy.shouldStripSiteHeaders("api.soet.ac.in", "https://drive.google.com/file"))
        assertTrue(DownloadHeadersPolicy.shouldStripSiteHeaders("api.soet.ac.in", "http://api.soet.ac.in/a.pdf"))
        assertTrue(DownloadHeadersPolicy.shouldStripSiteHeaders(null, "https://evil.example/a.pdf"))
        assertTrue(DownloadHeadersPolicy.shouldStripSiteHeaders(null, "https://soet.ac.in/a.pdf"))
    }

    @Test
    fun sizeAndHttpStatusPoliciesMapToTypedErrors() {
        assertEquals(null, DownloadSizePolicy.validateDeclaredLength(null, Long.MAX_VALUE))
        assertEquals(null, DownloadSizePolicy.validateDeclaredLength(-1L, Long.MAX_VALUE))
        assertEquals(
            DownloadErrorCode.EMPTY_FILE,
            assertThrows(DownloadException::class.java) {
                DownloadSizePolicy.validateDeclaredLength(0L, Long.MAX_VALUE)
            }.code,
        )
        assertEquals(
            DownloadErrorCode.TOO_LARGE,
            assertThrows(DownloadException::class.java) {
                DownloadSizePolicy.validateDeclaredLength(MAX_DOCUMENT_BYTES + 1, Long.MAX_VALUE)
            }.code,
        )
        assertEquals(
            MAX_DOCUMENT_BYTES,
            DownloadSizePolicy.validateDeclaredLength(MAX_DOCUMENT_BYTES, MAX_DOCUMENT_BYTES + FREE_SPACE_RESERVE_BYTES),
        )
        assertEquals(
            DownloadErrorCode.INSUFFICIENT_SPACE,
            assertThrows(DownloadException::class.java) {
                DownloadSizePolicy.validateDeclaredLength(10L, 10L + FREE_SPACE_RESERVE_BYTES - 1L)
            }.code,
        )
        assertEquals(
            DownloadErrorCode.INSUFFICIENT_SPACE,
            assertThrows(DownloadException::class.java) {
                DownloadSizePolicy.ensureCanWriteChunk(FREE_SPACE_RESERVE_BYTES, 1L)
            }.code,
        )
        DownloadSizePolicy.ensureCanWriteChunk(FREE_SPACE_RESERVE_BYTES + 1L, 1L)
        DownloadSizePolicy.ensureReserve(FREE_SPACE_RESERVE_BYTES)

        assertEquals(DownloadErrorCode.UNAUTHORIZED, DownloadHttpStatusPolicy.errorFor(401).code)
        assertEquals(DownloadErrorCode.UNAUTHORIZED, DownloadHttpStatusPolicy.errorFor(403).code)
        assertEquals(DownloadErrorCode.NOT_FOUND, DownloadHttpStatusPolicy.errorFor(404).code)
        assertEquals(DownloadErrorCode.NOT_FOUND, DownloadHttpStatusPolicy.errorFor(410).code)
        assertTrue(DownloadHttpStatusPolicy.errorFor(408).retryable)
        assertTrue(DownloadHttpStatusPolicy.errorFor(429).retryable)
        assertTrue(DownloadHttpStatusPolicy.errorFor(503).retryable)
        assertTrue(!DownloadHttpStatusPolicy.errorFor(400).retryable)
        assertEquals(DownloadErrorCode.HTTP_ERROR, DownloadHttpStatusPolicy.errorFor(400).code)
    }

    @Test
    fun documentStoreFinalizesAtomicallyAndCleansStaging() {
        val docsDir = File(tempDir, "documents")
        val stagingDir = File(docsDir, ".staging")
        var available = FREE_SPACE_RESERVE_BYTES + 100L
        val store = DocumentStore(docsDir, stagingDir, availableBytesProvider = { available })
        val staging = store.stagingFile("record-1")
        staging.writeBytes(PDF_BYTES)

        val finalized = store.finalize("record-1", "doc-1", "notice.pdf")
        assertEquals("doc-1/notice.pdf", finalized.relativePath)
        assertEquals(PDF_BYTES.size.toLong(), finalized.sizeBytes)
        assertTrue(finalized.file.isFile)
        assertTrue(!staging.exists())
        assertTrue(store.exists("doc-1/notice.pdf"))
        assertEquals(finalized.file.canonicalPath, store.resolve("doc-1/notice.pdf")?.canonicalPath)
        assertEquals(null, store.resolve("../outside.pdf"))
        assertEquals(null, store.resolve(".staging/record-1.part"))

        val emptyStaging = store.stagingFile("record-empty")
        emptyStaging.createNewFile()
        assertThrows(java.io.IOException::class.java) {
            store.finalize("record-empty", "doc-empty", "empty.pdf")
        }
        assertTrue(!File(docsDir, "doc-empty").exists())

        val badStaging = store.stagingFile("record-bad")
        badStaging.writeBytes(PDF_BYTES)
        assertThrows(java.io.IOException::class.java) {
            store.finalize("record-bad", "doc-bad", "../escape.pdf")
        }
        assertTrue(!File(docsDir, "doc-bad").exists())

        available = FREE_SPACE_RESERVE_BYTES + PDF_BYTES.size - 1L
        assertTrue(!store.hasSpaceFor(PDF_BYTES.size.toLong()))
        available = FREE_SPACE_RESERVE_BYTES + PDF_BYTES.size
        assertTrue(store.hasSpaceFor(PDF_BYTES.size.toLong()))

        val usage = store.usageBytes()
        assertEquals(PDF_BYTES.size.toLong(), usage)
        assertTrue(store.deleteDocument("doc-1"))
        assertTrue(!finalized.file.exists())
        assertTrue(store.deleteDocument("doc-1"))
        assertEquals(0L, store.usageBytes())
    }

    @Test
    fun documentStoreRejectsUnsafeNamesAndNeverOverwritesExistingDocument() {
        val docsDir = File(tempDir, "documents")
        val stagingDir = File(docsDir, ".staging")
        val store = DocumentStore(docsDir, stagingDir, availableBytesProvider = { Long.MAX_VALUE })

        val existingDir = File(docsDir, "doc-1").apply { mkdirs() }
        val existingFile = File(existingDir, "important.pdf").apply { writeText("existing") }
        val collisionStaging = store.stagingFile("record-collision")
        collisionStaging.writeBytes(PDF_BYTES)
        assertThrows(java.io.IOException::class.java) {
            store.finalize("record-collision", "doc-1", "notice.pdf")
        }
        assertEquals("existing", existingFile.readText())
        assertTrue(collisionStaging.exists())

        listOf(".", "..", ".hidden.pdf", "bad/name.pdf", "bad\\name.pdf", "bad\u0000.pdf").forEachIndexed { index, name ->
            val recordId = "record-unsafe-$index"
            val staging = store.stagingFile(recordId)
            staging.writeBytes(PDF_BYTES)
            assertThrows("Expected rejection for $name", java.io.IOException::class.java) {
                store.finalize(recordId, "doc-unsafe-$index", name)
            }
            assertTrue(!File(docsDir, "doc-unsafe-$index").exists())
        }
        assertEquals("existing", existingFile.readText())
        assertEquals(existingFile.length(), store.usageBytes())
    }

    @Test
    fun downloadExceptionKeepsInternalCodeOutOfOptionalDetail() {
        val plain = DownloadException(DownloadErrorCode.NETWORK)
        assertNull(plain.detail)
        assertEquals("NETWORK", plain.message)

        val detailed = DownloadException(
            DownloadErrorCode.HTTP_ERROR,
            retryable = true,
            detail = "Unexpected success status check",
        )
        assertTrue(detailed.retryable)
        assertEquals("Unexpected success status check", detailed.detail)
    }

    @Test
    fun stagingCleanupRemovesInactiveAndStaleFilesOnly() {
        val docsDir = File(tempDir, "documents")
        val stagingDir = File(docsDir, ".staging")
        val store = DocumentStore(docsDir, stagingDir, availableBytesProvider = { Long.MAX_VALUE })
        val active = store.stagingFile("active")
        val inactive = store.stagingFile("inactive")
        val staleActive = store.stagingFile("stale")
        listOf(active, inactive, staleActive).forEach { it.writeBytes(PDF_BYTES) }
        val now = 1_800_000_000_000L
        active.setLastModified(now)
        inactive.setLastModified(now)
        staleActive.setLastModified(now - 25L * 60L * 60L * 1000L)

        val deleted = store.cleanupStaging(
            activeRecordIds = setOf("active", "stale"),
            olderThanMs = 24L * 60L * 60L * 1000L,
            now = now,
        )
        assertEquals(2, deleted)
        assertTrue(active.exists())
        assertTrue(!inactive.exists())
        assertTrue(!staleActive.exists())
    }

    private fun writeFile(name: String, bytes: ByteArray): File =
        File(tempDir, name).apply { writeBytes(bytes) }

    private fun writeZip(name: String, entries: Map<String, String>): File {
        val file = File(tempDir, name)
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            entries.forEach { (entryName, content) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    companion object {
        private val PDF_BYTES = "%PDF-1.7\n1 0 obj\n".toByteArray()
        private val PNG_BYTES = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0,
        )
        private val JPEG_BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0)
        private val WEBP_BYTES = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray()
        private val OLE_BYTES = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
        )
    }
}
