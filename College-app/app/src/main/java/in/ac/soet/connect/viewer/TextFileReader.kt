package `in`.ac.soet.connect.viewer

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.Charset

/** Result of reading a bounded byte range from a document. */
internal data class BoundedBytes(
    val bytes: ByteArray,
    val truncated: Boolean,
)

/** Result of decoding a plain-text document with safety limits applied. */
data class DecodedText(
    val text: String,
    val truncated: Boolean,
)

/**
 * Reads private document text for preview with a hard byte limit so a huge or hostile file cannot
 * exhaust memory. Supports UTF-8 (with/without BOM) and BOM-marked UTF-16.
 */
object TextFileReader {

    fun read(
        file: File,
        maxBytes: Long = ViewerLimits.MAX_TEXT_BYTES,
        maxChars: Int = ViewerLimits.MAX_TEXT_CHARS,
    ): DecodedText {
        val bounded = readBytes(file, maxBytes)
        val decoded = decode(bounded.bytes)
        val cleaned = sanitize(decoded)
        val text = if (cleaned.length > maxChars) cleaned.take(maxChars) else cleaned
        return DecodedText(text = text, truncated = bounded.truncated || cleaned.length > maxChars)
    }

    internal fun readBytes(file: File, maxBytes: Long): BoundedBytes {
        require(maxBytes >= 0L) { "maxBytes must be non-negative" }
        FileInputStream(file).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (total < maxBytes) {
                val wanted = minOf(buffer.size.toLong(), maxBytes - total).toInt()
                val read = input.read(buffer, 0, wanted)
                if (read < 0) break
                output.write(buffer, 0, read)
                total += read
            }
            val truncated = input.read() != -1
            return BoundedBytes(output.toByteArray(), truncated)
        }
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16LE"))
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16BE"))
            else -> String(bytes, Charsets.UTF_8)
        }
    }

    private fun sanitize(text: String): String {
        var needsRewrite = false
        for (ch in text) {
            if (ch == '\u0000' || (ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t')) {
                needsRewrite = true
                break
            }
        }
        if (!needsRewrite) return text.removePrefix("\uFEFF")
        return buildString(text.length) {
            for (ch in text) {
                when {
                    ch == '\uFEFF' -> Unit
                    ch == '\u0000' || (ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t') ->
                        append(' ')
                    else -> append(ch)
                }
            }
        }
    }
}
