package `in`.ac.soet.connect.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "page_visits",
    indices = [Index("visited_at")],
)
data class PageVisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val title: String?,
    @ColumnInfo(name = "visited_at") val visitedAt: Long,
)
