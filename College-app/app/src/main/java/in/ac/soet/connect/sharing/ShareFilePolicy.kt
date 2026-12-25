package `in`.ac.soet.connect.sharing

import java.io.File

/**
 * Pure path policy for FileProvider sharing. Only existing, non-empty committed document files
 * under `documents/<documentId>/<fileName>` may be shared; staging files, hidden paths, arbitrary
 * directories and paths outside the documents root are always rejected.
 */
object ShareFilePolicy {

    fun isShareable(file: File, documentsDir: File, stagingDir: File): Boolean {
        return try {
            if (!file.isFile || file.length() <= 0L) return false
            val root = documentsDir.canonicalFile
            val canonical = file.canonicalFile
            val rootPrefix = root.path + File.separator
            if (!canonical.path.startsWith(rootPrefix)) return false

            val staging = stagingDir.canonicalFile
            val stagingPrefix = staging.path + File.separator
            if (canonical.path == staging.path || canonical.path.startsWith(stagingPrefix)) {
                return false
            }

            val relative = canonical.relativeTo(root).path
            val segments = relative.split(File.separatorChar).filter { it.isNotEmpty() }
            if (segments.size < 2) return false
            if (segments.any { it == "." || it == ".." || it.startsWith(".") }) return false
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isShareableDocument(
        file: File,
        documentsDir: File,
        stagingDir: File,
        documentId: String,
        fileName: String,
    ): Boolean {
        if (documentId.isBlank() || fileName.isBlank()) return false
        if (documentId == "." || documentId == ".." || documentId.startsWith(".")) return false
        if (fileName == "." || fileName == ".." || fileName.startsWith(".")) return false
        if (documentId.contains('/') || documentId.contains('\\') || fileName.contains('/') ||
            fileName.contains('\\')
        ) {
            return false
        }
        if (!isShareable(file, documentsDir, stagingDir)) return false
        return try {
            val root = documentsDir.canonicalFile
            val expected = File(File(root, documentId), fileName).canonicalFile
            if (!expected.path.startsWith(root.path + File.separator)) return false
            expected.path == file.canonicalFile.path
        } catch (_: Exception) {
            false
        }
    }
}
