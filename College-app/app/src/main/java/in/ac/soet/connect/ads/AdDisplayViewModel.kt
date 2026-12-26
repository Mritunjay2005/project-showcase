package `in`.ac.soet.connect.ads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import `in`.ac.soet.connect.AppContainer
import `in`.ac.soet.connect.downloads.DownloadRepository

data class AdDisplayUiState(
    val downloadsLoaded: Boolean = false,
    val hasActiveDownloads: Boolean = false,
)

/**
 * Observes download status so the banner is never shown while a download is active. The initial
 * state hides the banner until the first Room emission, avoiding a request during an active
 * download already persisted on startup.
 */
class AdDisplayViewModel(
    downloadRepository: DownloadRepository,
    private val libraryAdSession: LibraryAdSession,
) : ViewModel() {

    val uiState: StateFlow<AdDisplayUiState> = downloadRepository.observeAll()
        .map { items ->
            AdDisplayUiState(
                downloadsLoaded = true,
                hasActiveDownloads = AdBannerPolicy.hasActiveDownloads(items.map { it.status }),
            )
        }
        .catch {
            // Fail closed: if download state cannot be observed, keep the banner hidden.
            emit(AdDisplayUiState(downloadsLoaded = false, hasActiveDownloads = false))
        }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AdDisplayUiState(),
        )

    /** Returns true only for the first Library open in this app session (memory only). */
    fun consumeLibraryFullScreenAd(): Boolean = libraryAdSession.consumeFirstOpen()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AdDisplayViewModel(
                    downloadRepository = container.downloadRepository,
                    libraryAdSession = container.libraryAdSession,
                )
            }
        }
    }
}
