package `in`.ac.soet.connect.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperCreditsTest {

    @Test
    fun creditsExposeRequiredDeveloperAndSupportIdentity() {
        assertEquals("Mritunjay Tiwari", DeveloperCredits.DEVELOPER_NAME)
        assertEquals("piyushmritunjay@gmail.com", DeveloperCredits.SUPPORT_EMAIL)
        assertEquals("mailto:piyushmritunjay@gmail.com", DeveloperCredits.supportMailtoUri())
        assertTrue(
            DeveloperCredits.SUPPORT_EMAIL.matches(
                Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"),
            ),
        )
        assertFalse(DeveloperCredits.supportMailtoUri().contains('?'))
        assertFalse(DeveloperCredits.supportMailtoUri().contains('&'))
        assertFalse(DeveloperCredits.supportMailtoUri().contains('\n'))
    }

    @Test
    fun creditsFooterIsWiredIntoNativeScreensWithoutWebsiteInjection() {
        val mainScreen = source("navigation/MainScreen.kt")
        val viewerScreen = source("viewer/DocumentViewerScreen.kt")
        assertTrue(mainScreen.contains("DeveloperCreditsFooter()"))
        assertTrue(viewerScreen.contains("DeveloperCreditsFooter()"))

        val websiteFiles = listOf("website/WebsiteScreen.kt", "website/WebsiteViewModel.kt")
        websiteFiles.forEach { path ->
            val source = source(path)
            assertFalse("Website source must not reference developer credits: $path", source.contains("DeveloperCredits"))
            assertFalse("Website source must not contain support email: $path", source.contains(DeveloperCredits.SUPPORT_EMAIL))
        }

        val strings = projectFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("name=\"developer_credits_created_by\">Created by<"))
        assertTrue(strings.contains("name=\"developer_credits_support\">Support<"))
        assertTrue(strings.contains("developer_credits_email_unavailable"))
    }

    @Test
    fun supportEmailUsesHeaderFreeSendToIntentWithFailureFallback() {
        val footer = source("ui/components/DeveloperCreditsFooter.kt")
        assertTrue(footer.contains("Intent.ACTION_SENDTO"))
        assertTrue(footer.contains("DeveloperCredits.supportMailtoUri().toUri()"))
        assertTrue(footer.contains("context.startActivity(intent)"))
        assertTrue(footer.contains("ActivityNotFoundException"))
        assertTrue(footer.contains("SecurityException"))
        assertFalse(footer.contains("EXTRA_"))
        assertFalse(footer.contains("setDataAndType"))
        assertFalse(footer.contains("subject="))
        assertFalse(footer.contains("body="))

        val manifest = projectFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.intent.action.SENDTO"))
        assertTrue(manifest.contains("android:scheme=\"mailto\""))
    }

    private fun source(relativePath: String): String =
        projectFile("src/main/java/in/ac/soet/connect/$relativePath").readText()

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
