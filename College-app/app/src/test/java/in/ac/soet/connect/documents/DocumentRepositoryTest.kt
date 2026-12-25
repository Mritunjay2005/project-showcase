package `in`.ac.soet.connect.documents

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
import `in`.ac.soet.connect.storage.DocumentStore

class DocumentRepositoryTest {

    private lateinit var tempDir: File
    private lateinit var documentsDir: File
    private lateinit var stagingDir: File
    private lateinit var dao: FakeDocumentDao
    private lateinit var store: DocumentStore
    private lateinit var repository: DocumentRepository

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-library-test").toFile()
        documentsDir = File(tempDir, "documents")
        stagingDir = File(tempDir, "staging")
        dao = FakeDocumentDao()
        store = DocumentStore(documentsDir, stagingDir)
        repository = DocumentRepository(dao, store)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun renameAndManualCategoryChangePersist() = runBlocking {
        val entity = entity(id = "doc-1", title = "Original title")
        dao.insert(entity)

        assertTrue(repository.updateDocument("doc-1", "  Renamed   document ", DocumentCategory.RESULTS))
        val updated = dao.getById("doc-1")!!
        assertEquals("Renamed document", updated.title)
        assertEquals(DocumentCategory.RESULTS, updated.category)
        assertEquals("original.pdf", updated.fileName)
    }

    @Test
    fun renameRejectsBlankAndOverlongTitles() = runBlocking {
        dao.insert(entity(id = "doc-1", title = "Original title"))

        assertFalse(repository.updateDocument("doc-1", "   ", DocumentCategory.OTHER))
        assertFalse(
            repository.updateDocument(
                "doc-1",
                "x".repeat(DocumentRepository.MAX_TITLE_LENGTH + 1),
                DocumentCategory.OTHER,
            ),
        )
        assertEquals("Original title", dao.getById("doc-1")!!.title)
        assertFalse(repository.updateDocument("missing", "Title", DocumentCategory.OTHER))
    }

    @Test
    fun deleteRemovesRowAndPrivateFileDirectory() = runBlocking {
        val documentDir = File(documentsDir, "doc-1").apply { mkdirs() }
        val file = File(documentDir, "original.pdf").apply { writeText("pdf") }
        dao.insert(entity(id = "doc-1", title = "Original title"))
        assertTrue(file.isFile)

        assertTrue(repository.deleteDocument("doc-1"))
        assertNull(dao.getById("doc-1"))
        assertFalse(file.exists())
        assertFalse(documentDir.exists())
        assertFalse(repository.deleteDocument("doc-1"))
    }

    @Test
    fun observeAllMapsEntitiesToLibraryDocuments() = runBlocking {
        dao.insert(entity(id = "doc-1", title = "First", acquiredAt = 10L))
        dao.insert(entity(id = "doc-2", title = "Second", acquiredAt = 20L))

        val library = repository.observeAll().first()
        assertEquals(listOf("doc-2", "doc-1"), library.map { it.id })
        assertEquals("original.pdf", library.first().fileName)
        assertEquals(DocumentCategory.SYLLABUS, library.first().category)
    }

    @Test
    fun duplicateLookupUsesSha256() = runBlocking {
        val entity = entity(id = "doc-1", title = "Original title")
        dao.insert(entity)
        assertEquals("doc-1", repository.findBySha256(entity.sha256)?.id)
        assertNull(repository.findBySha256("other-sha"))
    }

    private fun entity(
        id: String,
        title: String,
        acquiredAt: Long = 1_000L,
    ): DocumentEntity = DocumentEntity(
        id = id,
        title = title,
        fileName = "original.pdf",
        relativePath = "$id/original.pdf",
        mimeType = "application/pdf",
        sizeBytes = 10L,
        sha256 = "sha-$id",
        origin = DocumentOrigin.DOWNLOAD,
        sourceUrl = "https://soet.ac.in/files/original.pdf",
        sourcePageUrl = "https://soet.ac.in/syllabus",
        sourcePageTitle = "Syllabus",
        sourceHost = "soet.ac.in",
        category = DocumentCategory.SYLLABUS,
        acquiredAt = acquiredAt,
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
            check(findBySha256(document.sha256) == null) { "Duplicate sha256" }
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
            val existed = getById(id) != null
            if (!existed) return 0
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
