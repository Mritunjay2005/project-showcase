package `in`.ac.soet.connect

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import `in`.ac.soet.connect.ads.AdDisplayViewModel
import `in`.ac.soet.connect.documents.LibraryViewModel
import `in`.ac.soet.connect.downloads.DownloadHistoryViewModel
import `in`.ac.soet.connect.navigation.MainScreen
import `in`.ac.soet.connect.settings.SettingsViewModel
import `in`.ac.soet.connect.ui.theme.SoetConnectTheme
import `in`.ac.soet.connect.viewer.DocumentViewerViewModel
import `in`.ac.soet.connect.website.WebsiteViewModel

class MainActivity : ComponentActivity() {

    private val websiteViewModel: WebsiteViewModel by viewModels()
    private val libraryViewModel: LibraryViewModel by viewModels {
        LibraryViewModel.factory((application as SoetConnectApp).container)
    }
    private val downloadHistoryViewModel: DownloadHistoryViewModel by viewModels {
        DownloadHistoryViewModel.factory((application as SoetConnectApp).container)
    }
    private val viewerViewModel: DocumentViewerViewModel by viewModels {
        DocumentViewerViewModel.factory((application as SoetConnectApp).container)
    }
    private val adDisplayViewModel: AdDisplayViewModel by viewModels {
        AdDisplayViewModel.factory((application as SoetConnectApp).container)
    }
    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModel.factory((application as SoetConnectApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by settingsViewModel.themeMode.collectAsState()
            val studentProfile by settingsViewModel.profile.collectAsState()
            val darkTheme = themeMode.isDark(isSystemInDarkTheme())
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            SoetConnectTheme(darkTheme = darkTheme) {
                val context = LocalContext.current
                val resources = LocalResources.current
                LaunchedEffect(websiteViewModel) {
                    websiteViewModel.messages.collect { message ->
                        val text = if (message.formatArgs.isEmpty()) {
                            resources.getString(message.resId)
                        } else {
                            resources.getString(message.resId, *message.formatArgs.toTypedArray())
                        }
                        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                    }
                }
                MainScreen(
                    websiteViewModel = websiteViewModel,
                    libraryViewModel = libraryViewModel,
                    downloadHistoryViewModel = downloadHistoryViewModel,
                    viewerViewModel = viewerViewModel,
                    adDisplayViewModel = adDisplayViewModel,
                    documentSharingManager = (application as SoetConnectApp)
                        .container.documentSharingManager,
                    themeMode = themeMode,
                    onThemeModeSelected = settingsViewModel::setThemeMode,
                    studentProfile = studentProfile,
                    onSaveStudentProfile = settingsViewModel::saveProfile,
                    onClearStudentProfile = settingsViewModel::clearProfile,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        websiteViewModel.onResume()
    }

    override fun onPause() {
        websiteViewModel.onPause()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        websiteViewModel.onStop()
    }
}
