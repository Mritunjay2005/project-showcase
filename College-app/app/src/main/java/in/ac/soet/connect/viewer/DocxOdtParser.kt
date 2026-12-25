package `in`.ac.soet.connect.viewer

import java.io.File
import java.util.zip.ZipFile
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Bounded plain-text extraction for DOCX (`word/document.xml`) and ODT (`content.xml`) files.
 * Formatting, images, embedded objects and macros are ignored; only visible paragraph text,
 * tabs and line/paragraph breaks are emitted.
 */
object DocxOdtParser {

    fun extractDocx(file: File): ExtractedText {
        return try {
            ZipFile(file).use { zip ->
                val bytes = XmlSupport.readZipEntry(zip, "word/document.xml")
                val document = XmlSupport.parse(bytes)
                val root = document.documentElement ?: throw ViewerParseException("Invalid document")
                val output = BoundedTextBuilder()
                walkDocx(root, output)
                output.build()
            }
        } catch (error: ViewerParseException) {
            throw error
        } catch (_: Exception) {
            throw ViewerParseException("Invalid DOCX document")
        }
    }

    fun extractOdt(file: File): ExtractedText {
        return try {
            ZipFile(file).use { zip ->
                val bytes = XmlSupport.readZipEntry(zip, "content.xml", ViewerLimits.MAX_ZIP_TEXT_BYTES)
                val document = XmlSupport.parse(bytes)
                val root = document.documentElement ?: throw ViewerParseException("Invalid document")
                val body = XmlSupport.firstDescendant(root, "body") ?: root
                val output = BoundedTextBuilder()
                walkOdt(body, output)
                output.build()
            }
        } catch (error: ViewerParseException) {
            throw error
        } catch (_: Exception) {
            throw ViewerParseException("Invalid ODT document")
        }
    }

    private data class Frame(val node: Node, val exiting: Boolean)

    private fun walkDocx(root: Element, output: BoundedTextBuilder) {
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame(root, false))
        while (stack.isNotEmpty()) {
            val frame = stack.removeLast()
            val node = frame.node
            if (frame.exiting) {
                when (XmlSupport.localNameOf(node as Element)) {
                    "p", "tr" -> output.append('\n')
                    "tc" -> output.append('\t')
                }
                continue
            }
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val element = node as Element
            val name = XmlSupport.localNameOf(element)
            when (name) {
                "t" -> {
                    output.append(element.textContent.orEmpty())
                    continue
                }
                "tab" -> {
                    output.append('\t')
                    continue
                }
                "br", "cr" -> {
                    output.append('\n')
                    continue
                }
                "instrText", "delText", "commentReference", "footnoteReference", "endnoteReference" -> {
                    continue
                }
            }
            when (name) {
                "p", "tr", "tc" -> stack.addLast(Frame(element, true))
            }
            val children = XmlSupport.childElements(element)
            for (index in children.indices.reversed()) {
                stack.addLast(Frame(children[index], false))
            }
        }
    }

    private fun walkOdt(root: Element, output: BoundedTextBuilder) {
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame(root, false))
        while (stack.isNotEmpty()) {
            val frame = stack.removeLast()
            val node = frame.node
            if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
                if (!frame.exiting) {
                    val text = node.nodeValue.orEmpty()
                    if (!isStructuralWhitespace(node, text)) output.append(text)
                }
                continue
            }
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val element = node as Element
            val name = XmlSupport.localNameOf(element)
            if (frame.exiting) {
                when (name) {
                    "p", "h", "table-row" -> output.append('\n')
                    "table-cell" -> output.append('\t')
                }
                continue
            }
            when (name) {
                "annotation", "tracked-changes", "changed-region" -> continue
                "s" -> {
                    val count = XmlSupport.attrByLocalName(element, "c")
                        ?.toIntOrNull()
                        ?.coerceIn(1, 64) ?: 1
                    repeat(count) { output.append(' ') }
                    continue
                }
                "tab" -> {
                    output.append('\t')
                    continue
                }
                "line-break" -> {
                    output.append('\n')
                    continue
                }
            }
            when (name) {
                "p", "h", "table-row", "table-cell" -> stack.addLast(Frame(element, true))
            }
            var child = element.lastChild
            val childFrames = ArrayList<Frame>()
            while (child != null) {
                childFrames += Frame(child, false)
                child = child.previousSibling
            }
            for (childFrame in childFrames) {
                stack.addLast(childFrame)
            }
        }
    }

    /** Pretty-printed indentation between ODT block elements is not document content. */
    private fun isStructuralWhitespace(node: Node, text: String): Boolean {
        if (text.isNotBlank()) return false
        val parent = node.parentNode as? Element ?: return false
        return when (XmlSupport.localNameOf(parent)) {
            "p", "h", "span", "a", "link", "table-cell" -> false
            else -> true
        }
    }

    private class BoundedTextBuilder {
        private val builder = StringBuilder()
        private var truncated = false

        fun append(text: String) {
            if (text.isEmpty()) return
            val remaining = ViewerLimits.MAX_TEXT_CHARS - builder.length
            if (remaining <= 0) {
                truncated = true
                return
            }
            if (text.length > remaining) {
                builder.append(text, 0, remaining)
                truncated = true
            } else {
                builder.append(text)
            }
        }

        fun append(ch: Char) {
            val remaining = ViewerLimits.MAX_TEXT_CHARS - builder.length
            if (remaining <= 0) {
                truncated = true
                return
            }
            builder.append(ch)
        }

        fun build(): ExtractedText {
            val cleaned = builder.toString().trim()
            return ExtractedText(text = cleaned, truncated = truncated)
        }
    }
}
