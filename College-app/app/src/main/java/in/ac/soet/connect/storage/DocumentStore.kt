package `in`.ac.soet.connect.storage

import android.annotation.SuppressLint
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import `in`.ac.soet.connect.downloads.FREE_SPACE_RESERVE_BYTES

/** A committed file inside private internal storage. */
data class FinalizedDocument(
    val relativePath: String,
    val file: File,
    val sizeBytes: Long,
)

/**
 * Owns all file-system operations for private documents.
 *
 * Layout: documents/<documentId>/<fileName> for committed files and
 * documents/.staging/<recordId>.part for in-progress downloads.
 */
@SuppressLint("UsableSpace") // Conservative free-space check; clearable caches are not treated as available.
class DocumentStore(
    private val documentsDir: File,
    private val stagingDir: File,
    private val availableBytesProvider: () -> Long = { documentsDir.usableSpace },
) {

    fun ensureBaseDirectories() {
        documentsDir.mkdirs()
        stagingDir.mkdirs()
    }

    fun stagingFile(recordId: String): File {
        ensureBaseDirectories()
        return File(stagingDir, "${safeComponent(recordId)}.part")
    }

    fun deleteStaging(recordId: String): Boolean {
        val file = File(stagingDir, "${safeComponent(recordId)}.part")
        return !file.exists() || file.delete()
    }

    fun finalize(recordId: String, documentId: String, fileName: String): FinalizedDocument {
        ensureBaseDirectories()
        val staging = stagingFile(recordId)
        if (!staging.isFile || staging.length() <= 0L) {
            throw IOException("Staging file is missing or empty")
        }
        if (!isSafeFileName(fileName)) {
            throw IOException("Invalid file name")
        }
        val safeDocumentId = safeComponent(documentId)
        val docDir = File(documentsDir, safeDocumentId)
        if (!isInside(docDir, documentsDir) || docDir == documentsDir) {
            throw IOException("Invalid document directory")
        }
        // Never merge into a pre-existing document directory. Document IDs are UUIDs, so an
        // existing directory indicates a collision or leftover that must not be overwritten.
        if (docDir.exists()) {
            throw IOException("Document directory already exists")
        }
        if (!docDir.mkdirs()) {
            throw IOException("Could not create document directory")
        }
        val target = File(docDir, fileName)
        if (!isInside(target, docDir)) {
            deleteRecursively(docDir)
            throw IOException("Invalid file name")
        }
        try {
            moveAtomically(staging, target)
        } catch (error: Exception) {
            deleteRecursively(docDir)
            if (error is IOException) throw error
            throw IOException("Could not finalize document", error)
        }
        return FinalizedDocument(
            relativePath = "$safeDocumentId/$fileName",
            file = target,
            sizeBytes = target.length(),
        )
    }

    fun resolve(relativePath: String): File? {
        val candidate = File(documentsDir, relativePath)
        if (!isInside(candidate, documentsDir)) return null
        val canonical = try {
            candidate.canonicalFile
        } catch (_: IOException) {
            return null
        }
        val root = try {
            documentsDir.canonicalFile
        } catch (_: IOException) {
            return null
        }
        if (!canonical.path.startsWith(root.path + File.separator)) return null
        if (canonical.path.startsWith(File(stagingDir, "").canonicalPath)) return null
        return candidate
    }

    fun deleteDocument(documentId: String): Boolean {
        val safeId = try {
            safeComponent(documentId)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val dir = File(documentsDir, safeId)
        if (!isInside(dir, documentsDir) || dir == documentsDir) return false
        return deleteRecursively(dir)
    }

    fun exists(relativePath: String): Boolean = resolve(relativePath)?.isFile == true

    fun availableBytes(): Long = availableBytesProvider()

    fun hasSpaceFor(requiredBytes: Long): Boolean =
        requiredBytes >= 0 && availableBytes() - FREE_SPACE_RESERVE_BYTES >= requiredBytes

    fun usageBytes(): Long {
        val stagingPrefix = try {
            stagingDir.canonicalPath
        } catch (_: IOException) {
            return 0L
        }
        if (!documentsDir.exists()) return 0L
        return documentsDir.walkTopDown()
            .onEnter { dir ->
                try {
                    !dir.canonicalPath.startsWith(stagingPrefix)
                } catch (_: IOException) {
                    false
                }
            }
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    fun cleanupStaging(
        activeRecordIds: Set<String>,
        olderThanMs: Long = 24L * 60L * 60L * 1000L,
        now: Long = System.currentTimeMillis(),
    ): Int {
        if (!stagingDir.isDirectory) return 0
        var deleted = 0
        stagingDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val recordId = file.name.removeSuffix(".part")
            val inactive = recordId !in activeRecordIds
            val stale = now - file.lastModified() > olderThanMs
            if (inactive || stale) {
                if (file.delete()) deleted++
            }
        }
        return deleted
    }

    private fun safeComponent(value: String): String {
        require(value.isNotBlank() && value.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' } &&
            value != "." && value != "..") { "Unsafe storage identifier" }
        return value
    }

    private fun isSafeFileName(value: String): Boolean {
        if (value.isBlank() || value.length > MAX_FILE_NAME_LENGTH) return false
        if (value == "." || value == ".." || value.startsWith(".")) return false
        return value.none { it == '/' || it == '\\' || it.isISOControl() }
    }

    private fun isInside(file: File, parent: File): Boolean {
        return try {
            val parentPath = parent.canonicalFile.path + File.separator
            file.canonicalFile.path.startsWith(parentPath)
        } catch (_: IOException) {
            false
        }
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath())
        } catch (_: UnsupportedOperationException) {
            if (!source.renameTo(target)) {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
        if (!target.isFile) {
            throw IOException("File move did not produce a file")
        }
    }

    private fun deleteRecursively(file: File): Boolean {
        if (!file.exists()) return true
        return file.deleteRecursively()
    }

    private companion object {
        const val MAX_FILE_NAME_LENGTH = 255
    }
}
