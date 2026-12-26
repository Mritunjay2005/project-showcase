package `in`.ac.soet.connect.settings

import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    @Test
    fun themeModeMapsLightDarkAndSystemCorrectly() {
        assertEquals(listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM), ThemeMode.entries)
        assertEquals(ThemeMode.SYSTEM, ThemeMode.DEFAULT)
        assertFalse(ThemeMode.LIGHT.isDark(systemInDarkTheme = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.DARK.isDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.DARK.isDark(systemInDarkTheme = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.SYSTEM.isDark(systemInDarkTheme = true))
    }

    @Test
    fun persistedThemeModeDefaultsAndParsesDefensively() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("UNKNOWN"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored("LIGHT"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStored("DARK"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("SYSTEM"))
    }

    @Test
    fun themePreferencesPersistLocallyAndExposeReactiveState() {
        val preferences = source("settings/ThemePreferences.kt")
        assertTrue(preferences.contains("getSharedPreferences"))
        assertTrue(preferences.contains("Context.MODE_PRIVATE"))
        assertTrue(preferences.contains("preferences.edit { putString(KEY_THEME_MODE, mode.name) }"))
        assertTrue(preferences.contains("MutableStateFlow(readThemeMode())"))
        assertTrue(preferences.contains("StateFlow<ThemeMode>"))
        assertFalse(preferences.contains("firebase", ignoreCase = true))
        assertFalse(preferences.contains("http", ignoreCase = true))

        val viewModel = source("settings/SettingsViewModel.kt")
        assertTrue(viewModel.contains("container.themePreferences"))
        assertTrue(viewModel.contains("themePreferences.themeMode"))
        assertTrue(viewModel.contains("themePreferences.setThemeMode(mode)"))
    }

    @Test
    fun themeSelectionIsWiredIntoActivityAndSettingsScreen() {
        val mainActivity = source("MainActivity.kt")
        assertTrue(mainActivity.contains("SettingsViewModel"))
        assertTrue(mainActivity.contains("settingsViewModel.themeMode.collectAsState()"))
        assertTrue(mainActivity.contains("themeMode.isDark(isSystemInDarkTheme())"))
        assertTrue(mainActivity.contains("SoetConnectTheme(darkTheme = darkTheme)"))
        assertTrue(mainActivity.contains("onThemeModeSelected = settingsViewModel::setThemeMode"))
        assertTrue(mainActivity.contains("isAppearanceLightStatusBars = !darkTheme"))

        val navHost = source("navigation/SoetConnectNavHost.kt")
        assertTrue(navHost.contains("themeMode = themeMode"))
        assertTrue(navHost.contains("onThemeModeSelected = onThemeModeSelected"))

        val settingsScreen = source("settings/SettingsScreen.kt")
        assertTrue(settingsScreen.contains("ThemeMode.entries"))
        assertTrue(settingsScreen.contains(".selectable("))
        assertTrue(settingsScreen.contains("RadioButton("))
        assertTrue(settingsScreen.contains("R.string.settings_theme_light"))
        assertTrue(settingsScreen.contains("R.string.settings_theme_dark"))
        assertTrue(settingsScreen.contains("R.string.settings_theme_system"))

        val strings = projectFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("name=\"settings_theme_light\">Light Mode<"))
        assertTrue(strings.contains("name=\"settings_theme_dark\">Dark Mode<"))
        assertTrue(strings.contains("name=\"settings_theme_system\">System Default (Phone Default)<"))
    }

    @Test
    fun lightAndDarkPalettesMaintainReadableTextContrast() {
        val colors = parseColors(source("ui/theme/Color.kt"))
        val pairs = listOf(
            "LightOnBackground" to "LightBackground",
            "LightOnSurface" to "LightSurface",
            "LightOnSurfaceVariant" to "LightSurfaceVariant",
            "BlueOnPrimary" to "BluePrimary",
            "BlueOnPrimaryContainer" to "BluePrimaryContainer",
            "GoldOnSecondary" to "GoldSecondary",
            "GoldOnSecondaryContainer" to "GoldSecondaryContainer",
            "GreenOnTertiary" to "GreenTertiary",
            "LightOnError" to "LightError",
            "DarkOnBackground" to "DarkBackground",
            "DarkOnSurface" to "DarkSurface",
            "DarkOnSurfaceVariant" to "DarkSurfaceVariant",
            "BlueDarkOnPrimary" to "BlueDarkPrimary",
            "BlueDarkOnPrimaryContainer" to "BlueDarkPrimaryContainer",
            "GoldDarkOnSecondary" to "GoldDarkSecondary",
            "GoldDarkOnSecondaryContainer" to "GoldDarkSecondaryContainer",
            "GreenDarkOnTertiary" to "GreenDarkTertiary",
            "DarkOnError" to "DarkError",
        )
        pairs.forEach { (foreground, background) ->
            val fg = requireNotNull(colors[foreground]) { "Missing color $foreground" }
            val bg = requireNotNull(colors[background]) { "Missing color $background" }
            val ratio = contrastRatio(fg, bg)
            assertTrue(
                "$foreground on $background contrast ratio $ratio is below 4.5",
                ratio >= 4.5,
            )
        }
    }

    private fun parseColors(source: String): Map<String, Int> {
        val regex = Regex("""val\s+(\w+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)""")
        return regex.findAll(source).associate { match ->
            match.groupValues[1] to match.groupValues[2].toInt(16)
        }
    }

    private fun contrastRatio(first: Int, second: Int): Double {
        val l1 = relativeLuminance(first)
        val l2 = relativeLuminance(second)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun relativeLuminance(rgb: Int): Double {
        val r = channel((rgb shr 16) and 0xFF)
        val g = channel((rgb shr 8) and 0xFF)
        val b = channel(rgb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun channel(value: Int): Double {
        val normalized = value / 255.0
        return if (normalized <= 0.03928) {
            normalized / 12.92
        } else {
            ((normalized + 0.055) / 1.055).pow(2.4)
        }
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
