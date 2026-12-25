package `in`.ac.soet.connect.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import `in`.ac.soet.connect.documents.DocumentCategory

@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY acquired_at DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getById(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(document: DocumentEntity)

    @Update
    suspend fun update(document: DocumentEntity)

    @Delete
    suspend fun delete(document: DocumentEntity)

    @Query("UPDATE documents SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String): Int

    @Query("UPDATE documents SET category = :category WHERE id = :id")
    suspend fun updateCategory(id: String, category: DocumentCategory): Int

    @Query("UPDATE documents SET title = :title, category = :category WHERE id = :id")
    suspend fun updateMetadata(id: String, title: String, category: DocumentCategory): Int

    /** Records that the offline viewer opened this document. */
    @Query(
        "UPDATE documents SET last_opened_at = :openedAt, open_count = open_count + 1 " +
            "WHERE id = :id",
    )
    suspend fun markOpened(id: String, openedAt: Long): Int

    /** Deletes the library row; download history keeps its snapshot via FK ON DELETE SET NULL. */
    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
