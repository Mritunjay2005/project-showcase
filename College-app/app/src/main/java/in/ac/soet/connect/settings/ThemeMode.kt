package `in`.ac.soet.connect.settings

/**
 * User-selectable app theme modes. [SYSTEM] follows the phone/Android dark-theme setting.
 */
enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM;

    fun isDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemInDarkTheme
    }

    companion object {
        val DEFAULT: ThemeMode = SYSTEM

        /** Parses a persisted preference value defensively, falling back to [DEFAULT]. */
        fun fromStored(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}
