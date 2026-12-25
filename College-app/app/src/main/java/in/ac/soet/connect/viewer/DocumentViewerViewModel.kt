package `in`.ac.soet.connect.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.ac.soet.connect.AppContainer

/**
 * Activity-scoped owner of the offline viewer load state. Actual document parsing happens on the
 * IO dispatcher through [DocumentPreviewLoader]; the Compose layer owns platform renderers
 * (PdfRenderer/BitmapFactory) and closes them when the viewer leaves composition.
 */
class DocumentViewerViewModel(
    private val loader: DocumentPreviewLoader,
) : ViewModel() {

    private var currentDocumentId: String? = null
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow<ViewerUiState>(ViewerUiState.Idle)
    val uiState: StateFlow<ViewerUiState> = _uiState.asStateFlow()

    fun open(documentId: String) {
        if (currentDocumentId == documentId && _uiState.value !is ViewerUiState.Idle) return
        load(documentId)
    }

    fun retry() {
        currentDocumentId?.let(::load)
    }

    fun close() {
        loadJob?.cancel()
        loadJob = null
        currentDocumentId = null
        _uiState.value = ViewerUiState.Idle
    }

    private fun load(documentId: String) {
        currentDocumentId = documentId
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = ViewerUiState.Loading(documentId)
            val result = try {
                withContext(Dispatchers.IO) { loader.load(documentId) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ViewerUiState.Error(
                    document = null,
                    format = ViewerFormat.UNSUPPORTED,
                    file = null,
                    reason = ViewerErrorReason.UNREADABLE,
                )
            }
            if (currentDocumentId == documentId) {
                _uiState.value = result
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DocumentViewerViewModel(
                    loader = DocumentPreviewLoader(
                        documentRepository = container.documentRepository,
                        documentStore = container.documentStore,
                    ),
                )
            }
        }
    }
}
