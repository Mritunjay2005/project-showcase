package `in`.ac.soet.connect.storage

import android.content.Context
import java.io.File

/**
 * App-private directory layout for document content.
 *
 * Nothing here lives on external/shared storage, so no storage permission is needed.
 */
class AppStorage(context: Context) {

    private val filesDir: File = context.applicationContext.filesDir

    /** Committed documents, one sub-directory per document. */
    val documentsDir: File = File(filesDir, "documents")

    /** In-progress downloads/imports; never exposed for sharing. */
    val stagingDir: File = File(documentsDir, ".staging")

    fun ensureBaseDirectories() {
        documentsDir.mkdirs()
        stagingDir.mkdirs()
    }
}
