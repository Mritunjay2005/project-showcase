package `in`.ac.soet.connect.viewer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException

/**
 * Hardened, bounded XML and ZIP-entry helpers for untrusted Office/OpenDocument files.
 * DOCTYPE declarations and external entities are disabled to prevent XXE and entity-expansion
 * tricks; every archive entry is read with a hard byte limit.
 */
internal object XmlSupport {

    private const val BUFFER_BYTES = 16 * 1024

    fun parse(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isExpandEntityReferences = false
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching {
            factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
        }
        runCatching {
            factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
        }
        runCatching {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        runCatching {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        val builder = try {
            factory.newDocumentBuilder()
        } catch (_: Exception) {
            throw ViewerParseException("XML parser unavailable")
        }
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        builder.setErrorHandler(
            object : ErrorHandler {
                override fun warning(exception: SAXParseException) = Unit

                override fun error(exception: SAXParseException) {
                    throw exception
                }

                override fun fatalError(exception: SAXParseException) {
                    throw exception
                }
            },
        )
        return try {
            builder.parse(ByteArrayInputStream(bytes))
        } catch (_: Exception) {
            throw ViewerParseException("Invalid XML document")
        }
    }

    fun readZipEntry(
        zip: ZipFile,
        name: String,
        maxBytes: Long = ViewerLimits.MAX_XML_BYTES,
    ): ByteArray {
        val entry = zip.getEntry(name) ?: throw ViewerParseException("Missing archive entry")
        return try {
            zip.getInputStream(entry).use { input -> readBounded(input, maxBytes) }
        } catch (error: ViewerParseException) {
            throw error
        } catch (_: Exception) {
            throw ViewerParseException("Could not read archive entry")
        }
    }

    fun readBounded(
        input: InputStream,
        maxBytes: Long,
        label: String = "Document part",
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) {
                throw ViewerParseException("$label is too large")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    /** Resolves a relationship target relative to a base directory inside a ZIP archive. */
    fun resolveZipPath(baseDir: String, target: String): String? {
        val raw = target.trim().replace('\\', '/')
        if (raw.isEmpty()) return null
        val combined = if (raw.startsWith('/')) raw.drop(1) else "$baseDir$raw"
        val segments = ArrayDeque<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        if (segments.isEmpty()) return null
        return segments.joinToString("/")
    }

    fun childElements(parent: Node): List<Element> {
        val result = mutableListOf<Element>()
        var child = parent.firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) result += child as Element
            child = child.nextSibling
        }
        return result
    }

    fun firstDescendant(parent: Node, localName: String): Element? {
        val stack = ArrayDeque<Node>()
        var child = parent.lastChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) stack.addLast(child)
            child = child.previousSibling
        }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            val element = node as Element
            if (localNameOf(element) == localName) return element
            var next = element.lastChild
            while (next != null) {
                if (next.nodeType == Node.ELEMENT_NODE) stack.addLast(next)
                next = next.previousSibling
            }
        }
        return null
    }

    fun localNameOf(element: Element): String = element.localName ?: element.nodeName.substringAfter(':')

    fun attr(element: Element, name: String): String? {
        if (!element.hasAttribute(name)) return null
        return element.getAttribute(name)
    }

    /** Reads an attribute by local name regardless of its namespace prefix (e.g. `text:c`). */
    fun attrByLocalName(element: Element, localName: String): String? {
        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            val attrLocal = attribute.localName ?: attribute.nodeName.substringAfter(':')
            if (attrLocal == localName) return attribute.nodeValue
        }
        return null
    }

    fun collectDescendantText(element: Element, localName: String): String {
        val builder = StringBuilder()
        val stack = ArrayDeque<Node>()
        var child = element.lastChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) stack.addLast(child)
            child = child.previousSibling
        }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            val el = node as Element
            if (localNameOf(el) == localName) {
                builder.append(el.textContent.orEmpty())
            } else {
                var next = el.lastChild
                while (next != null) {
                    if (next.nodeType == Node.ELEMENT_NODE) stack.addLast(next)
                    next = next.previousSibling
                }
            }
        }
        return builder.toString()
    }
}
