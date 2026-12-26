package `in`.ac.soet.connect.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ui.components.DeveloperCreditsSection

/**
 * Native Settings screen: local theme mode selector, on-device Student Profile form, developer
 * credits and disclaimer. Nothing here is injected into or changes the website loaded in the
 * WebView.
 */
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit,
    profile: StudentProfile,
    onSaveProfile: (StudentProfile) -> Unit,
    onClearProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fullName by rememberSaveable { mutableStateOf(profile.fullName) }
    var registrationNumber by rememberSaveable { mutableStateOf(profile.registrationNumber) }
    var phoneNumber by rememberSaveable { mutableStateOf(profile.phoneNumber) }
    var branch by rememberSaveable { mutableStateOf(profile.branch) }
    var semesterYear by rememberSaveable { mutableStateOf(profile.semesterYear) }
    var email by rememberSaveable { mutableStateOf(profile.email) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var statusMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val savedMessage = stringResource(R.string.settings_profile_saved)
    val clearedMessage = stringResource(R.string.settings_profile_cleared)

    LaunchedEffect(profile) {
        fullName = profile.fullName
        registrationNumber = profile.registrationNumber
        phoneNumber = profile.phoneNumber
        branch = profile.branch
        semesterYear = profile.semesterYear
        email = profile.email
    }

    val phoneValidation = remember(phoneNumber) {
        StudentProfileValidation.validatePhone(phoneNumber)
    }
    val phoneInvalid = phoneValidation.isError
    val hasAnyProfileData = !profile.isEmpty || listOf(
        fullName,
        registrationNumber,
        phoneNumber,
        branch,
        semesterYear,
        email,
    ).any { it.isNotBlank() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )

        Text(
            text = stringResource(R.string.settings_theme_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = mode == themeMode
                    val label = when (mode) {
                        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                onClick = { onThemeModeSelected(mode) },
                                role = Role.RadioButton,
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.settings_profile_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.settings_profile_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it },
            label = { Text(text = stringResource(R.string.settings_profile_full_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = registrationNumber,
            onValueChange = { registrationNumber = it },
            label = { Text(text = stringResource(R.string.settings_profile_registration)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = phoneNumber,
            onValueChange = { phoneNumber = it },
            label = { Text(text = stringResource(R.string.settings_profile_phone)) },
            isError = phoneInvalid,
            supportingText = if (phoneInvalid) {
                {
                    Text(text = stringResource(R.string.settings_profile_phone_invalid))
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = branch,
            onValueChange = { branch = it },
            label = { Text(text = stringResource(R.string.settings_profile_branch)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = semesterYear,
            onValueChange = { semesterYear = it },
            label = { Text(text = stringResource(R.string.settings_profile_semester_year)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text(text = stringResource(R.string.settings_profile_email)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                val normalized = StudentProfile(
                    fullName = fullName,
                    registrationNumber = registrationNumber,
                    phoneNumber = phoneNumber,
                    branch = branch,
                    semesterYear = semesterYear,
                    email = email,
                ).normalized()
                onSaveProfile(normalized)
                fullName = normalized.fullName
                registrationNumber = normalized.registrationNumber
                phoneNumber = normalized.phoneNumber
                branch = normalized.branch
                semesterYear = normalized.semesterYear
                email = normalized.email
                statusMessage = savedMessage
            },
            enabled = !phoneInvalid,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.settings_profile_save))
        }
        OutlinedButton(
            onClick = { showClearDialog = true },
            enabled = hasAnyProfileData,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.settings_profile_clear))
        }

        statusMessage?.let { message ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.settings_credits_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        DeveloperCreditsSection()

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.settings_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = {
                Text(text = stringResource(R.string.settings_profile_clear_title))
            },
            text = {
                Text(text = stringResource(R.string.settings_profile_clear_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        fullName = ""
                        registrationNumber = ""
                        phoneNumber = ""
                        branch = ""
                        semesterYear = ""
                        email = ""
                        onClearProfile()
                        statusMessage = clearedMessage
                    },
                ) {
                    Text(text = stringResource(R.string.settings_profile_clear_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(text = stringResource(R.string.settings_profile_clear_cancel))
                }
            },
        )
    }
}
