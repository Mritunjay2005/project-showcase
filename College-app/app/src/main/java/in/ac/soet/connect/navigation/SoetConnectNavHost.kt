package `in`.ac.soet.connect.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import `in`.ac.soet.connect.documents.LibraryScreen
import `in`.ac.soet.connect.documents.LibraryViewModel
import `in`.ac.soet.connect.downloads.DownloadHistoryScreen
import `in`.ac.soet.connect.downloads.DownloadHistoryViewModel
import `in`.ac.soet.connect.settings.SettingsScreen
import `in`.ac.soet.connect.settings.StudentProfile
import `in`.ac.soet.connect.settings.ThemeMode
import `in`.ac.soet.connect.website.WebsiteScreen
import `in`.ac.soet.connect.website.WebsiteViewModel

@Composable
fun SoetConnectNavHost(
    navController: NavHostController,
    websiteViewModel: WebsiteViewModel,
    libraryViewModel: LibraryViewModel,
    downloadHistoryViewModel: DownloadHistoryViewModel,
    onOpenDocument: (String) -> Unit,
    themeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit,
    studentProfile: StudentProfile,
    onSaveStudentProfile: (StudentProfile) -> Unit,
    onClearStudentProfile: () -> Unit,
    showAdBanner: Boolean,
    consumeLibraryFullScreenAd: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = AppDestination.Website.route,
        modifier = modifier,
    ) {
        composable(AppDestination.Website.route) {
            WebsiteScreen(viewModel = websiteViewModel)
        }
        composable(AppDestination.Library.route) {
            LibraryScreen(
                viewModel = libraryViewModel,
                onOpenDocument = onOpenDocument,
                showAdBanner = showAdBanner,
                consumeLibraryFullScreenAd = consumeLibraryFullScreenAd,
            )
        }
        composable(AppDestination.History.route) {
            DownloadHistoryScreen(
                viewModel = downloadHistoryViewModel,
                onOpenDocument = onOpenDocument,
                showAdBanner = showAdBanner,
            )
        }
        composable(AppDestination.Settings.route) {
            SettingsScreen(
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected,
                profile = studentProfile,
                onSaveProfile = onSaveStudentProfile,
                onClearProfile = onClearStudentProfile,
            )
        }
    }
}
