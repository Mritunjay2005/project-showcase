package `in`.ac.soet.connect.security

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Static guards for Batch 9 security posture and sensitive-logging hygiene. */
class SecurityConfigurationTest {

    @Test
    fun manifestKeepsMinimalPermissionsAndPrivateStorageFlags() {
        val manifest = parseXml(projectFile("src/main/AndroidManifest.xml"))
        val permissions = manifest.getElementsByTagName("uses-permission")
        val names = (0 until permissions.length).map { index ->
            (permissions.item(index) as Element).getAttribute("android:name")
        }.toSet()
        assertEquals(
            setOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
            ),
            names,
        )

        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.getAttribute("android:allowBackup"))
        assertEquals("false", application.getAttribute("android:fullBackupContent"))
        assertEquals("false", application.getAttribute("android:usesCleartextTraffic"))
        assertEquals("@xml/data_extraction_rules", application.getAttribute("android:dataExtractionRules"))
    }

    @Test
    fun onlyLauncherActivityIsExportedAndOtherComponentsAreNotExported() {
        val manifest = parseXml(projectFile("src/main/AndroidManifest.xml"))
        val activities = manifest.getElementsByTagName("activity")
        assertEquals("Expected one launcher activity", 1, activities.length)
        val activity = activities.item(0) as Element
        assertEquals(".MainActivity", activity.getAttribute("android:name"))
        assertEquals("true", activity.getAttribute("android:exported"))

        val providers = manifest.getElementsByTagName("provider")
        assertEquals("Expected one FileProvider", 1, providers.length)
        val provider = providers.item(0) as Element
        assertEquals("false", provider.getAttribute("android:exported"))
        assertEquals("true", provider.getAttribute("android:grantUriPermissions"))

        assertEquals(0, manifest.getElementsByTagName("service").length)
        assertEquals(0, manifest.getElementsByTagName("receiver").length)
        assertEquals(0, manifest.getElementsByTagName("activity-alias").length)
    }

    @Test
    fun dataExtractionRulesExcludeAllDomainsFromBackupAndTransfer() {
        val rules = parseXml(projectFile("src/main/res/xml/data_extraction_rules.xml"))
        val expected = setOf("root", "file", "database", "sharedpref", "external")
        listOf("cloud-backup", "device-transfer").forEach { sectionName ->
            val section = rules.getElementsByTagName(sectionName).item(0) as Element
            val excluded = childElements(section, "exclude").map { element ->
                val domain = element.getAttribute("domain")
                assertEquals("All domains must be excluded at the root", ".", element.getAttribute("path"))
                domain
            }.toSet()
            assertEquals("Unexpected $sectionName exclusions", expected, excluded)
        }
    }

    @Test
    fun webViewSourceKeepsHardeningFlagsAndHasNoJsBridgeOrSslBypass() {
        val website = source("website/WebsiteViewModel.kt")
        listOf(
            "allowFileAccess = false",
            "allowContentAccess = false",
            "allowFileAccessFromFileURLs = false",
            "allowUniversalAccessFromFileURLs = false",
            "mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW",
            "setSupportMultipleWindows(false)",
            "setSafeBrowsingEnabled(true)",
            "setWebContentsDebuggingEnabled(debuggable)",
            "handler?.cancel()",
        ).forEach { expected ->
            assertTrue("WebsiteViewModel must retain $expected", website.contains(expected))
        }
        listOf(
            "addJavascriptInterface",
            "handler?.proceed()",
            "MIXED_CONTENT_ALWAYS_ALLOW",
            "allowFileAccess = true",
            "allowContentAccess = true",
            "shouldInterceptRequest",
        ).forEach { forbidden ->
            assertFalse("WebsiteViewModel must not contain $forbidden", website.contains(forbidden))
        }
    }

    @Test
    fun mainSourcesDoNotLogOrPrintSensitiveData() {
        val root = projectPath("src/main/java")
        assertTrue("Expected main source directory at $root", root.isDirectory)
        val sourceFiles = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected Kotlin sources under $root", sourceFiles.isNotEmpty())
        val forbidden = listOf(
            "android.util.Log",
            "Log.d(",
            "Log.e(",
            "Log.i(",
            "Log.w(",
            "println(",
            "printStackTrace",
            "System.out",
            "System.err",
        )
        sourceFiles.forEach { file ->
            val content = file.readText()
            forbidden.forEach { marker ->
                assertFalse("${file.name} must not contain $marker", content.contains(marker))
            }
        }
    }

    private fun childElements(parent: Element, tagName: String): List<Element> {
        val result = mutableListOf<Element>()
        var node: Node? = parent.firstChild
        while (node != null) {
            if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName == tagName) {
                result += node
            }
            node = node.nextSibling
        }
        return result
    }

    private fun parseXml(file: File): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    private fun source(relativePath: String): String =
        projectFile("src/main/java/in/ac/soet/connect/$relativePath").readText()

    private fun projectFile(relativePath: String): File {
        val path = projectPath(relativePath)
        check(path.isFile) { "Expected file at $path" }
        return path
    }

    private fun projectPath(relativePath: String): File {
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var directory: File? = start
        while (directory != null) {
            val direct = File(directory, relativePath)
            if (direct.exists()) return direct
            val underApp = File(directory, "app/$relativePath")
            if (underApp.exists()) return underApp
            directory = directory.parentFile
        }
        error("Could not locate $relativePath from $start")
    }
}
