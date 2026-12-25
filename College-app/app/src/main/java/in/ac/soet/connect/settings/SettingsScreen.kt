package `in`.ac.soet.connect.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ui.components.PlaceholderContent

/**
 * Placeholder for the settings tab.
 */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    PlaceholderContent(
        title = stringResource(R.string.settings_title),
        message = stringResource(R.string.settings_placeholder),
        icon = Icons.Filled.Settings,
        modifier = modifier,
    )
}
