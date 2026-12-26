package `in`.ac.soet.connect

import android.content.Context
import androidx.room.Room
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import `in`.ac.soet.connect.ads.LibraryAdSession
import `in`.ac.soet.connect.database.SoetDatabase
import `in`.ac.soet.connect.documents.ContentResolverImportSource
import `in`.ac.soet.connect.documents.DocumentRepository
import `in`.ac.soet.connect.documents.ImportManager
import `in`.ac.soet.connect.downloads.DownloadCoordinator
import `in`.ac.soet.connect.downloads.DownloadErrorCode
import `in`.ac.soet.connect.downloads.DownloadRepository
import `in`.ac.soet.connect.downloads.HttpFileDownloader
import `in`.ac.soet.connect.sharing.DocumentSharingManager
import `in`.ac.soet.connect.settings.StudentProfilePreferences
import `in`.ac.soet.connect.settings.ThemePreferences
import `in`.ac.soet.connect.storage.AppStorage
import `in`.ac.soet.connect.storage.DocumentStore

/**
 * Manual dependency container for the application process.
 *
 * Download scheduling uses WorkManager; all document bytes stay in app-private filesDir and all
 * metadata stays in Room.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val startedAt = System.currentTimeMillis()
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val storage: AppStorage = AppStorage(appContext)

    val themePreferences: ThemePreferences by lazy {
        ThemePreferences(appContext)
    }

    val studentProfilePreferences: StudentProfilePreferences by lazy {
        StudentProfilePreferences(appContext)
    }

    val database: SoetDatabase by lazy {
        Room.databaseBuilder(appContext, SoetDatabase::class.java, SoetDatabase.NAME)
            .addMigrations(SoetDatabase.MIGRATION_1_2, SoetDatabase.MIGRATION_2_3)
            .build()
    }

    val documentStore: DocumentStore by lazy {
        DocumentStore(
            documentsDir = storage.documentsDir,
            stagingDir = storage.stagingDir,
        )
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(database)
    }

    /** Memory-only; resets on a new app launch/process. */
    val libraryAdSession: LibraryAdSession = LibraryAdSession()

    val documentRepository: DocumentRepository by lazy {
        DocumentRepository(
            documentDao = database.documentDao(),
            documentStore = documentStore,
        )
    }

    val importManager: ImportManager by lazy {
        ImportManager(
            importSource = ContentResolverImportSource(
                contentResolver = appContext.contentResolver,
                packageManager = appContext.packageManager,
            ),
            documentRepository = documentRepository,
            documentStore = documentStore,
        )
    }

    val documentSharingManager: DocumentSharingManager by lazy {
        DocumentSharingManager(
            documentsDir = storage.documentsDir,
            stagingDir = storage.stagingDir,
        )
    }

    val httpFileDownloader: HttpFileDownloader by lazy {
        HttpFileDownloader()
    }

    val downloadCoordinator: DownloadCoordinator by lazy {
        DownloadCoordinator(
            workManager = WorkManager.getInstance(appContext),
            repository = downloadRepository,
            documentStore = documentStore,
        )
    }

    init {
        storage.ensureBaseDirectories()
        applicationScope.launch { reconcileDownloadsOnStartup() }
    }

    /**
     * Records left QUEUED/DOWNLOADING by a previous process are reconciled against WorkManager:
     * if the unique work is no longer active, mark the record FAILED(INTERRUPTED), delete its
     * staging file and sweep other inactive/stale staging files. Records created in this process
     * are skipped so a just-submitted download cannot race with startup reconciliation.
     */
    private suspend fun reconcileDownloadsOnStartup() {
        val repository = downloadRepository
        val store = documentStore
        val activeRecords = runCatching { repository.getActiveRecords() }.getOrElse { return }
        val activeIds = mutableSetOf<String>()
        val now = System.currentTimeMillis()
        val workManager = runCatching { WorkManager.getInstance(appContext) }.getOrNull()
            ?: return
        for (record in activeRecords) {
            if (record.updatedAt >= startedAt) {
                activeIds += record.id
                continue
            }
            val workInfos = runCatching {
                workManager.getWorkInfosForUniqueWork(DownloadCoordinator.workName(record.id)).get()
            }.getOrNull()
            if (workInfos == null) {
                // WorkManager state could not be read; keep the record untouched.
                activeIds += record.id
                continue
            }
            val stillScheduled = workInfos.any { info ->
                info.state == WorkInfo.State.ENQUEUED ||
                    info.state == WorkInfo.State.RUNNING ||
                    info.state == WorkInfo.State.BLOCKED
            }
            if (stillScheduled) {
                activeIds += record.id
            } else {
                runCatching {
                    repository.markFailed(record.id, DownloadErrorCode.INTERRUPTED, null, now)
                    store.deleteStaging(record.id)
                }
            }
        }
        runCatching { store.cleanupStaging(activeIds) }
    }
}
