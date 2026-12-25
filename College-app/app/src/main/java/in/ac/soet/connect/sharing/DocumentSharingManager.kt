package `in`.ac.soet.connect.sharing

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.documents.LibraryDocument
import `in`.ac.soet.connect.viewer.ViewerMime

/**
 * Android Sharesheet / "Open with" integration backed by a non-exported [FileProvider].
 *
 * Only `content://` URIs are created, only temporary read grants are attached, and only the
 * document title/subject plus the file stream leave the app (never private filesystem paths or
 * source metadata). Works generically with WhatsApp, Gmail, Bluetooth, Drive and any other app
 * registered for the document's MIME type.
 */
class DocumentSharingManager(
    private val documentsDir: File,
    private val stagingDir: File,
) {

    sealed interface Result {
        data object Launched : Result
        data object FileUnavailable : Result
        data object NoAppAvailable : Result
    }

    fun share(context: Context, document: LibraryDocument, file: File?): Result {
        val uri = contentUri(context, document, file) ?: return Result.FileUnavailable
        val mime = ViewerMime.forSharing(document.fileName, document.mimeType)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, document.title)
            putExtra(Intent.EXTRA_TITLE, document.title)
            clipData = ClipData.newUri(context.contentResolver, document.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, context.getString(R.string.share_chooser_title)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = sendIntent.clipData
        }
        return launchChooser(context, chooser)
    }

    fun openWith(context: Context, document: LibraryDocument, file: File?): Result {
        val uri = contentUri(context, document, file) ?: return Result.FileUnavailable
        val mime = ViewerMime.forSharing(document.fileName, document.mimeType)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            clipData = ClipData.newUri(context.contentResolver, document.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            viewIntent,
            context.getString(R.string.open_with_chooser_title),
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = viewIntent.clipData
        }
        return launchChooser(context, chooser)
    }

    private fun contentUri(context: Context, document: LibraryDocument, file: File?): Uri? {
        if (file == null) return null
        if (!ShareFilePolicy.isShareableDocument(
                file = file,
                documentsDir = documentsDir,
                stagingDir = stagingDir,
                documentId = document.id,
                fileName = document.fileName,
            )
        ) {
            return null
        }
        return try {
            FileProvider.getUriForFile(context, authority(context), file)
        } catch (_: Exception) {
            null
        }
    }

    private fun launchChooser(context: Context, chooser: Intent): Result {
        val launchIntent = Intent(chooser)
        if (context !is Activity) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(launchIntent)
            Result.Launched
        } catch (_: ActivityNotFoundException) {
            Result.NoAppAvailable
        } catch (_: SecurityException) {
            Result.NoAppAvailable
        }
    }

    companion object {
        const val AUTHORITY_SUFFIX = ".fileprovider"

        fun authority(context: Context): String =
            context.applicationContext.packageName + AUTHORITY_SUFFIX
    }
}
