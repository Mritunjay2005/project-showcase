package `in`.ac.soet.connect.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Strictly on-device, app-private persistence for the Student Profile section.
 *
 * No cloud backend or network sync is involved, and nothing here is shared with the college
 * website. The persisted snapshot is exposed as a [StateFlow] so the
 * Settings form reflects saved/cleared values immediately.
 */
class StudentProfilePreferences(context: Context) {

    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    private val _profile = MutableStateFlow(readProfile())
    val profile: StateFlow<StudentProfile> = _profile.asStateFlow()

    fun save(profile: StudentProfile): StudentProfile {
        val normalized = profile.normalized()
        preferences.edit {
            putString(KEY_FULL_NAME, normalized.fullName)
            putString(KEY_REGISTRATION, normalized.registrationNumber)
            putString(KEY_PHONE, normalized.phoneNumber)
            putString(KEY_BRANCH, normalized.branch)
            putString(KEY_SEMESTER_YEAR, normalized.semesterYear)
            putString(KEY_EMAIL, normalized.email)
        }
        _profile.value = normalized
        return normalized
    }

    fun clear() {
        preferences.edit { clear() }
        _profile.value = StudentProfile()
    }

    private fun readProfile(): StudentProfile = StudentProfile(
        fullName = preferences.getString(KEY_FULL_NAME, null).orEmpty(),
        registrationNumber = preferences.getString(KEY_REGISTRATION, null).orEmpty(),
        phoneNumber = preferences.getString(KEY_PHONE, null).orEmpty(),
        branch = preferences.getString(KEY_BRANCH, null).orEmpty(),
        semesterYear = preferences.getString(KEY_SEMESTER_YEAR, null).orEmpty(),
        email = preferences.getString(KEY_EMAIL, null).orEmpty(),
    )

    private companion object {
        const val PREFERENCES_NAME = "soet_connect_student_profile"
        const val KEY_FULL_NAME = "full_name"
        const val KEY_REGISTRATION = "registration_number"
        const val KEY_PHONE = "phone_number"
        const val KEY_BRANCH = "branch"
        const val KEY_SEMESTER_YEAR = "semester_year"
        const val KEY_EMAIL = "email"
    }
}
