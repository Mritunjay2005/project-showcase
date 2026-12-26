package `in`.ac.soet.connect.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudentProfileTest {

    @Test
    fun profileNormalizationTrimsFieldsAndPreservesOptionalBlanks() {
        val profile = StudentProfile(
            fullName = "  Mritunjay Tiwari  ",
            registrationNumber = "  EN123456 ",
            phoneNumber = " +91 98765 43210 ",
            branch = " CSE ",
            semesterYear = " 4th Year ",
            email = " student@example.com ",
        ).normalized()

        assertEquals("Mritunjay Tiwari", profile.fullName)
        assertEquals("EN123456", profile.registrationNumber)
        assertEquals("+91 98765 43210", profile.phoneNumber)
        assertEquals("CSE", profile.branch)
        assertEquals("4th Year", profile.semesterYear)
        assertEquals("student@example.com", profile.email)
        assertFalse(profile.isEmpty)

        val partial = StudentProfile(fullName = "Only Name").normalized()
        assertEquals("Only Name", partial.fullName)
        assertEquals("", partial.registrationNumber)
        assertEquals("", partial.phoneNumber)
        assertEquals("", partial.branch)
        assertEquals("", partial.semesterYear)
        assertEquals("", partial.email)
        assertFalse(partial.isEmpty)

        assertTrue(StudentProfile().isEmpty)
        assertTrue(StudentProfile(fullName = "   ").isEmpty)
    }

    @Test
    fun phoneValidationAcceptsCommonIndianFormatsAndBlankInput() {
        assertEquals(PhoneValidation.EMPTY, StudentProfileValidation.validatePhone(""))
        assertEquals(PhoneValidation.EMPTY, StudentProfileValidation.validatePhone("   "))

        val validFormats = listOf(
            "9876543210",
            "98765 43210",
            "+91 98765 43210",
            "+91-98765-43210",
            "09876543210",
            "91 9876543210",
            "022-12345678",
            "(0731) 234-5678",
            "0731 2345678",
            "+1 (555) 123-4567",
            "1234567",
        )
        validFormats.forEach { phone ->
            assertEquals(
                "Expected valid phone format: $phone",
                PhoneValidation.VALID,
                StudentProfileValidation.validatePhone(phone),
            )
        }
    }

    @Test
    fun phoneValidationRejectsOnlyClearlyMalformedInput() {
        listOf("98765abc10", "98765@43210", "+91+9876543210", "9876543210+").forEach { phone ->
            assertEquals(
                "Expected invalid characters for: $phone",
                PhoneValidation.INVALID_CHARACTERS,
                StudentProfileValidation.validatePhone(phone),
            )
        }
        listOf("12345", "123456", "1234567890123456").forEach { phone ->
            assertEquals(
                "Expected invalid length for: $phone",
                PhoneValidation.INVALID_LENGTH,
                StudentProfileValidation.validatePhone(phone),
            )
        }
        assertTrue(PhoneValidation.INVALID_CHARACTERS.isError)
        assertTrue(PhoneValidation.INVALID_LENGTH.isError)
        assertFalse(PhoneValidation.VALID.isError)
        assertFalse(PhoneValidation.EMPTY.isError)
    }

    @Test
    fun profilePreferencesAreAppPrivateLocalOnlyAndReactive() {
        val prefs = source("settings/StudentProfilePreferences.kt")
        assertTrue(prefs.contains("getSharedPreferences"))
        assertTrue(prefs.contains("Context.MODE_PRIVATE"))
        assertTrue(prefs.contains("soet_connect_student_profile"))
        assertTrue(prefs.contains("MutableStateFlow(readProfile())"))
        assertTrue(prefs.contains("StateFlow<StudentProfile>"))
        assertTrue(prefs.contains("preferences.edit {"))
        assertTrue(prefs.contains("putString(KEY_FULL_NAME"))
        assertTrue(prefs.contains("putString(KEY_REGISTRATION"))
        assertTrue(prefs.contains("putString(KEY_PHONE"))
        assertTrue(prefs.contains("preferences.edit { clear() }"))
        assertTrue(prefs.contains("_profile.value = StudentProfile()"))
        assertTrue(prefs.contains("profile.normalized()"))
        assertFalse(prefs.contains("firebase", ignoreCase = true))
        assertFalse(prefs.contains("http", ignoreCase = true))
        assertFalse(prefs.contains("okhttp", ignoreCase = true))
        assertFalse(prefs.contains("WorkManager"))
        assertFalse(prefs.contains("WebView"))

        val container = source("AppContainer.kt")
        assertTrue(container.contains("val studentProfilePreferences: StudentProfilePreferences"))
        assertTrue(container.contains("StudentProfilePreferences(appContext)"))

        val viewModel = source("settings/SettingsViewModel.kt")
        assertTrue(viewModel.contains("private val studentProfilePreferences: StudentProfilePreferences"))
        assertTrue(viewModel.contains("container.studentProfilePreferences"))
        assertTrue(viewModel.contains("val profile: StateFlow<StudentProfile>"))
        assertTrue(viewModel.contains("studentProfilePreferences.save(profile)"))
        assertTrue(viewModel.contains("studentProfilePreferences.clear()"))
    }

    @Test
    fun settingsScreenProvidesProfileFieldsValidationSaveClearAndFeedback() {
        val screen = source("settings/SettingsScreen.kt")
        assertTrue(screen.contains("OutlinedTextField("))
        assertTrue(screen.contains("KeyboardType.Phone"))
        assertTrue(screen.contains("KeyboardType.Email"))
        assertTrue(screen.contains("StudentProfileValidation.validatePhone(phoneNumber)"))
        assertTrue(screen.contains("isError = phoneInvalid"))
        assertTrue(screen.contains("enabled = !phoneInvalid"))
        assertTrue(screen.contains("enabled = hasAnyProfileData"))
        assertTrue(screen.contains("onSaveProfile(normalized)"))
        assertTrue(screen.contains("onClearProfile()"))
        assertTrue(screen.contains("AlertDialog("))
        assertTrue(screen.contains("AlertDialog") && screen.contains("showClearDialog"))
        assertTrue(screen.contains("rememberSaveable"))
        assertTrue(screen.contains("LaunchedEffect(profile)"))
        assertTrue(screen.contains("statusMessage"))
        assertTrue(screen.contains("secondaryContainer"))
        assertTrue(screen.contains("onSecondaryContainer"))

        val resourceIds = listOf(
            "R.string.settings_profile_title",
            "R.string.settings_profile_privacy_note",
            "R.string.settings_profile_full_name",
            "R.string.settings_profile_registration",
            "R.string.settings_profile_phone",
            "R.string.settings_profile_phone_invalid",
            "R.string.settings_profile_branch",
            "R.string.settings_profile_semester_year",
            "R.string.settings_profile_email",
            "R.string.settings_profile_save",
            "R.string.settings_profile_clear",
            "R.string.settings_profile_saved",
            "R.string.settings_profile_cleared",
            "R.string.settings_profile_clear_title",
            "R.string.settings_profile_clear_message",
            "R.string.settings_profile_clear_confirm",
            "R.string.settings_profile_clear_cancel",
        )
        resourceIds.forEach { id ->
            assertTrue("Settings screen should use $id", screen.contains(id))
        }

        val strings = projectFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("name=\"settings_profile_title\">Student Profile<"))
        assertTrue(strings.contains("name=\"settings_profile_full_name\">Full Name<"))
        assertTrue(strings.contains("name=\"settings_profile_registration\">Registration / Enrollment Number<"))
        assertTrue(strings.contains("name=\"settings_profile_phone\">Contact Number (Phone)<"))
        assertTrue(strings.contains("name=\"settings_profile_branch\">Branch / Department<"))
        assertTrue(strings.contains("name=\"settings_profile_semester_year\">Semester / Year (optional)<"))
        assertTrue(strings.contains("name=\"settings_profile_email\">Email (optional)<"))
        assertTrue(strings.contains("name=\"settings_profile_save\">Save Profile<"))
        assertTrue(strings.contains("name=\"settings_profile_clear\">Clear Saved Profile<"))
    }

    @Test
    fun profileStateIsWiredThroughActivityAndNavigationWithoutTouchingWebsite() {
        val mainActivity = source("MainActivity.kt")
        assertTrue(mainActivity.contains("settingsViewModel.profile.collectAsState()"))
        assertTrue(mainActivity.contains("studentProfile = studentProfile"))
        assertTrue(mainActivity.contains("onSaveStudentProfile = settingsViewModel::saveProfile"))
        assertTrue(mainActivity.contains("onClearStudentProfile = settingsViewModel::clearProfile"))

        val mainScreen = source("navigation/MainScreen.kt")
        assertTrue(mainScreen.contains("studentProfile: StudentProfile"))
        assertTrue(mainScreen.contains("studentProfile = studentProfile"))
        assertTrue(mainScreen.contains("onSaveStudentProfile = onSaveStudentProfile"))
        assertTrue(mainScreen.contains("onClearStudentProfile = onClearStudentProfile"))

        val navHost = source("navigation/SoetConnectNavHost.kt")
        assertTrue(navHost.contains("profile = studentProfile"))
        assertTrue(navHost.contains("onSaveProfile = onSaveStudentProfile"))
        assertTrue(navHost.contains("onClearProfile = onClearStudentProfile"))

        val websiteFiles = listOf(
            "website/WebsiteScreen.kt",
            "website/WebsiteViewModel.kt",
            "website/WebsiteConfig.kt",
            "website/LinkPolicy.kt",
        )
        websiteFiles.forEach { path ->
            val websiteSource = source(path)
            assertFalse("Website source must not reference StudentProfile: $path", websiteSource.contains("StudentProfile"))
            assertFalse("Website source must not reference profile prefs: $path", websiteSource.contains("student_profile"))
        }

        val manifest = projectFile("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("READ_CONTACTS"))
        assertFalse(manifest.contains("READ_PHONE_STATE"))
        assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"))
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
