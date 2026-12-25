package `in`.ac.soet.connect.sharing

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Static guards for the non-exported FileProvider and its committed-documents-only path map. */
class SharingConfigurationTest {

    @Test
    fun manifestDeclaresNonExportedReadGrantFileProvider() {
        val manifest = parseXml(projectFile("src/main/AndroidManifest.xml"))
        val providers = manifest.getElementsByTagName("provider")
        assertEquals("Expected exactly one FileProvider", 1, providers.length)
        val provider = providers.item(0) as Element
        assertEquals("androidx.core.content.FileProvider", provider.getAttribute("android:name"))
        assertEquals("\${applicationId}.fileprovider", provider.getAttribute("android:authorities"))
        assertEquals("false", provider.getAttribute("android:exported"))
        assertEquals("true", provider.getAttribute("android:grantUriPermissions"))

        val metaData = provider.getElementsByTagName("meta-data")
        assertEquals(1, metaData.length)
        val meta = metaData.item(0) as Element
        assertEquals(
            "android.support.FILE_PROVIDER_PATHS",
            meta.getAttribute("android:name"),
        )
        assertEquals("@xml/file_paths", meta.getAttribute("android:resource"))

        val permissions = manifest.getElementsByTagName("uses-permission")
        for (index in 0 until permissions.length) {
            val name = (permissions.item(index) as Element).getAttribute("android:name")
            assertFalse("Sharing must not require storage permission: $name", name.contains("STORAGE"))
        }
    }

    @Test
    fun filePathsExposeOnlyCommittedDocumentsRoot() {
        val paths = parseXml(projectFile("src/main/res/xml/file_paths.xml"))
        val children = mutableListOf<Element>()
        var node: Node? = paths.documentElement.firstChild
        while (node != null) {
            if (node.nodeType == Node.ELEMENT_NODE) children += node as Element
            node = node.nextSibling
        }
        assertEquals("Only one FileProvider path may be configured", 1, children.size)
        val entry = children.single()
        assertEquals("files-path", entry.tagName)
        assertEquals("documents", entry.getAttribute("name"))
        assertEquals("documents/", entry.getAttribute("path"))
        assertFalse(entry.tagName.contains("external"))
        assertFalse(entry.tagName.contains("cache"))
        assertFalse(entry.getAttribute("path").contains("staging"))
    }

    private fun parseXml(file: File): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    private fun projectFile(relativePath: String): File {
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var directory: File? = start
        while (directory != null) {
            val direct = File(directory, relativePath)
            if (direct.isFile) return direct
            val underApp = File(directory, "app/$relativePath")
            if (underApp.isFile) return underApp
            directory = directory.parentFile
        }
        error("Could not locate $relativePath from $start")
    }
}
