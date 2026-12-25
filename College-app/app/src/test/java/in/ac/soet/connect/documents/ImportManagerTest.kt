package `in`.ac.soet.connect.documents

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import `in`.ac.soet.connect.database.DocumentDao
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.downloads.DownloadErrorCode
import `in`.ac.soet.connect.storage.DocumentStore

class ImportManagerTest {

    private lateinit var tempDir: File
    private lateinit var documentsDir: File
    private lateinit var stagingDir: File
    private lateinit var dao: FakeDocumentDao
    private lateinit var store: DocumentStore
    private lateinit var repository: DocumentRepository
    private lateinit var source: FakeImportSource
    private lateinit var manager: ImportManager

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-import-test").toFile()
        documentsDir = File(tempDir, "documents")
        stagingDir = File(tempDir, "staging")
        dao = FakeDocumentDao()
        store = DocumentStore(
            documentsDir = documentsDir,
            stagingDir = stagingDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
        )
        repository = DocumentRepository(dao, store)
        source = FakeImportSource()
        var nextId = 0
        manager = ImportManager(
            importSource = source,
            documentRepository = repository,
            documentStore = store,
            clock = { 1_700_000_000_000L },
            idGenerator = { "import-${++nextId}" },
        )
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun importPreservesMetadataSourceAndPrivateFile() = runBlocking {
        source.add(
            key = "content://com.android.providers.downloads.documents/document/1",
            displayName = "  CE III Scheme & Syllabus.pdf ",
            sizeBytes = PDF_BYTES.size.toLong(),
            mimeType = "application/pdf",
            lastModified = 1_650_000_000_000L,
            providerAuthority = "com.android.providers.downloads.documents",
            providerLabel = "Downloads",
            bytes = PDF_BYTES,
        )

        val result = manager.importAll(listOf("content://com.android.providers.downloads.documents/document/1"))

        val imported = result.single() as ImportResult.Imported
        assertEquals("import-1", imported.documentId)
        assertEquals("CE III Scheme & Syllabus.pdf", imported.fileName)
        val entity = dao.getById(imported.documentId)!!
        assertEquals(DocumentOrigin.IMPORT, entity.origin)
        assertEquals("CE III Scheme & Syllabus.pdf", entity.title)
        assertEquals("CE III Scheme & Syllabus.pdf", entity.fileName)
        assertEquals("imports/import-1/CE III Scheme & Syllabus.pdf".replace("imports/", ""), entity.relativePath)
        assertEquals(DocumentCategory.SYLLABUS, entity.category)
        assertEquals("com.android.providers.downloads.documents", entity.importProvider)
        assertEquals("Downloads", entity.importProviderLabel)
        assertEquals("CE III Scheme & Syllabus.pdf", entity.importDisplayName)
        assertEquals(1_650_000_000_000L, entity.importLastModified)
        assertEquals(
            "content://com.android.providers.downloads.documents/document/1",
            entity.importSourceUri,
        )
        val file = store.resolve(entity.relativePath)
        assertTrue(file != null && file.isFile)
        assertTrue(file!!.readBytes().contentEquals(PDF_BYTES))
        assertEquals(PDF_BYTES.size.toLong(), entity.sizeBytes)
        assertFalse(store.stagingFile("import-1").exists())
        assertTrue(stagingDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun duplicateContentIsRejectedWithoutCreatingAnotherDocument() = runBlocking {
        source.add("key-1", "notice.pdf", PDF_BYTES)
        source.add("key-2", "notice-copy.pdf", PDF_BYTES)

        val first = manager.importAll(listOf("key-1")).single() as ImportResult.Imported
        val second = manager.importAll(listOf("key-2")).single()

        assertTrue(second is ImportResult.Duplicate)
        assertEquals(first.documentId, (second as ImportResult.Duplicate).existingDocumentId)
        assertEquals(1, dao.all().size)
        assertTrue(stagingDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun duplicateDisplayNamesWithDifferentContentCoexist() = runBlocking {
        val otherPdf = "%PDF-1.7\n1 0 obj\nother content\n".toByteArray()
        source.add("key-1", "scheme.pdf", PDF_BYTES)
        source.add("key-2", "scheme.pdf", otherPdf)

        val first = manager.importAll(listOf("key-1")).single() as ImportResult.Imported
        val second = manager.importAll(listOf("key-2")).single() as ImportResult.Imported

        assertEquals("scheme.pdf", first.fileName)
        assertEquals("scheme.pdf", second.fileName)
        assertTrue(first.documentId != second.documentId)
        val rows = dao.all()
        assertEquals(2, rows.size)
        assertEquals(setOf("import-1", "import-2"), rows.map { it.id }.toSet())
        val file1 = store.resolve(rows.first { it.id == "import-1" }.relativePath)!!
        val file2 = store.resolve(rows.first { it.id == "import-2" }.relativePath)!!
        assertTrue(file1.readBytes().contentEquals(PDF_BYTES))
        assertTrue(file2.readBytes().contentEquals(otherPdf))
    }

    @Test
    fun unsupportedImportFailsTypedAndLeavesNoDocumentOrStagingFile() = runBlocking {
        source.add(
            key = "key-html",
            displayName = "page.html",
            mimeType = "text/html",
            bytes = "<html><body>not a document</body></html>".toByteArray(),
        )

        val result = manager.importAll(listOf("key-html")).single()

        assertTrue(result is ImportResult.Failed)
        assertEquals(DownloadErrorCode.UNEXPECTED_HTML, (result as ImportResult.Failed).errorCode)
        assertEquals("page.html", result.fileName)
        assertTrue(dao.all().isEmpty())
        assertTrue(documentsDir.listFiles().isNullOrEmpty())
        assertTrue(stagingDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun failedDatabaseInsertRemovesFinalizedFileAndReturnsStorageError() = runBlocking {
        dao.failInserts = true
        source.add("key-1", "notice.pdf", PDF_BYTES)

        val result = manager.importAll(listOf("key-1")).single()

        assertTrue(result is ImportResult.Failed)
        assertEquals(DownloadErrorCode.STORAGE_ERROR, (result as ImportResult.Failed).errorCode)
        assertTrue(dao.all().isEmpty())
        assertTrue(documentsDir.listFiles().isNullOrEmpty())
        assertTrue(stagingDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun mixedImportReportsEachOutcome() = runBlocking {
        source.add("ok", "one.pdf", PDF_BYTES)
        source.add("dup", "one.pdf", PDF_BYTES)
        source.add("bad", "bad.pdf", ByteArray(0))

        val results = manager.importAll(listOf("ok", "dup", "bad"))

        assertTrue(results[0] is ImportResult.Imported)
        assertTrue(results[1] is ImportResult.Duplicate)
        assertTrue(results[2] is ImportResult.Failed)
        assertEquals(1, dao.all().size)
    }

    private data class FakeDoc(
        val displayName: String?,
        val sizeBytes: Long?,
        val mimeType: String?,
        val lastModified: Long?,
        val providerAuthority: String?,
        val providerLabel: String?,
        val bytes: ByteArray,
    )

    private class FakeImportSource : ImportSource {
        private val docs = mutableMapOf<String, FakeDoc>()

        fun add(
            key: String,
            displayName: String?,
            bytes: ByteArray,
            sizeBytes: Long? = bytes.size.toLong(),
            mimeType: String? = "application/pdf",
            lastModified: Long? = null,
            providerAuthority: String? = null,
            providerLabel: String? = null,
        ) {
            docs[key] = FakeDoc(
                displayName = displayName,
                sizeBytes = sizeBytes,
                mimeType = mimeType,
                lastModified = lastModified,
                providerAuthority = providerAuthority,
                providerLabel = providerLabel,
                bytes = bytes,
            )
        }

        override fun readMetadata(sourceKey: String): ImportDocumentMetadata {
            val doc = docs[sourceKey] ?: return ImportDocumentMetadata(sourceUri = sourceKey)
            return ImportDocumentMetadata(
                displayName = doc.displayName,
                sizeBytes = doc.sizeBytes,
                mimeType = doc.mimeType,
                lastModified = doc.lastModified,
                sourceUri = sourceKey,
                providerAuthority = doc.providerAuthority,
                providerLabel = doc.providerLabel,
            )
        }

        override fun openInputStream(sourceKey: String): InputStream? {
            val doc = docs[sourceKey] ?: return null
            return ByteArrayInputStream(doc.bytes)
        }
    }

    private class FakeDocumentDao : DocumentDao {
        private val documents = MutableStateFlow<List<DocumentEntity>>(emptyList())

        var failInserts: Boolean = false

        fun all(): List<DocumentEntity> = documents.value

        override fun observeAll(): Flow<List<DocumentEntity>> =
            documents.map { rows -> rows.sortedByDescending { it.acquiredAt } }

        override suspend fun getById(id: String): DocumentEntity? =
            documents.value.firstOrNull { it.id == id }

        override suspend fun findBySha256(sha256: String): DocumentEntity? =
            documents.value.firstOrNull { it.sha256 == sha256 }

        override suspend fun insert(document: DocumentEntity) {
            if (failInserts) error("Simulated database failure")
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

    private companion object {
        val PDF_BYTES = "%PDF-1.7\n1 0 obj\n".toByteArray()
    }
}
