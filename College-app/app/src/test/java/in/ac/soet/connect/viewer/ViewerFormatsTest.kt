package `in`.ac.soet.connect.viewer

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ViewerFormatsTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("soet-viewer-formats").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun classifiesSupportedExtensionsAndMimeFallbacks() {
        assertEquals(ViewerFormat.PDF, ViewerFormats.classify("notice.pdf", null))
        assertEquals(ViewerFormat.PDF, ViewerFormats.classify("NOTICE.PDF", "application/octet-stream"))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("photo.png", null))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("photo.JPG", null))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("photo.jpeg", null))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("anim.gif", null))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("pic.webp", null))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("scan.bmp", null))
        assertEquals(ViewerFormat.CSV, ViewerFormats.classify("marks.csv", null))
        assertEquals(ViewerFormat.XLSX, ViewerFormats.classify("marks.xlsx", null))
        assertEquals(ViewerFormat.DOCX, ViewerFormats.classify("letter.docx", null))
        assertEquals(ViewerFormat.ODT, ViewerFormats.classify("letter.odt", null))
        assertEquals(ViewerFormat.TEXT, ViewerFormats.classify("notes.txt", null))

        // Missing/unknown extensions fall back to the normalized stored MIME type.
        assertEquals(ViewerFormat.PDF, ViewerFormats.classify("document", " Application/PDF; charset=binary"))
        assertEquals(ViewerFormat.IMAGE, ViewerFormats.classify("download", "image/webp"))
        assertEquals(ViewerFormat.CSV, ViewerFormats.classify("download", "text/csv"))
        assertEquals(ViewerFormat.XLSX, ViewerFormats.classify("download", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        assertEquals(ViewerFormat.DOCX, ViewerFormats.classify("download", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(ViewerFormat.ODT, ViewerFormats.classify("download", "application/vnd.oasis.opendocument.text"))
        assertEquals(ViewerFormat.TEXT, ViewerFormats.classify("download", "text/plain"))
    }

    @Test
    fun unsupportedFormatsAreNeverMistakenForPreviewableContent() {
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("legacy.doc", "application/msword"))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("legacy.xls", "application/vnd.ms-excel"))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("slides.pptx", null))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("archive.zip", "application/zip"))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("page.html", "text/html"))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("vector.svg", "image/svg+xml"))
        assertEquals(ViewerFormat.UNSUPPORTED, ViewerFormats.classify("noextension", null))
    }

    @Test
    fun sharingMimeTypeFallsBackToExtensionWithoutLosingKnownTypes() {
        assertEquals(
            "application/pdf",
            ViewerMime.forSharing("notice.pdf", null),
        )
        assertEquals(
            "image/jpeg",
            ViewerMime.forSharing("photo.JPG", "application/octet-stream"),
        )
        assertEquals(
            "text/csv",
            ViewerMime.forSharing("marks.csv", "*/*"),
        )
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ViewerMime.forSharing("marks.xlsx", null),
        )
        assertEquals(
            "application/pdf",
            ViewerMime.forSharing("notice.pdf", "application/pdf; charset=utf-8"),
        )
        assertEquals(
            "application/msword",
            ViewerMime.forSharing("legacy.doc", "application/octet-stream"),
        )
        assertEquals(
            ViewerMime.FALLBACK,
            ViewerMime.forSharing("file.unknown", null),
        )
    }

    @Test
    fun imageSampleSizeKeepsLargeImagesWithinBounds() {
        assertEquals(1, ImageDecodePolicy.calculateSampleSize(1000, 1000))
        assertEquals(2, ImageDecodePolicy.calculateSampleSize(4096, 2048))
        assertEquals(4, ImageDecodePolicy.calculateSampleSize(5000, 1000))
        assertEquals(8, ImageDecodePolicy.calculateSampleSize(10000, 10000))
        assertEquals(1, ImageDecodePolicy.calculateSampleSize(0, 500))
        assertEquals(1, ImageDecodePolicy.calculateSampleSize(-1, -1))
        assertEquals(1, ImageDecodePolicy.calculateSampleSize(150, 80, maxDimension = 200))
        assertEquals(2, ImageDecodePolicy.calculateSampleSize(401, 80, maxDimension = 200))
        assertEquals(4, ImageDecodePolicy.calculateSampleSize(401, 80, maxDimension = 100))
    }

    @Test
    fun textReaderDecodesBomAndSanitizesControlCharacters() {
        assertEquals(
            "Hello offline",
            TextFileReader.read(write("utf8.txt", BOM_UTF8 + "Hello offline".toByteArray())).text,
        )
        assertEquals(
            "Hi",
            TextFileReader.read(
                write(
                    "utf16le.txt",
                    byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x48, 0x00, 0x69, 0x00),
                ),
            ).text,
        )
        val sanitized = TextFileReader.read(
            write("controls.txt", "a\u0000b\u0001c\uFEFF".toByteArray()),
        )
        assertEquals("a b c", sanitized.text)
        assertFalse(sanitized.truncated)

        val empty = TextFileReader.read(write("empty.txt", ByteArray(0)))
        assertEquals("", empty.text)
        assertFalse(empty.truncated)
    }

    @Test
    fun textReaderEnforcesByteAndCharacterLimits() {
        val file = write("long.txt", "abcdefgh".toByteArray())
        val byBytes = TextFileReader.read(file, maxBytes = 4)
        assertEquals("abcd", byBytes.text)
        assertTrue(byBytes.truncated)

        val exactBytes = TextFileReader.read(file, maxBytes = 8)
        assertEquals("abcdefgh", exactBytes.text)
        assertFalse(exactBytes.truncated)

        val byChars = TextFileReader.read(file, maxChars = 3)
        assertEquals("abc", byChars.text)
        assertTrue(byChars.truncated)
    }

    @Test
    fun csvParserHandlesQuotesNewlinesAndTrailingRecords() {
        val table = CsvParser.parseText(
            "Name,Score\r\n\"Doe, Jane\",\"10\"\"0\"\r\n\"Line1\nLine2\",3,extra",
        )
        assertEquals(
            listOf(
                listOf("Name", "Score", ""),
                listOf("Doe, Jane", "10\"0", ""),
                listOf("Line1\nLine2", "3", "extra"),
            ),
            table.rows,
        )
        assertFalse(table.truncated)

        val trailingNewline = CsvParser.parseText("a,b\n1,2\n")
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), trailingNewline.rows)
        assertFalse(trailingNewline.truncated)

        val empty = CsvParser.parseText("")
        assertEquals(emptyList<List<String>>(), empty.rows)
        assertFalse(empty.truncated)
    }

    @Test
    fun csvParserBoundsRowsColumnsCellsAndPropagatesInputTruncation() {
        val tooManyRows = CsvParser.parseText("a,b\n1,2\n3,4", maxRows = 1)
        assertEquals(listOf(listOf("a", "b")), tooManyRows.rows)
        assertTrue(tooManyRows.truncated)

        val tooManyColumns = CsvParser.parseText("a,b,c\n1,2,3", maxColumns = 2)
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), tooManyColumns.rows)
        assertTrue(tooManyColumns.truncated)

        val longCell = CsvParser.parseText("abcdef,ok", maxCellChars = 3)
        assertEquals(listOf(listOf("abc", "ok")), longCell.rows)
        assertTrue(longCell.truncated)

        val preTruncated = CsvParser.parseText("a,b\n1,2", inputTruncated = true)
        assertTrue(preTruncated.truncated)
    }

    private fun write(name: String, bytes: ByteArray): File {
        val file = File(tempDir, name)
        file.writeBytes(bytes)
        return file
    }

    private companion object {
        val BOM_UTF8 = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}
