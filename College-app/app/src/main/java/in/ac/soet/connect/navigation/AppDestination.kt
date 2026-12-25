package `in`.ac.soet.connect.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import `in`.ac.soet.connect.R

/**
 * Top-level destinations shown in the bottom navigation bar.
 * The first entry is the start destination.
 */
enum class AppDestination(
    val route: String,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    Website(
        route = "website",
        labelRes = R.string.tab_website,
        icon = Icons.Filled.Home,
    ),
    Library(
        route = "library",
        labelRes = R.string.tab_library,
        icon = Icons.AutoMirrored.Filled.List,
    ),
    History(
        route = "history",
        labelRes = R.string.tab_history,
        icon = Icons.Filled.DateRange,
    ),
    Settings(
        route = "settings",
        labelRes = R.string.tab_settings,
        icon = Icons.Filled.Settings,
    ),
}
