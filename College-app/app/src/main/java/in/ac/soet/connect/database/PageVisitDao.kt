package `in`.ac.soet.connect.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PageVisitDao {

    @Query("SELECT * FROM page_visits ORDER BY visited_at DESC LIMIT 500")
    fun observeRecent(): Flow<List<PageVisitEntity>>

    @Insert
    suspend fun insert(visit: PageVisitEntity): Long

    @Query("DELETE FROM page_visits")
    suspend fun clear()
}
