package `in`.ac.soet.connect.documents

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import `in`.ac.soet.connect.AppContainer

sealed interface LibraryEvent {
    data class ImportFinished(
        val imported: Int,
        val duplicates: Int,
        val failed: Int,
    ) : LibraryEvent

    data object DeleteFailed : LibraryEvent
    data object UpdateFailed : LibraryEvent
}

data class LibraryUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val documents: List<LibraryDocument> = emptyList(),
    val visibleDocuments: List<LibraryDocument> = emptyList(),
    val filter: LibraryFilterState = LibraryFilterState(),
    val isImporting: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: DocumentRepository,
    private val importManager: ImportManager,
) : ViewModel() {

    private sealed interface LoadState {
        data object Loading : LoadState
        data object Failed : LoadState
        data class Loaded(val documents: List<LibraryDocument>) : LoadState
    }

    private val filterState = MutableStateFlow(LibraryFilterState())
    private val isImporting = MutableStateFlow(false)
    private val retryTrigger = MutableStateFlow(0)
    private val _events = MutableSharedFlow<LibraryEvent>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    private val documentsFlow = retryTrigger.flatMapLatest {
        repository.observeAll()
            .map<List<LibraryDocument>, LoadState> { LoadState.Loaded(it) }
            .onStart { emit(LoadState.Loading) }
            .catch { emit(LoadState.Failed) }
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        documentsFlow,
        filterState,
        isImporting,
    ) { load, filter, importing ->
        when (load) {
            LoadState.Loading -> LibraryUiState(
                isLoading = true,
                filter = filter,
                isImporting = importing,
            )
            LoadState.Failed -> LibraryUiState(
                isLoading = false,
                loadFailed = true,
                filter = filter,
                isImporting = importing,
            )
            is LoadState.Loaded -> LibraryUiState(
                isLoading = false,
                documents = load.documents,
                visibleDocuments = LibraryQuery.apply(load.documents, filter),
                filter = filter,
                isImporting = importing,
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun onQueryChange(query: String) {
        filterState.update { it.copy(query = query) }
    }

    fun onCategorySelected(category: DocumentCategory?) {
        filterState.update { it.copy(category = category) }
    }

    fun onSortSelected(sort: LibrarySortOption) {
        filterState.update { it.copy(sort = sort) }
    }

    fun clearFilters() {
        filterState.update { it.copy(query = "", category = null) }
    }

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun saveDocument(id: String, newTitle: String, category: DocumentCategory) {
        viewModelScope.launch {
            val normalizedTitle = newTitle.trim().replace(whitespace, " ")
            if (normalizedTitle.isEmpty()) {
                _events.emit(LibraryEvent.UpdateFailed)
                return@launch
            }
            val saved = try {
                withContext(Dispatchers.IO) {
                    repository.updateDocument(id, normalizedTitle, category)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            if (!saved) {
                _events.emit(LibraryEvent.UpdateFailed)
            }
        }
    }

    fun deleteDocument(id: String) {
        viewModelScope.launch {
            val deleted = try {
                withContext(Dispatchers.IO) { repository.deleteDocument(id) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            if (!deleted) {
                _events.emit(LibraryEvent.DeleteFailed)
            }
        }
    }

    fun importDocuments(uris: List<Uri>) {
        if (uris.isEmpty() || isImporting.value) return
        isImporting.value = true
        viewModelScope.launch {
            try {
                val results = importManager.importAll(uris.map { it.toString() })
                val imported = results.count { it is ImportResult.Imported }
                val duplicates = results.count { it is ImportResult.Duplicate }
                val failed = results.count { it is ImportResult.Failed }
                _events.emit(LibraryEvent.ImportFinished(imported, duplicates, failed))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _events.emit(LibraryEvent.ImportFinished(0, 0, uris.size))
            } finally {
                isImporting.value = false
            }
        }
    }

    companion object {
        private val whitespace = Regex("\\s+")

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    repository = container.documentRepository,
                    importManager = container.importManager,
                )
            }
        }
    }
}
