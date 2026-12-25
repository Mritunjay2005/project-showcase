package `in`.ac.soet.connect.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database (schema v3).
 *
 * The exported schemas live in app/schemas. Schema changes require a Room
 * migration; destructive migrations are not allowed.
 *
 * v2 normalizes stored category names written with the pre-Batch-6 category enum
 * (`NOTICE`, `EXAM`, `PORTAL`, `IMPORTED`) to the current [DocumentCategory] names.
 * v3 adds nullable import metadata/source columns to `documents` for SAF imports.
 */
@Database(
    entities = [
        DocumentEntity::class,
        DownloadRecordEntity::class,
        PageVisitEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SoetDatabase : RoomDatabase() {

    abstract fun documentDao(): DocumentDao

    abstract fun downloadRecordDao(): DownloadRecordDao

    abstract fun pageVisitDao(): PageVisitDao

    companion object {
        const val NAME = "soet-connect.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE documents SET category = CASE category
                        WHEN 'NOTICE' THEN 'NOTICES'
                        WHEN 'EXAM' THEN 'RESULTS'
                        WHEN 'PORTAL' THEN 'ACADEMIC_DOCUMENTS'
                        WHEN 'IMPORTED' THEN 'OTHER'
                        ELSE category
                    END
                    WHERE category IN ('NOTICE', 'EXAM', 'PORTAL', 'IMPORTED')
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN import_source_uri TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN import_provider TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN import_provider_label TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN import_display_name TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN import_last_modified INTEGER")
            }
        }
    }
}
