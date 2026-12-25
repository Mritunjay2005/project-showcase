package `in`.ac.soet.connect.sharing

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShareFilePolicyTest {

    private lateinit var tempDir: File
    private lateinit var documentsDir: File
    private lateinit var stagingDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-share-policy").toFile()
        documentsDir = File(tempDir, "documents")
        stagingDir = File(documentsDir, ".staging")
        documentsDir.mkdirs()
        stagingDir.mkdirs()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun onlyExistingCommittedDocumentFilesAreShareable() {
        val committed = write("documents/doc-1/notice.pdf", "pdf bytes")
        assertTrue(ShareFilePolicy.isShareable(committed, documentsDir, stagingDir))

        val empty = File(documentsDir, "doc-1/empty.pdf")
        empty.writeBytes(ByteArray(0))
        assertFalse(ShareFilePolicy.isShareable(empty, documentsDir, stagingDir))

        val missing = File(documentsDir, "doc-1/missing.pdf")
        assertFalse(ShareFilePolicy.isShareable(missing, documentsDir, stagingDir))

        val directory = File(documentsDir, "doc-1").apply { mkdirs() }
        assertFalse(ShareFilePolicy.isShareable(directory, documentsDir, stagingDir))

        val directChild = write("documents/loose.pdf", "pdf bytes")
        assertFalse(ShareFilePolicy.isShareable(directChild, documentsDir, stagingDir))
    }

    @Test
    fun stagingHiddenAndEscapingPathsAreRejected() {
        val staged = write("documents/.staging/record.part", "partial bytes")
        assertFalse(ShareFilePolicy.isShareable(staged, documentsDir, stagingDir))
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                staged,
                documentsDir,
                stagingDir,
                documentId = ".staging",
                fileName = "record.part",
            ),
        )

        val hidden = write("documents/doc-1/.hidden.pdf", "pdf bytes")
        assertFalse(ShareFilePolicy.isShareable(hidden, documentsDir, stagingDir))

        val outside = write("outside.pdf", "pdf bytes")
        assertFalse(ShareFilePolicy.isShareable(outside, documentsDir, stagingDir))

        val siblingDir = File(tempDir, "documents-other/doc-1").apply { mkdirs() }
        val prefixAttack = File(siblingDir, "notice.pdf").apply { writeText("pdf bytes") }
        assertFalse(ShareFilePolicy.isShareable(prefixAttack, documentsDir, stagingDir))
    }

    @Test
    fun documentIdAndFileNameMustMatchCommittedLocation() {
        val file = write("documents/doc-1/notice.pdf", "pdf bytes")
        assertTrue(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-1", "notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-2", "notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-1", "other.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "../doc-1", "notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-1", "../notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, ".", "notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-1", ".hidden.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "", "notice.pdf",
            ),
        )
        assertFalse(
            ShareFilePolicy.isShareableDocument(
                file, documentsDir, stagingDir, "doc-1", "",
            ),
        )
    }

    private fun write(relativePath: String, text: String): File {
        val file = File(tempDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(text)
        return file
    }
}
