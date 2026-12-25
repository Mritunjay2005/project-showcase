package `in`.ac.soet.connect.documents

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import `in`.ac.soet.connect.database.DocumentDao
import `in`.ac.soet.connect.database.DocumentEntity
import `in`.ac.soet.connect.storage.DocumentStore

/**
 * Room-backed document library repository.
 *
 * The DAO owns metadata; [DocumentStore] owns private file bytes. Deleting a document removes its
 * library row first (so download history entries keep their snapshot with document_id set to NULL
 * by the foreign key) and then removes the document directory.
 */
class DocumentRepository(
    private val documentDao: DocumentDao,
    private val documentStore: DocumentStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val whitespace = Regex("\\s+")

    fun observeAll(): Flow<List<LibraryDocument>> =
        documentDao.observeAll().map { entities -> entities.map(DocumentEntity::toLibraryDocument) }

    suspend fun getDocument(id: String): LibraryDocument? =
        documentDao.getById(id)?.toLibraryDocument()

    suspend fun getEntity(id: String): DocumentEntity? = documentDao.getById(id)

    suspend fun findBySha256(sha256: String): DocumentEntity? = documentDao.findBySha256(sha256)

    suspend fun insert(document: DocumentEntity) = documentDao.insert(document)

    /** Renames the editable display title; the immutable file name on disk is unchanged. */
    suspend fun renameDocument(id: String, newTitle: String): Boolean {
        val cleaned = newTitle.trim().replace(whitespace, " ")
        if (cleaned.isEmpty() || cleaned.length > MAX_TITLE_LENGTH) return false
        return documentDao.updateTitle(id, cleaned) == 1
    }

    /** Persists a manual category override. */
    suspend fun updateCategory(id: String, category: DocumentCategory): Boolean =
        documentDao.updateCategory(id, category) == 1

    /** Updates the editable display title and manual category in one statement. */
    suspend fun updateDocument(id: String, newTitle: String, category: DocumentCategory): Boolean {
        val cleaned = newTitle.trim().replace(whitespace, " ")
        if (cleaned.isEmpty() || cleaned.length > MAX_TITLE_LENGTH) return false
        return documentDao.updateMetadata(id, cleaned, category) == 1
    }

    /** Records a viewer open without changing the document's title or category. */
    suspend fun markOpened(id: String, openedAt: Long = clock()): Boolean =
        documentDao.markOpened(id, openedAt) == 1

    /**
     * Deletes the library row and the private file directory. Returns true when the row existed
     * and was removed; file cleanup is best-effort (failures leave an orphan for a later sweep).
     */
    suspend fun deleteDocument(id: String): Boolean {
        val document = documentDao.getById(id) ?: return false
        val removed = documentDao.deleteById(id)
        if (removed == 0) return false
        documentStore.deleteDocument(document.id)
        return true
    }

    fun currentTimeMillis(): Long = clock()

    companion object {
        const val MAX_TITLE_LENGTH = 200
    }
}
