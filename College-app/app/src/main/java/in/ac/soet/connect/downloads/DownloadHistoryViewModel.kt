package `in`.ac.soet.connect.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import `in`.ac.soet.connect.AppContainer
import `in`.ac.soet.connect.documents.DocumentRepository
import `in`.ac.soet.connect.storage.DocumentStore

data class DownloadHistoryUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val items: List<DownloadHistoryItem> = emptyList(),
)

/**
 * Observes download records and resolves whether each completed record still has its library file.
 * History is only a download record; it never tracks academic progress.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadHistoryViewModel(
    private val downloadRepository: DownloadRepository,
    private val documentRepository: DocumentRepository,
    private val documentStore: DocumentStore,
) : ViewModel() {

    private sealed interface LoadState {
        data object Loading : LoadState
        data object Failed : LoadState
        data class Loaded(val items: List<DownloadHistoryItem>) : LoadState
    }

    private val retryTrigger = MutableStateFlow(0)

    private val historyFlow = retryTrigger.flatMapLatest {
        downloadRepository.observeAll()
            .map<List<DownloadItem>, LoadState> { items ->
                LoadState.Loaded(items.map { item -> toHistoryItem(item) })
            }
            .onStart { emit(LoadState.Loading) }
            .catch { emit(LoadState.Failed) }
            .flowOn(Dispatchers.IO)
    }

    val uiState: StateFlow<DownloadHistoryUiState> = historyFlow
        .map { load ->
            when (load) {
                LoadState.Loading -> DownloadHistoryUiState(isLoading = true)
                LoadState.Failed -> DownloadHistoryUiState(isLoading = false, loadFailed = true)
                is LoadState.Loaded -> DownloadHistoryUiState(isLoading = false, items = load.items)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadHistoryUiState())

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    private suspend fun toHistoryItem(item: DownloadItem): DownloadHistoryItem {
        val document = if (item.status == DownloadStatus.COMPLETED) {
            item.documentId?.let { documentRepository.getEntity(it) }
        } else {
            null
        }
        var fileExists = false
        var fileSizeMatches = false
        if (document != null) {
            val file = documentStore.resolve(document.relativePath)
            if (file != null && file.isFile) {
                fileExists = true
                fileSizeMatches = file.length() == document.sizeBytes
            }
        }
        return DownloadHistoryMapper.toHistoryItem(
            item = item,
            document = document,
            fileExists = fileExists,
            fileSizeMatches = fileSizeMatches,
        )
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DownloadHistoryViewModel(
                    downloadRepository = container.downloadRepository,
                    documentRepository = container.documentRepository,
                    documentStore = container.documentStore,
                )
            }
        }
    }
}
