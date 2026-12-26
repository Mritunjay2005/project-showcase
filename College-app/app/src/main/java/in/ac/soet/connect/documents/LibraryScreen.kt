package `in`.ac.soet.connect.documents

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.ads.AdMobBanner
import `in`.ac.soet.connect.ads.AdMobConfig
import `in`.ac.soet.connect.ads.AdMobInitializer
import `in`.ac.soet.connect.ads.LibraryFullScreenAdOverlay
import `in`.ac.soet.connect.ui.categoryLabelRes
import `in`.ac.soet.connect.ui.components.ErrorState
import `in`.ac.soet.connect.ui.components.LoadingState

/**
 * Native document library: website downloads and imports from the phone, with automatic
 * categorization, search, category filters, sorting, manual rename/recategorization and deletion.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenDocument: (String) -> Unit,
    showAdBanner: Boolean,
    consumeLibraryFullScreenAd: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    var showLibraryFullScreenAd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (AdMobConfig.bannerAdsEnabled &&
            AdMobConfig.bannerAdUnitId != null &&
            !AdMobInitializer.failed.value &&
            consumeLibraryFullScreenAd()
        ) {
            showLibraryFullScreenAd = true
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        viewModel.importDocuments(uris)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val text = when (event) {
                is LibraryEvent.ImportFinished -> resources.getString(
                    R.string.library_import_summary,
                    event.imported,
                    event.duplicates,
                    event.failed,
                )
                LibraryEvent.DeleteFailed -> resources.getString(R.string.library_delete_failed)
                LibraryEvent.UpdateFailed -> resources.getString(R.string.library_update_failed)
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    var selectedDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDocument = state.documents.firstOrNull { it.id == selectedDocumentId }
    val pendingDeleteDocument = state.documents.firstOrNull { it.id == pendingDeleteId }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            LibrarySearchRow(
                query = state.filter.query,
                onQueryChange = viewModel::onQueryChange,
            )
            LibraryControlsRow(
                sort = state.filter.sort,
                isImporting = state.isImporting,
                onSortSelected = viewModel::onSortSelected,
                onImport = { importLauncher.launch(arrayOf("*/*")) },
            )
            CategoryFilterRow(
                selected = state.filter.category,
                onSelected = viewModel::onCategorySelected,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when {
                    state.loadFailed -> ErrorState(
                        title = stringResource(R.string.library_load_error_title),
                        message = stringResource(R.string.library_load_error_message),
                        onRetry = viewModel::retry,
                    )
                    state.isLoading -> LoadingState()
                    state.documents.isEmpty() -> LibraryEmptyState(
                        isImporting = state.isImporting,
                        onImport = { importLauncher.launch(arrayOf("*/*")) },
                    )
                    state.visibleDocuments.isEmpty() -> LibraryNoResultsState(
                        onClearFilters = viewModel::clearFilters,
                    )
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(items = state.visibleDocuments, key = { it.id }) { document ->
                            DocumentCard(
                                document = document,
                                onClick = { onOpenDocument(document.id) },
                                onDetailsClick = { selectedDocumentId = document.id },
                            )
                        }
                    }
                }
            }

            if (showAdBanner) {
                // Small anchored adaptive banner at the bottom of the Library content,
                // separated from the list and above the bottom navigation bar.
                AdMobBanner(modifier = Modifier.padding(vertical = 8.dp))
            }
        }

        if (showLibraryFullScreenAd) {
            LibraryFullScreenAdOverlay(
                onDismiss = { showLibraryFullScreenAd = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (selectedDocument != null) {
        DocumentDetailsDialog(
            document = selectedDocument,
            onDismiss = { selectedDocumentId = null },
            onSave = { title, category ->
                viewModel.saveDocument(selectedDocument.id, title, category)
                selectedDocumentId = null
            },
            onOpen = {
                selectedDocumentId = null
                onOpenDocument(selectedDocument.id)
            },
            onDeleteRequest = {
                pendingDeleteId = selectedDocument.id
                selectedDocumentId = null
            },
        )
    }

    if (pendingDeleteDocument != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(text = stringResource(R.string.library_delete_confirm_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.library_delete_confirm_message,
                        pendingDeleteDocument.title,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = pendingDeleteDocument.id
                        pendingDeleteId = null
                        viewModel.deleteDocument(id)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.library_delete_confirm_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(text = stringResource(R.string.library_cancel))
                }
            },
        )
    }
}

@Composable
private fun LibrarySearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text(text = stringResource(R.string.library_search_hint)) },
        leadingIcon = {
            Icon(imageVector = Icons.Filled.Search, contentDescription = null)
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.library_search_clear),
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
    )
}

@Composable
private fun LibraryControlsRow(
    sort: LibrarySortOption,
    isImporting: Boolean,
    onSortSelected: (LibrarySortOption) -> Unit,
    onImport: () -> Unit,
) {
    var sortExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            OutlinedButton(onClick = { sortExpanded = true }) {
                Text(text = stringResource(R.string.library_sort))
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = sortExpanded,
                onDismissRequest = { sortExpanded = false },
            ) {
                LibrarySortOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(sortLabelRes(option))) },
                        onClick = {
                            sortExpanded = false
                            onSortSelected(option)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        if (isImporting) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.library_importing),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Button(onClick = onImport) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.library_import))
            }
        }
    }
}

@Composable
private fun CategoryFilterRow(
    selected: DocumentCategory?,
    onSelected: (DocumentCategory?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = selected == null,
                onClick = { onSelected(null) },
                label = { Text(text = stringResource(R.string.library_category_all)) },
            )
        }
        items(items = DocumentCategory.entries, key = { it.name }) { category ->
            FilterChip(
                selected = selected == category,
                onClick = { onSelected(category) },
                label = { Text(text = stringResource(categoryLabelRes(category))) },
            )
        }
    }
}

@Composable
private fun DocumentCard(
    document: LibraryDocument,
    onClick: () -> Unit,
    onDetailsClick: () -> Unit,
) {
    val openActionLabel = stringResource(R.string.library_open)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = openActionLabel,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = typeBadge(document),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (document.fileName != document.title) {
                    Text(
                        text = document.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = stringResource(categoryLabelRes(document.category)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${DocumentFormatting.formatSize(document.sizeBytes)} · " +
                        DocumentFormatting.formatDate(document.acquiredAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = sourceLabel(document),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDetailsClick) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = stringResource(R.string.library_details_action),
                )
            }
        }
    }
}

@Composable
private fun LibraryEmptyState(
    isImporting: Boolean,
    onImport: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.List,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.library_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.library_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onImport, enabled = !isImporting) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(
                    if (isImporting) R.string.library_importing else R.string.library_import,
                ),
            )
        }
    }
}

@Composable
private fun LibraryNoResultsState(
    onClearFilters: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.library_no_results_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.library_no_results_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(onClick = onClearFilters) {
            Text(text = stringResource(R.string.library_clear_filters))
        }
    }
}

@Composable
private fun DocumentDetailsDialog(
    document: LibraryDocument,
    onDismiss: () -> Unit,
    onSave: (String, DocumentCategory) -> Unit,
    onOpen: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    var title by remember(document.id) { mutableStateOf(document.title) }
    var category by remember(document.id) { mutableStateOf(document.category) }
    var categoryExpanded by remember(document.id) { mutableStateOf(false) }
    var titleError by remember(document.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.library_details_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        titleError = false
                    },
                    label = { Text(text = stringResource(R.string.library_rename_label)) },
                    singleLine = true,
                    isError = titleError,
                    supportingText = if (titleError) {
                        { Text(text = stringResource(R.string.library_rename_blank)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = stringResource(R.string.library_category_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box {
                    OutlinedButton(
                        onClick = { categoryExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(categoryLabelRes(category)),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                        )
                    }
                    DropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false },
                    ) {
                        DocumentCategory.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(text = stringResource(categoryLabelRes(option))) },
                                onClick = {
                                    category = option
                                    categoryExpanded = false
                                },
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.library_file_name_format, document.fileName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val originalName = document.importDisplayName
                if (!originalName.isNullOrBlank() &&
                    originalName != document.title &&
                    originalName != document.fileName
                ) {
                    Text(
                        text = stringResource(R.string.library_original_name_format, originalName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val provider = document.importProviderLabel ?: document.importProvider
                if (document.origin == DocumentOrigin.IMPORT && !provider.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.library_import_provider_format, provider),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                document.importLastModified?.let { lastModified ->
                    Text(
                        text = stringResource(
                            R.string.library_import_last_modified_format,
                            DocumentFormatting.formatDateTime(lastModified),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${DocumentFormatting.formatSize(document.sizeBytes)} · " +
                        DocumentFormatting.formatDate(document.acquiredAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = sourceLabel(document),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpen) {
                    Text(text = stringResource(R.string.library_open))
                }
                TextButton(onClick = onDeleteRequest) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.library_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (title.isBlank()) {
                        titleError = true
                    } else {
                        onSave(title, category)
                    }
                },
            ) {
                Text(text = stringResource(R.string.library_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun sourceLabel(document: LibraryDocument): String = stringResource(
    R.string.library_source_label,
    when {
        document.origin == DocumentOrigin.IMPORT -> {
            val provider = document.importProviderLabel?.takeIf { it.isNotBlank() }
                ?: document.importProvider?.takeIf { it.isNotBlank() }
            if (provider != null) {
                stringResource(R.string.library_source_imported_from, provider)
            } else {
                stringResource(R.string.library_source_imported)
            }
        }
        !document.sourceHost.isNullOrBlank() -> document.sourceHost
        else -> stringResource(R.string.library_source_website)
    },
)

private fun typeBadge(document: LibraryDocument): String {
    val dot = document.fileName.lastIndexOf('.')
    val extension = if (dot >= 0 && dot < document.fileName.length - 1) {
        document.fileName.substring(dot + 1)
    } else {
        ""
    }
    return extension.uppercase(Locale.ROOT).take(4).ifEmpty { "FILE" }
}

private fun sortLabelRes(option: LibrarySortOption): Int = when (option) {
    LibrarySortOption.NEWEST -> R.string.library_sort_newest
    LibrarySortOption.OLDEST -> R.string.library_sort_oldest
    LibrarySortOption.NAME -> R.string.library_sort_name
    LibrarySortOption.LARGEST -> R.string.library_sort_largest
}
