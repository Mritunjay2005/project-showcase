package `in`.ac.soet.connect.documents

import android.content.ContentResolver
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.InputStream

/** Metadata reported by a Storage Access Framework document provider. */
data class ImportDocumentMetadata(
    val displayName: String? = null,
    val sizeBytes: Long? = null,
    val mimeType: String? = null,
    val lastModified: Long? = null,
    val sourceUri: String? = null,
    val providerAuthority: String? = null,
    val providerLabel: String? = null,
)

/**
 * Abstraction over the Android document provider so the import pipeline can be unit-tested on the
 * JVM. Production uses [ContentResolverImportSource]; tests supply an in-memory implementation.
 */
interface ImportSource {

    fun readMetadata(sourceKey: String): ImportDocumentMetadata

    fun openInputStream(sourceKey: String): InputStream?
}

/** Friendly labels for common SAF providers; unknown providers fall back to their authority. */
object ImportProviderLabels {

    private val knownAuthorities = mapOf(
        "com.android.providers.downloads.documents" to "Downloads",
        "com.android.externalstorage.documents" to "Device storage",
        "com.android.providers.media.documents" to "Media",
        "com.android.providers.media.module" to "Media",
        "com.google.android.apps.docs.storage" to "Google Drive",
        "com.google.android.apps.docs.storage.legacy" to "Google Drive",
    )

    fun friendly(authority: String?): String? {
        val normalized = authority?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return knownAuthorities[normalized] ?: normalized
    }

    fun displayLabel(providerLabel: String?, authority: String?): String? =
        providerLabel?.trim()?.takeIf { it.isNotEmpty() } ?: friendly(authority)
}

/**
 * Reads metadata and bytes from a SAF `content://` URI. No persistable URI permission is requested;
 * the caller copies the stream immediately while the temporary grant is still valid.
 */
class ContentResolverImportSource(
    private val contentResolver: ContentResolver,
    private val packageManager: PackageManager,
) : ImportSource {

    override fun readMetadata(sourceKey: String): ImportDocumentMetadata {
        val uri = runCatching { sourceKey.toUri() }.getOrNull()
            ?: return ImportDocumentMetadata(sourceUri = sourceKey)
        var displayName: String? = null
        var sizeBytes: Long? = null
        queryColumns(
            uri = uri,
            columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        ) { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                displayName = cursor.getString(nameIndex)
            }
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                sizeBytes = cursor.getLong(sizeIndex)
            }
        }

        var lastModified: Long? = null
        var documentMime: String? = null
        queryColumns(
            uri = uri,
            columns = arrayOf(
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
        ) { cursor ->
            val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                lastModified = cursor.getLong(modifiedIndex)
            }
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            if (mimeIndex >= 0 && !cursor.isNull(mimeIndex)) {
                documentMime = cursor.getString(mimeIndex)
            }
        }

        val declaredMime = runCatching { contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: documentMime
        val authority = uri.authority?.takeIf { it.isNotBlank() }
        val providerLabel = authority?.let { providerAuthority ->
            runCatching {
                packageManager.resolveContentProvider(providerAuthority, 0)
                    ?.loadLabel(packageManager)
                    ?.toString()
            }.getOrNull()
        }
        return ImportDocumentMetadata(
            displayName = displayName,
            sizeBytes = sizeBytes?.takeIf { it >= 0L },
            mimeType = declaredMime,
            lastModified = lastModified?.takeIf { it >= 0L },
            sourceUri = sourceKey,
            providerAuthority = authority,
            providerLabel = ImportProviderLabels.displayLabel(providerLabel, authority),
        )
    }

    override fun openInputStream(sourceKey: String): InputStream? {
        val uri = runCatching { sourceKey.toUri() }.getOrNull() ?: return null
        return runCatching { contentResolver.openInputStream(uri) }.getOrNull()
    }

    private fun queryColumns(
        uri: Uri,
        columns: Array<String>,
        onCursor: (Cursor) -> Unit,
    ) {
        runCatching {
            contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    onCursor(cursor)
                }
            }
        }
    }
}
