package `in`.ac.soet.connect.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ads.AdBannerPolicy
import `in`.ac.soet.connect.ads.AdDisplayViewModel
import `in`.ac.soet.connect.ads.AdMobConfig
import `in`.ac.soet.connect.documents.LibraryViewModel
import `in`.ac.soet.connect.downloads.DownloadHistoryViewModel
import `in`.ac.soet.connect.sharing.DocumentSharingManager
import `in`.ac.soet.connect.settings.StudentProfile
import `in`.ac.soet.connect.settings.ThemeMode
import `in`.ac.soet.connect.viewer.DocumentViewerScreen
import `in`.ac.soet.connect.viewer.DocumentViewerViewModel
import `in`.ac.soet.connect.website.WebsiteViewModel

/**
 * Main app screen: top app bar, bottom navigation and the nav host for top-level tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    websiteViewModel: WebsiteViewModel,
    libraryViewModel: LibraryViewModel,
    downloadHistoryViewModel: DownloadHistoryViewModel,
    viewerViewModel: DocumentViewerViewModel,
    adDisplayViewModel: AdDisplayViewModel,
    documentSharingManager: DocumentSharingManager,
    themeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit,
    studentProfile: StudentProfile,
    onSaveStudentProfile: (StudentProfile) -> Unit,
    onClearStudentProfile: () -> Unit,
) {
    var openDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    val closeViewer: () -> Unit = {
        openDocumentId = null
        viewerViewModel.close()
    }

    val activeDocumentId = openDocumentId
    val adDisplayState by adDisplayViewModel.uiState.collectAsState()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.Website.route
    val showAdBanner = AdBannerPolicy.shouldShowBanner(
        adsEnabled = AdMobConfig.bannerAdsEnabled,
        downloadsLoaded = adDisplayState.downloadsLoaded,
        hasActiveDownloads = adDisplayState.hasActiveDownloads,
        isDocumentOrSharingScreenOpen = activeDocumentId != null,
        isLibraryOrHistoryScreen = currentRoute == AppDestination.Library.route ||
            currentRoute == AppDestination.History.route,
    )
    val consumeLibraryFullScreenAd = remember(adDisplayViewModel) {
        { adDisplayViewModel.consumeLibraryFullScreenAd() }
    }

    val navigateTo: (AppDestination) -> Unit = { destination ->
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BackHandler(
        enabled = activeDocumentId == null && currentRoute != AppDestination.Website.route,
    ) {
        navigateTo(AppDestination.Website)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = stringResource(R.string.app_name)) },
                    actions = {
                        if (currentRoute == AppDestination.Website.route) {
                            TextButton(onClick = websiteViewModel::openCurrentPageInBrowser) {
                                Text(text = stringResource(R.string.open_in_browser))
                            }
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    AppDestination.entries.forEach { destination ->
                        val selected = currentRoute == destination.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navigateTo(destination)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(text = stringResource(destination.labelRes)) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            SoetConnectNavHost(
                navController = navController,
                websiteViewModel = websiteViewModel,
                libraryViewModel = libraryViewModel,
                downloadHistoryViewModel = downloadHistoryViewModel,
                onOpenDocument = { documentId -> openDocumentId = documentId },
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected,
                studentProfile = studentProfile,
                onSaveStudentProfile = onSaveStudentProfile,
                onClearStudentProfile = onClearStudentProfile,
                showAdBanner = showAdBanner,
                consumeLibraryFullScreenAd = consumeLibraryFullScreenAd,
                modifier = Modifier.padding(innerPadding),
            )
        }

        if (activeDocumentId != null) {
            DocumentViewerScreen(
                documentId = activeDocumentId,
                viewModel = viewerViewModel,
                sharingManager = documentSharingManager,
                onBack = closeViewer,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
