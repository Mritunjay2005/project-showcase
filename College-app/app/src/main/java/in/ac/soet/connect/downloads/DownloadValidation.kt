package `in`.ac.soet.connect.downloads

import java.io.File
import java.net.URLDecoder
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipFile

/** RFC 6266 / RFC 5987 Content-Disposition filename parser. */
object ContentDispositionParser {

    fun fileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val params = parseParameters(header)
        val extended = params.lastOrNull { it.first == "filename*" }?.second
        val plain = params.lastOrNull { it.first == "filename" }?.second
        return extended?.let(::decodeExtended)
            ?.takeIf { it.isNotBlank() }
            ?: plain?.let(::unquote)
                ?.takeIf { it.isNotBlank() }
    }

    private fun parseParameters(header: String): List<Pair<String, String>> {
        val segments = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var escaped = false
        for (ch in header) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' && inQuotes -> {
                    current.append(ch)
                    escaped = true
                }
                ch == '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                ch == ';' && !inQuotes -> {
                    segments += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) segments += current.toString()
        return segments.drop(1).mapNotNull { segment ->
            val eq = segment.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = segment.substring(0, eq).trim().lowercase(Locale.ROOT)
            val value = segment.substring(eq + 1).trim()
            name to value
        }
    }

    private fun unquote(value: String): String {
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            val inner = value.substring(1, value.length - 1)
            val out = StringBuilder(inner.length)
            var i = 0
            while (i < inner.length) {
                val ch = inner[i]
                if (ch == '\\' && i + 1 < inner.length) {
                    out.append(inner[i + 1])
                    i += 2
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }
        return value
    }

    private fun decodeExtended(value: String): String? {
        val raw = unquote(value)
        val first = raw.indexOf('\'')
        val second = if (first >= 0) raw.indexOf('\'', first + 1) else -1
        if (first < 0 || second < 0) return null
        val charsetName = raw.substring(0, first).trim()
        val encoded = raw.substring(second + 1)
        val charset = try {
            if (charsetName.isEmpty()) Charsets.UTF_8 else Charset.forName(charsetName)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        return try {
            // URLDecoder treats '+' as space; RFC 5987 does not, so protect literal plus signs.
            URLDecoder.decode(encoded.replace("+", "%2B"), charset.name())
        } catch (_: Exception) {
            null
        }
    }
}

/** Cross-platform safe file name helpers. */
object FileNames {

    private const val MAX_FILE_NAME_LENGTH = 120
    private val whitespace = Regex("\\s+")
    private val illegalChars = Regex("[<>:\"|?*]")
    private val reservedNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    fun sanitize(raw: String?, fallback: String = "document"): String {
        val fallbackClean = fallback.ifBlank { "document" }
        if (raw.isNullOrBlank()) return fallbackClean
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
        // Never allow a filename to carry a path; use its leaf name.
        var name = normalized.substringAfterLast('/').substringAfterLast('\\')
        name = name.filterNot { it.isISOControl() }
        name = illegalChars.replace(name, "_")
        name = whitespace.replace(name, " ").trim { it == ' ' || it == '.' }
        if (name.isEmpty()) return fallbackClean

        val ext = extensionOf(name)
        val originalExt = if (ext.isEmpty()) "" else name.substringAfterLast('.')
        var base = (if (ext.isEmpty()) name else name.dropLast(originalExt.length + 1))
            .trimEnd { it == '_' || it == ' ' || it == '.' }
        if (base.isEmpty()) return fallbackClean
        name = if (originalExt.isEmpty()) base else "$base.$originalExt"
        if (base.uppercase(Locale.ROOT) in reservedNames) {
            name = "_$name"
        }
        if (name.length > MAX_FILE_NAME_LENGTH) {
            val extension = if (ext.isEmpty()) "" else ".${name.substringAfterLast('.')}"
            val availableBase = MAX_FILE_NAME_LENGTH - extension.length
            val truncatedBase = if (availableBase > 0) {
                name.dropLast(extension.length).take(availableBase).trimEnd { it == ' ' || it == '.' }
            } else {
                ""
            }
            name = if (truncatedBase.isEmpty()) name.take(MAX_FILE_NAME_LENGTH) else truncatedBase + extension
        }
        name = name.trim { it == ' ' || it == '.' }
        return name.ifEmpty { fallbackClean }
    }

    fun extensionOf(fileName: String): String {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = leaf.lastIndexOf('.')
        if (dot <= 0 || dot == leaf.length - 1) return ""
        return leaf.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun appendExtension(fileName: String, extension: String): String {
        val ext = extension.trim().trimStart('.').lowercase(Locale.ROOT)
        if (ext.isEmpty()) return sanitize(fileName)
        val sanitized = sanitize(fileName)
        val existing = extensionOf(sanitized)
        if (existing == ext) {
            val originalExt = sanitized.substringAfterLast('.')
            return if (originalExt == ext) sanitized else sanitized.dropLast(originalExt.length) + ext
        }
        return sanitize("$sanitized.$ext")
    }
}

/** MIME/extension allowlist for document downloads. */
object MimeTypes {

    const val OCTET_STREAM = "application/octet-stream"

    private val extensionToMime = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "csv" to "text/csv",
        "txt" to "text/plain",
        "rtf" to "application/rtf",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "epub" to "application/epub+zip",
        "zip" to "application/zip",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
    )

    private val mimeToExtension = mapOf(
        "application/pdf" to "pdf",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "text/csv" to "csv",
        "application/csv" to "csv",
        "text/plain" to "txt",
        "application/rtf" to "rtf",
        "text/rtf" to "rtf",
        "application/vnd.oasis.opendocument.text" to "odt",
        "application/vnd.oasis.opendocument.spreadsheet" to "ods",
        "application/vnd.oasis.opendocument.presentation" to "odp",
        "application/epub+zip" to "epub",
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/bmp" to "bmp",
    )

    val allowedExtensions: Set<String> = extensionToMime.keys

    fun normalize(mime: String?): String? =
        mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

    fun isHtmlMime(mime: String?): Boolean {
        val normalized = normalize(mime) ?: return false
        return normalized == "text/html" || normalized == "application/xhtml+xml"
    }

    fun isBlockedContentMime(mime: String?): Boolean {
        val normalized = normalize(mime) ?: return false
        return normalized == "application/json" ||
            normalized == "application/xml" ||
            normalized == "text/xml" ||
            normalized == "image/svg+xml"
    }

    fun mimeForExtension(extension: String): String? =
        extensionToMime[extension.lowercase(Locale.ROOT)]

    fun extensionForMime(mime: String?): String? {
        val normalized = normalize(mime) ?: return null
        return mimeToExtension[normalized]
    }
}

enum class MagicKind {
    PDF,
    PNG,
    JPEG,
    GIF,
    WEBP,
    BMP,
    ZIP,
    OLE,
    RTF,
    TEXT,
    HTML,
    UNKNOWN,
}

/** Small, dependency-free magic-byte/text sniffing for download validation. */
object MagicBytes {

    private const val SAMPLE_BYTES = 4096

    fun sniff(file: File): MagicKind {
        val sample = ByteArray(SAMPLE_BYTES)
        val count = file.inputStream().use { input ->
            var offset = 0
            while (offset < sample.size) {
                val read = input.read(sample, offset, sample.size - offset)
                if (read <= 0) break
                offset += read
            }
            offset
        }
        return sniff(sample, count)
    }

    fun sniff(bytes: ByteArray, length: Int = bytes.size): MagicKind {
        if (length <= 0) return MagicKind.UNKNOWN
        if (startsWith(bytes, length, "%PDF-".toByteArray(Charsets.US_ASCII))) return MagicKind.PDF
        if (startsWith(bytes, length, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))) {
            return MagicKind.PNG
        }
        if (startsWith(bytes, length, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))) {
            return MagicKind.JPEG
        }
        if (startsWith(bytes, length, "GIF87a".toByteArray(Charsets.US_ASCII)) ||
            startsWith(bytes, length, "GIF89a".toByteArray(Charsets.US_ASCII))
        ) {
            return MagicKind.GIF
        }
        if (startsWith(bytes, length, "RIFF".toByteArray(Charsets.US_ASCII)) &&
            length >= 12 &&
            matches(bytes, 8, "WEBP".toByteArray(Charsets.US_ASCII))
        ) {
            return MagicKind.WEBP
        }
        if (startsWith(bytes, length, "BM".toByteArray(Charsets.US_ASCII)) && length >= 14) {
            return MagicKind.BMP
        }
        if (startsWith(bytes, length, byteArrayOf(0x50, 0x4B, 0x03, 0x04)) ||
            startsWith(bytes, length, byteArrayOf(0x50, 0x4B, 0x05, 0x06)) ||
            startsWith(bytes, length, byteArrayOf(0x50, 0x4B, 0x07, 0x08))
        ) {
            return MagicKind.ZIP
        }
        val ole = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
        )
        if (startsWith(bytes, length, ole)) return MagicKind.OLE

        var start = 0
        if (length >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3
        }
        while (start < length && isWhitespace(bytes[start])) start++
        if (start >= length) return MagicKind.UNKNOWN
        if (matchesAsciiIgnoreCase(bytes, start, length, "{\\rtf")) return MagicKind.RTF
        if (bytes[start] == '<'.code.toByte()) return MagicKind.HTML

        var hasNull = false
        for (i in 0 until length) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) {
                hasNull = true
                break
            }
            if (b < 0x09 || (b in 0x0E..0x1F) || b == 0x7F) {
                return MagicKind.UNKNOWN
            }
        }
        return if (hasNull) MagicKind.UNKNOWN else MagicKind.TEXT
    }

    private fun isWhitespace(byte: Byte): Boolean {
        val b = byte.toInt() and 0xFF
        return b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D || b == 0x0C
    }

    private fun startsWith(bytes: ByteArray, length: Int, prefix: ByteArray): Boolean =
        length >= prefix.size && matches(bytes, 0, prefix)

    private fun matches(bytes: ByteArray, offset: Int, expected: ByteArray): Boolean {
        if (offset + expected.size > bytes.size) return false
        for (i in expected.indices) {
            if (bytes[offset + i] != expected[i]) return false
        }
        return true
    }

    private fun matchesAsciiIgnoreCase(bytes: ByteArray, offset: Int, length: Int, text: String): Boolean {
        if (offset + text.length > length) return false
        for (i in text.indices) {
            val actual = (bytes[offset + i].toInt() and 0xFF).toChar().lowercaseChar()
            if (actual != text[i].lowercaseChar()) return false
        }
        return true
    }
}

/** Validates a completed staging file against its extension, MIME and magic bytes. */
object DownloadValidator {

    fun validate(
        file: File,
        declaredMime: String?,
        provisionalFileName: String?,
    ): ValidatedDownload {
        val size = file.length()
        if (size <= 0) throw DownloadException(DownloadErrorCode.EMPTY_FILE)
        if (size > MAX_DOCUMENT_BYTES) throw DownloadException(DownloadErrorCode.TOO_LARGE)

        val normalizedMime = MimeTypes.normalize(declaredMime)
        if (MimeTypes.isHtmlMime(normalizedMime)) {
            throw DownloadException(DownloadErrorCode.UNEXPECTED_HTML)
        }
        if (MimeTypes.isBlockedContentMime(normalizedMime)) {
            throw DownloadException(DownloadErrorCode.UNEXPECTED_CONTENT)
        }

        val kind = MagicBytes.sniff(file)
        if (kind == MagicKind.HTML) {
            throw DownloadException(DownloadErrorCode.UNEXPECTED_HTML)
        }

        val sanitized = FileNames.sanitize(provisionalFileName)
        var extension = FileNames.extensionOf(sanitized)
        var finalName = sanitized
        if (extension !in MimeTypes.allowedExtensions) {
            val inferred = MimeTypes.extensionForMime(normalizedMime) ?: extensionForMagic(kind)
                ?: throw DownloadException(DownloadErrorCode.UNSUPPORTED_TYPE)
            finalName = FileNames.appendExtension(sanitized, inferred)
            extension = inferred
        }
        val mimeType = MimeTypes.mimeForExtension(extension)
            ?: throw DownloadException(DownloadErrorCode.UNSUPPORTED_TYPE)

        if (!matchesExtension(extension, kind, file)) {
            throw DownloadException(DownloadErrorCode.INVALID_FILE)
        }
        return ValidatedDownload(fileName = finalName, mimeType = mimeType)
    }

    private fun extensionForMagic(kind: MagicKind): String? = when (kind) {
        MagicKind.PDF -> "pdf"
        MagicKind.PNG -> "png"
        MagicKind.JPEG -> "jpg"
        MagicKind.GIF -> "gif"
        MagicKind.WEBP -> "webp"
        MagicKind.BMP -> "bmp"
        MagicKind.ZIP -> "zip"
        MagicKind.RTF -> "rtf"
        else -> null
    }

    private fun matchesExtension(extension: String, kind: MagicKind, file: File): Boolean = when (extension) {
        "pdf" -> kind == MagicKind.PDF
        "doc", "xls", "ppt" -> kind == MagicKind.OLE
        "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub" -> kind == MagicKind.ZIP && zipStructureMatches(file, extension)
        "zip" -> kind == MagicKind.ZIP
        "csv", "txt" -> kind == MagicKind.TEXT
        "rtf" -> kind == MagicKind.RTF
        "png" -> kind == MagicKind.PNG
        "jpg", "jpeg" -> kind == MagicKind.JPEG
        "gif" -> kind == MagicKind.GIF
        "webp" -> kind == MagicKind.WEBP
        "bmp" -> kind == MagicKind.BMP
        else -> false
    }

    private fun zipStructureMatches(file: File, extension: String): Boolean {
        return try {
            ZipFile(file).use { zip ->
                when (extension) {
                    "docx" -> zip.getEntry("word/document.xml") != null
                    "xlsx" -> zip.getEntry("xl/workbook.xml") != null
                    "pptx" -> zip.getEntry("ppt/presentation.xml") != null
                    "odt", "ods", "odp" -> zip.getEntry("mimetype") != null || zip.getEntry("content.xml") != null
                    "epub" -> zip.getEntry("META-INF/container.xml") != null || zip.getEntry("mimetype") != null
                    else -> false
                }
            }
        } catch (_: Exception) {
            false
        }
    }
}
