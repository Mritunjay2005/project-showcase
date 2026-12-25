package `in`.ac.soet.connect.viewer

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfficeDocumentsTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-office-parser").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun xlsxReadsFirstSheetSharedStringsInlineValuesBooleansAndSparseCells() {
        val file = writeZip(
            "marks.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <sheets><sheet name="Marks" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                """.trimIndent().toByteArray(),
                "xl/_rels/workbook.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rId1"
                            Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet"
                            Target="worksheets/marks.xml"/>
                    </Relationships>
                """.trimIndent().toByteArray(),
                "xl/sharedStrings.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="3" uniqueCount="3">
                        <si><t>Name</t></si>
                        <si><t>Score</t></si>
                        <si><r><t>Rich </t></r><r><t>Text</t></r></si>
                    </sst>
                """.trimIndent().toByteArray(),
                "xl/worksheets/marks.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <sheetData>
                            <row r="1">
                                <c r="A1" t="s"><v>0</v></c>
                                <c r="B1" t="s"><v>1</v></c>
                                <c r="C1" t="s"><v>2</v></c>
                            </row>
                            <row r="2">
                                <c r="A2"><v>42</v></c>
                                <c r="B2" t="inlineStr"><is><t>Inline</t></is></c>
                                <c r="C2" t="b"><v>1</v></c>
                            </row>
                            <row r="3"><c r="E3"><v>5</v></c></row>
                        </sheetData>
                    </worksheet>
                """.trimIndent().toByteArray(),
            ),
        )

        val table = XlsxParser.parse(file)
        assertEquals("Marks", table.sheetName)
        assertFalse(table.truncated)
        assertEquals(
            listOf(
                listOf("Name", "Score", "Rich Text", "", ""),
                listOf("42", "Inline", "TRUE", "", ""),
                listOf("", "", "", "", "5"),
            ),
            table.rows,
        )
    }

    @Test
    fun xlsxFallsBackToDefaultWorksheetPathWhenRelationshipsAreMissing() {
        val file = writeZip(
            "minimal.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <sheets><sheet name="Sheet One" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                """.trimIndent().toByteArray(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <sheetData><row r="1"><c r="A1"><v>Only</v></c></row></sheetData>
                    </worksheet>
                """.trimIndent().toByteArray(),
            ),
        )

        val table = XlsxParser.parse(file)
        assertEquals("Sheet One", table.sheetName)
        assertEquals(listOf(listOf("Only")), table.rows)
        assertFalse(table.truncated)
    }

    @Test
    fun xlsxBoundsRowAndColumnCounts() {
        val sheetRows = buildString {
            for (row in 1..(ViewerLimits.MAX_TABLE_ROWS + 1)) {
                append("""<row r="$row"><c r="A$row"><v>$row</v></c></row>""")
            }
        }
        val manyRows = XlsxParser.parse(
            writeZip(
                "rows.xlsx",
                mapOf(
                    "xl/workbook.xml" to MINIMAL_WORKBOOK.toByteArray(),
                    "xl/worksheets/sheet1.xml" to """
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                            <sheetData>$sheetRows</sheetData>
                        </worksheet>
                    """.trimIndent().toByteArray(),
                ),
            ),
        )
        assertEquals(ViewerLimits.MAX_TABLE_ROWS, manyRows.rows.size)
        assertEquals(listOf("250"), manyRows.rows.last())
        assertTrue(manyRows.truncated)

        val wideRow = buildString {
            append("""<row r="1">""")
            for (column in 0..ViewerLimits.MAX_TABLE_COLUMNS) {
                val reference = columnName(column) + "1"
                append("""<c r="$reference"><v>$column</v></c>""")
            }
            append("</row>")
        }
        val manyColumns = XlsxParser.parse(
            writeZip(
                "columns.xlsx",
                mapOf(
                    "xl/workbook.xml" to MINIMAL_WORKBOOK.toByteArray(),
                    "xl/worksheets/sheet1.xml" to """
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                            <sheetData>$wideRow</sheetData>
                        </worksheet>
                    """.trimIndent().toByteArray(),
                ),
            ),
        )
        assertEquals(1, manyColumns.rows.size)
        assertEquals(ViewerLimits.MAX_TABLE_COLUMNS, manyColumns.rows.first().size)
        assertEquals((0 until ViewerLimits.MAX_TABLE_COLUMNS).map(Int::toString), manyColumns.rows.first())
        assertTrue(manyColumns.truncated)
    }

    @Test
    fun xlsxRejectsCorruptFilesAndDoctypeDeclarations() {
        assertEquals(
            "Invalid spreadsheet",
            assertThrows(ViewerParseException::class.java) {
                XlsxParser.parse(write("bad.xlsx", "not a zip".toByteArray()))
            }.message,
        )

        val doctypeFile = writeZip(
            "doctype.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <!DOCTYPE workbook [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <sheets><sheet name="&xxe;" sheetId="1"/></sheets>
                    </workbook>
                """.trimIndent().toByteArray(),
            ),
        )
        assertThrows(ViewerParseException::class.java) { XlsxParser.parse(doctypeFile) }
    }

    @Test
    fun docxExtractsParagraphTabBreakAndVisibleTextOnly() {
        val file = writeZip(
            "letter.docx",
            mapOf(
                "word/document.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                        <w:body>
                            <w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:t>World</w:t></w:r></w:p>
                            <w:p><w:r><w:t>Line</w:t><w:tab/><w:t>Tabbed</w:t><w:br/><w:t>Next</w:t></w:r></w:p>
                            <w:p><w:r><w:t>Before</w:t></w:r><w:del><w:r><w:delText>Secret</w:delText></w:r></w:del><w:r><w:t>After</w:t></w:r></w:p>
                            <w:p><w:r><w:instrText>HYPERLINK</w:instrText><w:t>Shown</w:t></w:r></w:p>
                        </w:body>
                    </w:document>
                """.trimIndent().toByteArray(),
            ),
        )

        val extracted = DocxOdtParser.extractDocx(file)
        assertEquals(
            "Hello World\nLine\tTabbed\nNext\nBeforeAfter\nShown",
            extracted.text,
        )
        assertFalse(extracted.truncated)
        assertFalse(extracted.text.contains("Secret"))
        assertFalse(extracted.text.contains("HYPERLINK"))
    }

    @Test
    fun docxIncludesTableTextAndEnforcesCharacterLimit() {
        val tableFile = writeZip(
            "table.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                        <w:body><w:tbl><w:tr>
                            <w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc>
                            <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
                        </w:tr></w:tbl></w:body>
                    </w:document>
                """.trimIndent().toByteArray(),
            ),
        )
        val tableText = DocxOdtParser.extractDocx(tableFile).text
        assertTrue(tableText.contains("A1"))
        assertTrue(tableText.contains("B1"))

        val huge = "a".repeat(ViewerLimits.MAX_TEXT_CHARS + 50)
        val hugeFile = writeZip(
            "huge.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                        <w:body><w:p><w:r><w:t>$huge</w:t></w:r></w:p></w:body>
                    </w:document>
                """.trimIndent().toByteArray(),
            ),
        )
        val bounded = DocxOdtParser.extractDocx(hugeFile)
        assertEquals(ViewerLimits.MAX_TEXT_CHARS, bounded.text.length)
        assertTrue(bounded.truncated)
    }

    @Test
    fun docxRejectsMissingPartAndDoctype() {
        assertThrows(ViewerParseException::class.java) {
            DocxOdtParser.extractDocx(writeZip("missing.docx", mapOf("word/other.xml" to "<x/>".toByteArray())))
        }
        val doctypeFile = writeZip(
            "doctype.docx",
            mapOf(
                "word/document.xml" to """
                    <!DOCTYPE document [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                        <w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body>
                    </w:document>
                """.trimIndent().toByteArray(),
            ),
        )
        assertThrows(ViewerParseException::class.java) { DocxOdtParser.extractDocx(doctypeFile) }
    }

    @Test
    fun odtExtractsTextSpacesTabsBreaksAndSkipsAnnotations() {
        val file = writeZip(
            "letter.odt",
            mapOf(
                "content.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <office:document-content
                        xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                        xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                        <office:body><office:text>
                            <text:h text:outline-level="1">Heading</text:h>
                            <text:p>Hello<text:s text:c="3"/>World<text:tab/>X<text:line-break/>Y</text:p>
                            <text:p>Before<office:annotation>Hidden note</office:annotation>After</text:p>
                            <text:p>Span <text:span>inside</text:span></text:p>
                        </office:text></office:body>
                    </office:document-content>
                """.trimIndent().toByteArray(),
            ),
        )

        val extracted = DocxOdtParser.extractOdt(file)
        assertEquals(
            "Heading\nHello   World\tX\nY\nBeforeAfter\nSpan inside",
            extracted.text,
        )
        assertFalse(extracted.truncated)
        assertFalse(extracted.text.contains("Hidden note"))
    }

    @Test
    fun odtRejectsCorruptArchiveAndDoctype() {
        assertThrows(ViewerParseException::class.java) {
            DocxOdtParser.extractOdt(write("bad.odt", "not a zip".toByteArray()))
        }
        val doctypeFile = writeZip(
            "doctype.odt",
            mapOf(
                "content.xml" to """
                    <!DOCTYPE document-content [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                    <office:document-content
                        xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                        xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                        <office:body><office:text><text:p>&xxe;</text:p></office:text></office:body>
                    </office:document-content>
                """.trimIndent().toByteArray(),
            ),
        )
        assertThrows(ViewerParseException::class.java) { DocxOdtParser.extractOdt(doctypeFile) }
    }

    private fun write(name: String, bytes: ByteArray): File {
        val file = File(tempDir, name)
        file.writeBytes(bytes)
        return file
    }

    private fun writeZip(name: String, entries: Map<String, ByteArray>): File {
        val file = File(tempDir, name)
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun columnName(index: Int): String {
        var value = index + 1
        val name = StringBuilder()
        while (value > 0) {
            val remainder = (value - 1) % 26
            name.insert(0, ('A'.code + remainder).toChar())
            value = (value - 1) / 26
        }
        return name.toString()
    }

    private companion object {
        val MINIMAL_WORKBOOK = """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <sheets><sheet name="Sheet1" sheetId="1"/></sheets>
            </workbook>
        """.trimIndent()
    }
}
