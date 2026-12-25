package `in`.ac.soet.connect.viewer

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import `in`.ac.soet.connect.database.DocumentDao
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.documents.DocumentCategory
import `in`.ac.soet.connect.documents.DocumentOrigin
import `in`.ac.soet.connect.documents.DocumentRepository
import `in`.ac.soet.connect.storage.DocumentStore

class DocumentPreviewLoaderTest {

    private lateinit var tempDir: File
    private lateinit var documentsDir: File
    private lateinit var stagingDir: File
    private lateinit var store: DocumentStore

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-preview-loader").toFile()
        documentsDir = File(tempDir, "documents")
        stagingDir = File(documentsDir, ".staging")
        documentsDir.mkdirs()
        stagingDir.mkdirs()
        store = DocumentStore(documentsDir, stagingDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun loadsTextOfflineAndRecordsLastOpened() = runBlocking {
        val file = writeDocument("doc-1/notes.txt", "hello offline")
        val dao = FakeDocumentDao()
        dao.insert(entity("doc-1", "notes.txt", "text/plain", "doc-1/notes.txt", file.length()))
        val repository = DocumentRepository(dao, store, clock = { 5_555L })
        val loader = DocumentPreviewLoader(repository, store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Ready)
        val ready = state as ViewerUiState.Ready
        assertEquals(ViewerFormat.TEXT, ready.format)
        assertEquals("doc-1", ready.document.id)
        val content = ready.content as ViewerContent.Text
        assertEquals("hello offline", content.text.text)
        assertFalse(content.text.truncated)
        assertEquals(5_555L, ready.document.lastOpenedAt)
        val stored = dao.getById("doc-1")!!
        assertEquals(5_555L, stored.lastOpenedAt)
        assertEquals(1, stored.openCount)
    }

    @Test
    fun unsupportedFormatIsReadyForSafeExternalActions() = runBlocking {
        val file = writeDocument("doc-1/archive.zip", "not really a zip")
        val dao = FakeDocumentDao()
        dao.insert(
            entity(
                "doc-1",
                "archive.zip",
                "application/zip",
                "doc-1/archive.zip",
                file.length(),
            ),
        )
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Ready)
        val ready = state as ViewerUiState.Ready
        assertEquals(ViewerFormat.UNSUPPORTED, ready.format)
        assertEquals(ViewerContent.Unsupported, ready.content)
        assertEquals(1, dao.getById("doc-1")!!.openCount)
    }

    @Test
    fun missingDocumentFileIsReportedWithoutCrashingOrMarkingOpened() = runBlocking {
        val dao = FakeDocumentDao()
        dao.insert(entity("doc-1", "missing.pdf", "application/pdf", "doc-1/missing.pdf", 100L))
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Error)
        val error = state as ViewerUiState.Error
        assertEquals(ViewerErrorReason.FILE_MISSING, error.reason)
        assertEquals("doc-1", error.document?.id)
        assertEquals(ViewerFormat.PDF, error.format)
        assertNull(error.file)
        assertEquals(0, dao.getById("doc-1")!!.openCount)
    }

    @Test
    fun sizeMismatchIsReportedSeparatelyAndNotOpened() = runBlocking {
        val file = writeDocument("doc-1/notice.pdf", "short")
        val dao = FakeDocumentDao()
        dao.insert(
            entity("doc-1", "notice.pdf", "application/pdf", "doc-1/notice.pdf", file.length() + 5),
        )
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Error)
        val error = state as ViewerUiState.Error
        assertEquals(ViewerErrorReason.FILE_MISMATCH, error.reason)
        assertEquals(file.canonicalFile, error.file?.canonicalFile)
        assertEquals(0, dao.getById("doc-1")!!.openCount)
    }

    @Test
    fun corruptSpreadsheetReturnsTypedErrorWithoutMarkingOpened() = runBlocking {
        val file = writeDocument("doc-1/bad.xlsx", "not a zip archive")
        val dao = FakeDocumentDao()
        dao.insert(
            entity(
                "doc-1",
                "bad.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "doc-1/bad.xlsx",
                file.length(),
            ),
        )
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Error)
        val error = state as ViewerUiState.Error
        assertEquals(ViewerErrorReason.CORRUPT_OR_UNSUPPORTED, error.reason)
        assertEquals(ViewerFormat.XLSX, error.format)
        assertEquals(file.canonicalFile, error.file?.canonicalFile)
        assertEquals(0, dao.getById("doc-1")!!.openCount)
    }

    @Test
    fun unknownDocumentReturnsNotFoundError() = runBlocking {
        val dao = FakeDocumentDao()
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("missing-id")

        assertTrue(state is ViewerUiState.Error)
        val error = state as ViewerUiState.Error
        assertEquals(ViewerErrorReason.DOCUMENT_NOT_FOUND, error.reason)
        assertNull(error.document)
        assertNull(error.file)
    }

    @Test
    fun stagingPathIsNeverResolvedForPreview() = runBlocking {
        val staged = writeDocument(".staging/record.part", "partial bytes")
        val dao = FakeDocumentDao()
        dao.insert(
            entity(
                "doc-1",
                "record.part",
                "application/pdf",
                ".staging/record.part",
                staged.length(),
            ),
        )
        val loader = DocumentPreviewLoader(DocumentRepository(dao, store), store)

        val state = loader.load("doc-1")

        assertTrue(state is ViewerUiState.Error)
        val error = state as ViewerUiState.Error
        assertEquals(ViewerErrorReason.FILE_MISSING, error.reason)
        assertNull(error.file)
    }

    private fun writeDocument(relativePath: String, text: String): File {
        val file = File(documentsDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(text)
        return file
    }

    private fun entity(
        id: String,
        fileName: String,
        mimeType: String,
        relativePath: String,
        sizeBytes: Long,
    ): DocumentEntity = DocumentEntity(
        id = id,
        title = fileName,
        fileName = fileName,
        relativePath = relativePath,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        sha256 = "sha-$id",
        origin = DocumentOrigin.DOWNLOAD,
        sourceUrl = "https://soet.ac.in/files/$fileName",
        sourcePageUrl = "https://soet.ac.in/",
        sourcePageTitle = null,
        sourceHost = "soet.ac.in",
        category = DocumentCategory.OTHER,
        acquiredAt = 1_000L,
        lastOpenedAt = null,
        openCount = 0,
        isFavorite = false,
    )

    private class FakeDocumentDao : DocumentDao {
        private val documents = MutableStateFlow<List<DocumentEntity>>(emptyList())

        override fun observeAll(): Flow<List<DocumentEntity>> =
            documents.map { rows -> rows.sortedByDescending { it.acquiredAt } }

        override suspend fun getById(id: String): DocumentEntity? =
            documents.value.firstOrNull { it.id == id }

        override suspend fun findBySha256(sha256: String): DocumentEntity? =
            documents.value.firstOrNull { it.sha256 == sha256 }

        override suspend fun insert(document: DocumentEntity) {
            documents.update { it + document }
        }

        override suspend fun update(document: DocumentEntity) {
            documents.update { rows -> rows.map { if (it.id == document.id) document else it } }
        }

        override suspend fun delete(document: DocumentEntity) {
            documents.update { rows -> rows.filterNot { it.id == document.id } }
        }

        override suspend fun updateTitle(id: String, title: String): Int =
            updateMatching(id) { it.copy(title = title) }

        override suspend fun updateCategory(id: String, category: DocumentCategory): Int =
            updateMatching(id) { it.copy(category = category) }

        override suspend fun updateMetadata(
            id: String,
            title: String,
            category: DocumentCategory,
        ): Int = updateMatching(id) { it.copy(title = title, category = category) }

        override suspend fun markOpened(id: String, openedAt: Long): Int =
            updateMatching(id) { it.copy(lastOpenedAt = openedAt, openCount = it.openCount + 1) }

        override suspend fun deleteById(id: String): Int {
            if (getById(id) == null) return 0
            documents.update { rows -> rows.filterNot { it.id == id } }
            return 1
        }

        private fun updateMatching(id: String, transform: (DocumentEntity) -> DocumentEntity): Int {
            var updated = 0
            documents.update { rows ->
                rows.map { row ->
                    if (row.id == id) {
                        updated = 1
                        transform(row)
                    } else {
                        row
                    }
                }
            }
            return updated
        }
    }
}
