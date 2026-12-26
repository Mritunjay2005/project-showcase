package `in`.ac.soet.connect.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ads.AdMobBanner
import `in`.ac.soet.connect.documents.DocumentFormatting
import `in`.ac.soet.connect.ui.components.ErrorState
import `in`.ac.soet.connect.ui.components.LoadingState

/**
 * Download history tab: a record of website download attempts with status, source, size, time and
 * error details. Completed records whose library file was deleted or is missing are shown
 * gracefully instead of failing.
 */
@Composable
fun DownloadHistoryScreen(
    viewModel: DownloadHistoryViewModel,
    onOpenDocument: (String) -> Unit,
    showAdBanner: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.history_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.loadFailed -> ErrorState(
                    title = stringResource(R.string.history_load_error_title),
                    message = stringResource(R.string.history_load_error_message),
                    onRetry = viewModel::retry,
                )
                state.isLoading -> LoadingState()
                state.items.isEmpty() -> HistoryEmptyState()
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items = state.items, key = { it.id }) { item ->
                        HistoryCard(
                            item = item,
                            onOpenDocument = onOpenDocument,
                        )
                    }
                }
            }
        }

        if (showAdBanner) {
            // Small anchored adaptive banner at the bottom of the History content,
            // separated from the list and above the bottom navigation bar.
            AdMobBanner(modifier = Modifier.padding(vertical = 8.dp))
        }
    }
}

@Composable
private fun HistoryCard(
    item: DownloadHistoryItem,
    onOpenDocument: (String) -> Unit,
) {
    val documentId = item.documentId
    val canOpen = item.fileState == HistoryFileState.AVAILABLE && documentId != null
    val openDocument = { if (documentId != null) onOpenDocument(documentId) }
    val openActionLabel = stringResource(R.string.library_open)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canOpen) {
                    Modifier.clickable(
                        onClickLabel = openActionLabel,
                        role = Role.Button,
                        onClick = openDocument,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.documentName
                            ?: stringResource(R.string.download_document_fallback),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = DownloadHistoryFormatting.formatDateTime(
                            DownloadHistoryFormatting.timestamp(item),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusBadge(status = item.status)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.history_source_label,
                    item.sourceHost ?: item.sourceUrl,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.sourcePageTitle?.let { pageTitle ->
                Text(
                    text = stringResource(R.string.history_source_page_label, pageTitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(
                    R.string.history_size_label,
                    item.sizeBytes?.let { DocumentFormatting.formatSize(it) }
                        ?: stringResource(R.string.history_size_unknown),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (item.status == DownloadStatus.FAILED || item.errorCode != null) {
                Spacer(modifier = Modifier.height(6.dp))
                val errorRes = item.errorCode?.messageRes() ?: R.string.download_error_generic
                val errorText = stringResource(errorRes)
                Text(
                    text = stringResource(R.string.history_error_label, errorText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                val detail = item.errorMessage
                if (!detail.isNullOrBlank() && detail != errorText) {
                    Text(
                        text = stringResource(R.string.history_error_detail_label, detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            when (item.fileState) {
                HistoryFileState.DELETED -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.history_file_deleted),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                HistoryFileState.MISSING -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.history_file_missing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                HistoryFileState.AVAILABLE -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(onClick = openDocument) {
                        Text(text = stringResource(R.string.library_open))
                    }
                }
                HistoryFileState.NOT_APPLICABLE -> Unit
            }
        }
    }
}

@Composable
private fun StatusBadge(status: DownloadStatus) {
    val containerColor: Color
    val contentColor: Color
    when (status) {
        DownloadStatus.COMPLETED -> {
            containerColor = MaterialTheme.colorScheme.primaryContainer
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        }
        DownloadStatus.FAILED -> {
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        }
        DownloadStatus.CANCELLED -> {
            containerColor = MaterialTheme.colorScheme.surfaceVariant
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
            containerColor = MaterialTheme.colorScheme.secondaryContainer
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        }
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
    ) {
        Text(
            text = stringResource(statusLabelRes(status)),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun HistoryEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.DateRange,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.history_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun statusLabelRes(status: DownloadStatus): Int = when (status) {
    DownloadStatus.QUEUED -> R.string.history_status_queued
    DownloadStatus.DOWNLOADING -> R.string.history_status_downloading
    DownloadStatus.COMPLETED -> R.string.history_status_completed
    DownloadStatus.FAILED -> R.string.history_status_failed
    DownloadStatus.CANCELLED -> R.string.history_status_cancelled
}
