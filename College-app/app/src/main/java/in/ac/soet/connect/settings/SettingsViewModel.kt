package `in`.ac.soet.connect.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.StateFlow
import `in`.ac.soet.connect.AppContainer

class SettingsViewModel(
    private val themePreferences: ThemePreferences,
    private val studentProfilePreferences: StudentProfilePreferences,
) : ViewModel() {

    val themeMode: StateFlow<ThemeMode> = themePreferences.themeMode
    val profile: StateFlow<StudentProfile> = studentProfilePreferences.profile

    fun setThemeMode(mode: ThemeMode) {
        themePreferences.setThemeMode(mode)
    }

    fun saveProfile(profile: StudentProfile) {
        studentProfilePreferences.save(profile)
    }

    fun clearProfile() {
        studentProfilePreferences.clear()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    themePreferences = container.themePreferences,
                    studentProfilePreferences = container.studentProfilePreferences,
                )
            }
        }
    }
}
