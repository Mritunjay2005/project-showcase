package `in`.ac.soet.connect.database

import androidx.room.TypeConverter
import `in`.ac.soet.connect.documents.DocumentCategory
import `in`.ac.soet.connect.documents.DocumentOrigin
import `in`.ac.soet.connect.downloads.DownloadStatus

/** Room converters that persist enums by name. */
class Converters {

    @TypeConverter
    fun fromDocumentCategory(value: DocumentCategory): String = value.name

    @TypeConverter
    fun toDocumentCategory(value: String): DocumentCategory =
        runCatching { DocumentCategory.valueOf(value) }.getOrElse { _ ->
            // Defensive fallback for rows written with the pre-Batch-6 category names.
            when (value) {
                "NOTICE" -> DocumentCategory.NOTICES
                "EXAM" -> DocumentCategory.RESULTS
                "PORTAL" -> DocumentCategory.ACADEMIC_DOCUMENTS
                "IMPORTED" -> DocumentCategory.OTHER
                else -> DocumentCategory.OTHER
            }
        }

    @TypeConverter
    fun fromDocumentOrigin(value: DocumentOrigin): String = value.name

    @TypeConverter
    fun toDocumentOrigin(value: String): DocumentOrigin = DocumentOrigin.valueOf(value)

    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)
}
