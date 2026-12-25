package `in`.ac.soet.connect.viewer

import java.io.File
import java.util.zip.ZipFile
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Minimal read-only XLSX parser for the first worksheet. It reads `xl/workbook.xml`,
 * `xl/_rels/workbook.xml.rels`, optional `xl/sharedStrings.xml` and the first sheet XML using
 * bounded/hardened XML parsing. No macros, formulas, external links or embedded objects are
 * evaluated; cells are shown as their stored display text.
 */
object XlsxParser {

    private data class WorkbookInfo(
        val sheetName: String?,
        val sheetPath: String,
    )

    fun parse(file: File): SpreadsheetTable {
        return try {
            ZipFile(file).use { zip ->
                val workbook = readWorkbook(zip)
                val sharedStrings = readSharedStrings(zip)
                val sheetBytes = XmlSupport.readZipEntry(zip, workbook.sheetPath)
                val document = XmlSupport.parse(sheetBytes)
                parseSheet(document, sharedStrings, workbook.sheetName)
            }
        } catch (error: ViewerParseException) {
            throw error
        } catch (_: Exception) {
            throw ViewerParseException("Invalid spreadsheet")
        }
    }

    private fun readWorkbook(zip: ZipFile): WorkbookInfo {
        val bytes = XmlSupport.readZipEntry(zip, "xl/workbook.xml")
        val document = XmlSupport.parse(bytes)
        val sheet = XmlSupport.firstDescendant(document, "sheet")
            ?: throw ViewerParseException("Workbook has no sheets")
        val sheetName = XmlSupport.attr(sheet, "name")?.takeIf { it.isNotBlank() }
        val relationId = relationshipId(sheet)
        val relationships = readRelationships(zip)
        val target = relationId?.let { relationships[it] }
        val resolved = target?.let { XmlSupport.resolveZipPath("xl/", it) }
            ?: "xl/worksheets/sheet1.xml"
        if (zip.getEntry(resolved) == null) {
            throw ViewerParseException("Worksheet is missing")
        }
        return WorkbookInfo(sheetName = sheetName, sheetPath = resolved)
    }

    private fun relationshipId(sheet: Element): String? {
        val attributes = sheet.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            if (attribute.localName == "id" || attribute.nodeName.endsWith(":id")) {
                return attribute.nodeValue
            }
        }
        return null
    }

    private fun readRelationships(zip: ZipFile): Map<String, String> {
        if (zip.getEntry("xl/_rels/workbook.xml.rels") == null) return emptyMap()
        val bytes = XmlSupport.readZipEntry(zip, "xl/_rels/workbook.xml.rels")
        val document = XmlSupport.parse(bytes)
        val result = linkedMapOf<String, String>()
        val stack = ArrayDeque<Node>()
        var child = document.documentElement?.lastChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) stack.addLast(child)
            child = child.previousSibling
        }
        while (stack.isNotEmpty()) {
            val element = stack.removeLast() as Element
            if (XmlSupport.localNameOf(element) == "Relationship") {
                val id = XmlSupport.attr(element, "Id")
                val target = XmlSupport.attr(element, "Target")
                val mode = XmlSupport.attr(element, "TargetMode")
                if (!id.isNullOrBlank() && !target.isNullOrBlank() && !mode.equals("External", true)) {
                    result[id] = target
                }
            }
            var next = element.lastChild
            while (next != null) {
                if (next.nodeType == Node.ELEMENT_NODE) stack.addLast(next)
                next = next.previousSibling
            }
        }
        return result
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        if (zip.getEntry("xl/sharedStrings.xml") == null) return emptyList()
        val bytes = XmlSupport.readZipEntry(zip, "xl/sharedStrings.xml", ViewerLimits.MAX_ZIP_TEXT_BYTES)
        val document = XmlSupport.parse(bytes)
        val result = ArrayList<String>()
        var totalChars = 0
        val stack = ArrayDeque<Node>()
        var child = document.documentElement?.lastChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) stack.addLast(child)
            child = child.previousSibling
        }
        while (stack.isNotEmpty()) {
            val element = stack.removeLast() as Element
            if (XmlSupport.localNameOf(element) == "si") {
                if (result.size >= ViewerLimits.MAX_SHARED_STRINGS) {
                    throw ViewerParseException("Too many shared strings")
                }
                val text = XmlSupport.collectDescendantText(element, "t")
                totalChars += text.length
                if (totalChars > ViewerLimits.MAX_SHARED_STRING_CHARS) {
                    throw ViewerParseException("Shared strings are too large")
                }
                result += text
            } else {
                var next = element.lastChild
                while (next != null) {
                    if (next.nodeType == Node.ELEMENT_NODE) stack.addLast(next)
                    next = next.previousSibling
                }
            }
        }
        return result
    }

    private fun parseSheet(
        document: org.w3c.dom.Document,
        sharedStrings: List<String>,
        sheetName: String?,
    ): SpreadsheetTable {
        val sheetData = XmlSupport.firstDescendant(document, "sheetData")
            ?: throw ViewerParseException("Worksheet has no data")
        val rows = ArrayList<List<String>>()
        var truncated = false
        var maxColumns = 0
        for (rowElement in XmlSupport.childElements(sheetData)) {
            if (XmlSupport.localNameOf(rowElement) != "row") continue
            if (rows.size >= ViewerLimits.MAX_TABLE_ROWS) {
                truncated = true
                break
            }
            val cells = parseRow(rowElement, sharedStrings) { truncated = true }
            if (cells.size > maxColumns) maxColumns = cells.size
            rows += cells
        }
        if (maxColumns > ViewerLimits.MAX_TABLE_COLUMNS) {
            maxColumns = ViewerLimits.MAX_TABLE_COLUMNS
            truncated = true
        }
        val padded = rows.map { cells ->
            if (cells.size == maxColumns) {
                cells
            } else if (cells.size > maxColumns) {
                cells.take(maxColumns)
            } else {
                cells + List(maxColumns - cells.size) { "" }
            }
        }
        return SpreadsheetTable(sheetName = sheetName, rows = padded, truncated = truncated)
    }

    private fun parseRow(
        rowElement: Element,
        sharedStrings: List<String>,
        onTruncated: () -> Unit,
    ): List<String> {
        val cells = ArrayList<String>()
        var nextColumn = 0
        for (cellElement in XmlSupport.childElements(rowElement)) {
            if (XmlSupport.localNameOf(cellElement) != "c") continue
            val refColumn = columnIndex(XmlSupport.attr(cellElement, "r"))
            val column = refColumn ?: nextColumn
            nextColumn = column + 1
            if (column >= ViewerLimits.MAX_TABLE_COLUMNS) {
                onTruncated()
                continue
            }
            while (cells.size < column) cells += ""
            val value = cellValue(cellElement, sharedStrings, onTruncated)
            if (cells.size == column) {
                cells += value
            } else {
                cells[column] = value
            }
        }
        return cells
    }

    private fun cellValue(
        cell: Element,
        sharedStrings: List<String>,
        onTruncated: () -> Unit,
    ): String {
        val type = XmlSupport.attr(cell, "t")
        val raw = when (type) {
            "s" -> {
                val index = XmlSupport.firstDescendant(cell, "v")?.textContent?.trim()?.toIntOrNull()
                if (index != null && index in sharedStrings.indices) sharedStrings[index] else ""
            }
            "inlineStr" -> XmlSupport.collectDescendantText(cell, "t")
            "b" -> when (XmlSupport.firstDescendant(cell, "v")?.textContent?.trim()) {
                "1" -> "TRUE"
                "0" -> "FALSE"
                else -> ""
            }
            else -> {
                val value = XmlSupport.firstDescendant(cell, "v")?.textContent
                if (value != null) {
                    value
                } else if (type == null && XmlSupport.firstDescendant(cell, "is") != null) {
                    XmlSupport.collectDescendantText(cell, "t")
                } else {
                    ""
                }
            }
        }
        val cleaned = sanitizeCell(raw)
        if (cleaned.length > ViewerLimits.MAX_CELL_CHARS) {
            onTruncated()
            return cleaned.take(ViewerLimits.MAX_CELL_CHARS)
        }
        return cleaned
    }

    private fun sanitizeCell(raw: String): String {
        if (raw.isEmpty()) return ""
        var needsRewrite = false
        for (ch in raw) {
            if (ch == '\u0000' || (ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t')) {
                needsRewrite = true
                break
            }
        }
        if (!needsRewrite) return raw
        return buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch == '\u0000' -> Unit
                    ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t' -> append(' ')
                    else -> append(ch)
                }
            }
        }
    }

    private fun columnIndex(reference: String?): Int? {
        if (reference.isNullOrEmpty()) return null
        var column = 0
        var foundLetter = false
        for (ch in reference) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                foundLetter = true
                column = column * 26 + (upper - 'A' + 1)
                if (column > 16_384) return null
            } else {
                break
            }
        }
        return if (foundLetter) column - 1 else null
    }
}
