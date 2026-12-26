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
        assertEquals("Ayush Anand", DeveloperCredits.SPECIAL_THANKS_NAME)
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
    fun creditsSectionLivesInSettingsAndIsRemovedFromOtherNativeScreens() {
        val mainScreen = source("navigation/MainScreen.kt")
        val viewerScreen = source("viewer/DocumentViewerScreen.kt")
        val settingsScreen = source("settings/SettingsScreen.kt")
        val section = source("ui/components/DeveloperCreditsSection.kt")

        assertFalse("MainScreen must not show developer credits", mainScreen.contains("DeveloperCredits"))
        assertFalse("Viewer must not show developer credits", viewerScreen.contains("DeveloperCredits"))
        assertTrue("Settings must render the credits section", settingsScreen.contains("DeveloperCreditsSection()"))
        assertTrue(section.contains("DeveloperCredits.DEVELOPER_NAME"))
        assertTrue(section.contains("DeveloperCredits.SUPPORT_EMAIL"))
        assertTrue(section.contains("DeveloperCredits.SPECIAL_THANKS_NAME"))

        val websiteFiles = listOf("website/WebsiteScreen.kt", "website/WebsiteViewModel.kt")
        websiteFiles.forEach { path ->
            val source = source(path)
            assertFalse("Website source must not reference developer credits: $path", source.contains("DeveloperCredits"))
            assertFalse("Website source must not contain support email: $path", source.contains(DeveloperCredits.SUPPORT_EMAIL))
        }

        val strings = projectFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("name=\"developer_credits_created_by\">Created by<"))
        assertTrue(strings.contains("name=\"developer_credits_support\">Support<"))
        assertTrue(strings.contains("name=\"developer_credits_special_thanks\">Special thanks to %1\$s<"))
        assertTrue(strings.contains("developer_credits_email_unavailable"))
    }

    @Test
    fun supportEmailUsesHeaderFreeSendToIntentWithFailureFallback() {
        val section = source("ui/components/DeveloperCreditsSection.kt")
        assertTrue(section.contains("Intent.ACTION_SENDTO"))
        assertTrue(section.contains("DeveloperCredits.supportMailtoUri().toUri()"))
        assertTrue(section.contains("context.startActivity(intent)"))
        assertTrue(section.contains("ActivityNotFoundException"))
        assertTrue(section.contains("SecurityException"))
        assertFalse(section.contains("EXTRA_"))
        assertFalse(section.contains("setDataAndType"))
        assertFalse(section.contains("subject="))
        assertFalse(section.contains("body="))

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
