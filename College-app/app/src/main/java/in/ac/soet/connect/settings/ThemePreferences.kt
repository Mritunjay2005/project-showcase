package `in`.ac.soet.connect.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local, app-private persistence for settings. No cloud/backend storage is used.
 *
 * The selected theme mode is exposed as a [StateFlow] so Compose recomposes immediately when the
 * user changes it; the value is also written to SharedPreferences for the next app start.
 */
class ThemePreferences(context: Context) {

    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value == mode) return
        preferences.edit { putString(KEY_THEME_MODE, mode.name) }
        _themeMode.value = mode
    }

    private fun readThemeMode(): ThemeMode =
        ThemeMode.fromStored(preferences.getString(KEY_THEME_MODE, null))

    private companion object {
        const val PREFERENCES_NAME = "soet_connect_settings"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
