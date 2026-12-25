package `in`.ac.soet.connect.viewer

import java.io.File

/**
 * RFC 4180-style CSV parser with lenient handling of malformed quotes. Output is bounded by
 * [ViewerLimits.MAX_TABLE_ROWS] and [ViewerLimits.MAX_TABLE_COLUMNS]; the first row is treated as
 * a header by the UI.
 */
object CsvParser {

    fun parse(file: File): SpreadsheetTable {
        val decoded = TextFileReader.read(file)
        return parseText(decoded.text, decoded.truncated)
    }

    fun parseText(
        text: String,
        inputTruncated: Boolean = false,
        maxRows: Int = ViewerLimits.MAX_TABLE_ROWS,
        maxColumns: Int = ViewerLimits.MAX_TABLE_COLUMNS,
        maxCellChars: Int = ViewerLimits.MAX_CELL_CHARS,
    ): SpreadsheetTable {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var truncated = inputTruncated

        fun finishField() {
            if (row.size < maxColumns) {
                row.add(field.toString())
            } else {
                truncated = true
            }
            field.clear()
        }

        fun finishRow(): Boolean {
            if (row.isEmpty()) return true
            if (rows.size >= maxRows) {
                truncated = true
                return false
            }
            rows.add(row)
            row = ArrayList()
            return true
        }

        var i = 0
        val length = text.length
        while (i < length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < length && text[i + 1] == '"') {
                        appendChar(field, '"', maxCellChars) { truncated = true }
                        i += 2
                        continue
                    }
                    inQuotes = false
                } else {
                    appendChar(field, ch, maxCellChars) { truncated = true }
                }
                i++
                continue
            }
            when (ch) {
                '"' -> {
                    if (field.isEmpty()) {
                        inQuotes = true
                    } else {
                        appendChar(field, ch, maxCellChars) { truncated = true }
                    }
                }
                ',' -> finishField()
                '\r', '\n' -> {
                    finishField()
                    if (!finishRow()) break
                    if (ch == '\r' && i + 1 < length && text[i + 1] == '\n') {
                        i++
                    }
                }
                else -> appendChar(field, ch, maxCellChars) { truncated = true }
            }
            i++
        }

        if (i >= length && (field.isNotEmpty() || row.isNotEmpty() || inQuotes)) {
            finishField()
            finishRow()
        }

        val columnCount = rows.maxOfOrNull { it.size } ?: 0
        val padded = rows.map { cells ->
            if (cells.size == columnCount) {
                cells
            } else {
                cells + List(columnCount - cells.size) { "" }
            }
        }
        return SpreadsheetTable(
            sheetName = null,
            rows = padded,
            truncated = truncated,
        )
    }

    private inline fun appendChar(
        field: StringBuilder,
        ch: Char,
        maxChars: Int,
        onOverflow: () -> Unit,
    ) {
        if (field.length < maxChars) {
            field.append(ch)
        } else {
            onOverflow()
        }
    }
}
