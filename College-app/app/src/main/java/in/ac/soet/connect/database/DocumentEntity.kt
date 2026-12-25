package `in`.ac.soet.connect.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import `in`.ac.soet.connect.documents.DocumentCategory
import `in`.ac.soet.connect.documents.DocumentOrigin

@Entity(
    tableName = "documents",
    indices = [
        Index(value = ["sha256"], unique = true),
        Index("acquired_at"),
        Index("category"),
        Index("source_url"),
    ],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val sha256: String,
    val origin: DocumentOrigin,
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    @ColumnInfo(name = "source_page_url") val sourcePageUrl: String?,
    @ColumnInfo(name = "source_page_title") val sourcePageTitle: String?,
    @ColumnInfo(name = "source_host") val sourceHost: String?,
    val category: DocumentCategory,
    @ColumnInfo(name = "acquired_at") val acquiredAt: Long,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long?,
    @ColumnInfo(name = "open_count") val openCount: Int,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "import_source_uri") val importSourceUri: String? = null,
    @ColumnInfo(name = "import_provider") val importProvider: String? = null,
    @ColumnInfo(name = "import_provider_label") val importProviderLabel: String? = null,
    @ColumnInfo(name = "import_display_name") val importDisplayName: String? = null,
    @ColumnInfo(name = "import_last_modified") val importLastModified: Long? = null,
)
