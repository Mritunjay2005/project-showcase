package `in`.ac.soet.connect.viewer

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.documents.DocumentFormatting
import `in`.ac.soet.connect.documents.DocumentOrigin
import `in`.ac.soet.connect.documents.LibraryDocument
import `in`.ac.soet.connect.sharing.DocumentSharingManager
import `in`.ac.soet.connect.ui.categoryLabelRes
import `in`.ac.soet.connect.ui.components.DeveloperCreditsFooter
import `in`.ac.soet.connect.ui.components.LoadingState

/**
 * Full-screen offline document viewer: PDFs via platform PdfRenderer, images via bitmap decoding
 * with downsampling/EXIF rotation, CSV/XLSX spreadsheets, DOCX/ODT/TXT text, and a safe fallback
 * with details, Share and Open with for unsupported or unreadable documents.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    documentId: String,
    viewModel: DocumentViewerViewModel,
    sharingManager: DocumentSharingManager,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val resources = LocalResources.current
    var showDetails by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(documentId) {
        viewModel.open(documentId)
    }
    BackHandler(onBack = onBack)

    val document = state.documentOrNull()
    val file = state.fileOrNull()

    val shareCurrent: () -> Unit = {
        if (document != null) {
            val result = sharingManager.share(context, document, file)
            val messageRes = when (result) {
                DocumentSharingManager.Result.Launched -> null
                DocumentSharingManager.Result.FileUnavailable -> R.string.viewer_share_unavailable
                DocumentSharingManager.Result.NoAppAvailable -> R.string.viewer_no_app
            }
            if (messageRes != null) {
                Toast.makeText(context, resources.getString(messageRes), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val openWithCurrent: () -> Unit = {
        if (document != null) {
            val result = sharingManager.openWith(context, document, file)
            val messageRes = when (result) {
                DocumentSharingManager.Result.Launched -> null
                DocumentSharingManager.Result.FileUnavailable -> R.string.viewer_open_unavailable
                DocumentSharingManager.Result.NoAppAvailable -> R.string.viewer_no_app
            }
            if (messageRes != null) {
                Toast.makeText(context, resources.getString(messageRes), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = document?.title ?: stringResource(R.string.viewer_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (document != null && document.fileName != document.title) {
                            Text(
                                text = document.fileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    if (document != null) {
                        IconButton(onClick = { showDetails = true }) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = stringResource(R.string.viewer_details_action),
                            )
                        }
                        IconButton(onClick = shareCurrent, enabled = file != null) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = stringResource(R.string.viewer_share_action),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            DeveloperCreditsFooter()
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (val current = state) {
                ViewerUiState.Idle, is ViewerUiState.Loading -> LoadingState(
                    message = stringResource(R.string.viewer_loading),
                )
                is ViewerUiState.Error -> ViewerErrorContent(
                    error = current,
                    onRetry = viewModel::retry,
                    onOpenWith = openWithCurrent,
                    onShare = shareCurrent,
                )
                is ViewerUiState.Ready -> when (val content = current.content) {
                    ViewerContent.Pdf -> PdfViewer(
                        documentId = current.document.id,
                        file = current.file,
                        onOpenWith = openWithCurrent,
                        onShare = shareCurrent,
                    )
                    ViewerContent.Image -> ImageViewer(
                        documentId = current.document.id,
                        documentTitle = current.document.title,
                        file = current.file,
                        onOpenWith = openWithCurrent,
                        onShare = shareCurrent,
                    )
                    is ViewerContent.Table -> SpreadsheetViewer(
                        table = content.table,
                        modifier = Modifier.fillMaxSize(),
                    )
                    is ViewerContent.Text -> TextViewer(
                        text = content.text,
                        modifier = Modifier.fillMaxSize(),
                    )
                    ViewerContent.Unsupported -> UnsupportedContent(
                        format = current.format,
                        document = current.document,
                        onOpenWith = openWithCurrent,
                        onShare = shareCurrent,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (showDetails && document != null) {
        ViewerDetailsDialog(
            document = document,
            format = ViewerFormats.classify(document.fileName, document.mimeType),
            onDismiss = { showDetails = false },
        )
    }
}

private fun ViewerUiState.documentOrNull(): LibraryDocument? = when (this) {
    is ViewerUiState.Ready -> document
    is ViewerUiState.Error -> document
    else -> null
}

private fun ViewerUiState.fileOrNull(): File? = when (this) {
    is ViewerUiState.Ready -> file
    is ViewerUiState.Error -> file
    else -> null
}

@Composable
private fun ViewerErrorContent(
    error: ViewerUiState.Error,
    onRetry: () -> Unit,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
) {
    val titleRes: Int
    val messageRes: Int
    when (error.reason) {
        ViewerErrorReason.DOCUMENT_NOT_FOUND -> {
            titleRes = R.string.viewer_error_not_found_title
            messageRes = R.string.viewer_error_not_found_message
        }
        ViewerErrorReason.FILE_MISSING -> {
            titleRes = R.string.viewer_error_missing_title
            messageRes = R.string.viewer_error_missing_message
        }
        ViewerErrorReason.FILE_MISMATCH -> {
            titleRes = R.string.viewer_error_mismatch_title
            messageRes = R.string.viewer_error_mismatch_message
        }
        ViewerErrorReason.TOO_LARGE -> {
            titleRes = R.string.viewer_error_too_large_title
            messageRes = R.string.viewer_error_too_large_message
        }
        ViewerErrorReason.UNREADABLE -> {
            titleRes = R.string.viewer_error_unreadable_title
            messageRes = R.string.viewer_error_unreadable_message
        }
        ViewerErrorReason.CORRUPT_OR_UNSUPPORTED -> {
            titleRes = R.string.viewer_error_corrupt_title
            messageRes = R.string.viewer_error_corrupt_message
        }
    }
    ViewerErrorPanel(
        title = stringResource(titleRes),
        message = stringResource(messageRes),
        showExternalActions = error.file != null,
        onRetry = onRetry,
        onOpenWith = onOpenWith,
        onShare = onShare,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun ViewerFallbackError(
    titleRes: Int,
    messageRes: Int,
    onRetry: () -> Unit,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ViewerErrorPanel(
        title = stringResource(titleRes),
        message = stringResource(messageRes),
        showExternalActions = true,
        onRetry = onRetry,
        onOpenWith = onOpenWith,
        onShare = onShare,
        modifier = modifier,
    )
}

@Composable
private fun ViewerErrorPanel(
    title: String,
    message: String,
    showExternalActions: Boolean,
    onRetry: () -> Unit,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showExternalActions) {
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onOpenWith) {
                    Text(text = stringResource(R.string.viewer_open_with_action))
                }
                OutlinedButton(onClick = onShare) {
                    Text(text = stringResource(R.string.viewer_share_action))
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onRetry) {
            Text(text = stringResource(R.string.retry))
        }
    }
}

@Composable
private fun UnsupportedContent(
    format: ViewerFormat,
    document: LibraryDocument,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.viewer_unsupported_title),
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.viewer_unsupported_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.viewer_type_format,
                formatTypeDescription(format, document),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onOpenWith) {
                Text(text = stringResource(R.string.viewer_open_with_action))
            }
            OutlinedButton(onClick = onShare) {
                Text(text = stringResource(R.string.viewer_share_action))
            }
        }
    }
}

@Composable
private fun PdfViewer(
    documentId: String,
    file: File,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var attempt by remember(documentId) { mutableIntStateOf(0) }
    val controller = remember(documentId, attempt) { PdfRendererController(file) }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    var pageCount by remember(controller) { mutableStateOf<Int?>(null) }
    var openFailed by remember(controller) { mutableStateOf(false) }

    LaunchedEffect(controller) {
        try {
            pageCount = controller.pageCount()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            openFailed = true
        }
    }

    if (openFailed) {
        ViewerFallbackError(
            titleRes = R.string.viewer_error_corrupt_title,
            messageRes = R.string.viewer_error_corrupt_message,
            onRetry = { attempt += 1 },
            onOpenWith = onOpenWith,
            onShare = onShare,
            modifier = modifier,
        )
        return
    }

    val count = pageCount
    if (count == null) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.viewer_pdf_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var currentPage by rememberSaveable(documentId) { mutableIntStateOf(0) }
    if (currentPage !in 0 until count) {
        currentPage = 0
    }
    var zoom by remember(documentId) { mutableFloatStateOf(1f) }
    var offset by remember(documentId) { mutableStateOf(Offset.Zero) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var renderAttempt by remember(documentId) { mutableIntStateOf(0) }
    var pageBitmap by remember(controller) { mutableStateOf<Bitmap?>(null) }
    var rendering by remember(controller) { mutableStateOf(true) }
    var renderFailed by remember(controller) { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val targetWidth = ((constraints.maxWidth.coerceAtLeast(320) * 1.5f).toInt())
            .coerceAtMost(ViewerLimits.MAX_PDF_RENDER_WIDTH)

        LaunchedEffect(controller, currentPage, targetWidth, renderAttempt) {
            rendering = true
            renderFailed = false
            try {
                pageBitmap = controller.renderPage(currentPage, targetWidth)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                pageBitmap = null
                renderFailed = true
            }
            rendering = false
        }

        if (renderFailed) {
            ViewerFallbackError(
                titleRes = R.string.viewer_error_corrupt_title,
                messageRes = R.string.viewer_error_corrupt_message,
                onRetry = { renderAttempt += 1 },
                onOpenWith = onOpenWith,
                onShare = onShare,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF121212))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoomChange, _ ->
                            val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
                            zoom = nextZoom
                            offset = if (nextZoom <= 1.001f) {
                                Offset.Zero
                            } else {
                                Offset(offset.x + pan.x, offset.y + pan.y)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                pageBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(
                            R.string.viewer_pdf_page_description,
                            currentPage + 1,
                            count,
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offset.x
                                translationY = offset.y
                            },
                        contentScale = ContentScale.Fit,
                    )
                }
                if (rendering) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.viewer_pdf_rendering_page),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                        )
                    }
                }
            }

            Surface(
                color = Color(0xCC000000),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            if (currentPage > 0) {
                                currentPage -= 1
                                zoom = 1f
                                offset = Offset.Zero
                            }
                        },
                        enabled = currentPage > 0,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.viewer_pdf_prev_page),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (zoom > 1.01f) {
                            TextButton(
                                onClick = {
                                    zoom = 1f
                                    offset = Offset.Zero
                                },
                            ) {
                                Text(
                                    text = stringResource(R.string.viewer_zoom_reset),
                                    color = Color.White,
                                )
                            }
                        }
                        val jumpDescription = stringResource(
                            R.string.viewer_pdf_page_jump_action,
                            currentPage + 1,
                            count,
                        )
                        TextButton(
                            onClick = { showJumpDialog = true },
                            modifier = Modifier.semantics {
                                contentDescription = jumpDescription
                            },
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.viewer_pdf_page_indicator,
                                    currentPage + 1,
                                    count,
                                ),
                                color = Color.White,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (currentPage < count - 1) {
                                currentPage += 1
                                zoom = 1f
                                offset = Offset.Zero
                            }
                        },
                        enabled = currentPage < count - 1,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.viewer_pdf_next_page),
                        )
                    }
                }
            }
        }

        if (showJumpDialog) {
            PdfJumpDialog(
                pageCount = count,
                initialPage = currentPage + 1,
                onDismiss = { showJumpDialog = false },
                onGoToPage = { page ->
                    currentPage = (page - 1).coerceIn(0, count - 1)
                    zoom = 1f
                    offset = Offset.Zero
                    showJumpDialog = false
                },
            )
        }
    }
}

@Composable
private fun PdfJumpDialog(
    pageCount: Int,
    initialPage: Int,
    onDismiss: () -> Unit,
    onGoToPage: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(initialPage.toString()) }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.viewer_pdf_jump_title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { value ->
                    input = value.filter(Char::isDigit).take(6)
                    invalid = false
                },
                label = { Text(text = stringResource(R.string.viewer_pdf_jump_label)) },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) {
                    {
                        Text(
                            text = stringResource(R.string.viewer_pdf_jump_invalid, pageCount),
                        )
                    }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val page = input.toIntOrNull()
                    if (page == null || page !in 1..pageCount) {
                        invalid = true
                    } else {
                        onGoToPage(page)
                    }
                },
            ) {
                Text(text = stringResource(R.string.viewer_pdf_jump_go))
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
private fun ImageViewer(
    documentId: String,
    documentTitle: String,
    file: File,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var attempt by remember(documentId) { mutableIntStateOf(0) }
    var bitmap by remember(documentId) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(documentId) { mutableStateOf(true) }
    var failure by remember(documentId) { mutableStateOf<ViewerErrorReason?>(null) }
    var zoom by remember(documentId) { mutableFloatStateOf(1f) }
    var offset by remember(documentId) { mutableStateOf(Offset.Zero) }

    // Unlike PDF pages (owned by the renderer cache), this decoded bitmap is owned solely by
    // the viewer and can be recycled as soon as it is replaced or leaves composition.
    DisposableEffect(bitmap) {
        val owned = bitmap
        onDispose {
            if (owned != null && !owned.isRecycled) {
                owned.recycle()
            }
        }
    }

    LaunchedEffect(file, attempt) {
        loading = true
        failure = null
        try {
            bitmap = withContext(Dispatchers.IO) { AndroidImageLoader.load(file) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: ViewerParseException) {
            bitmap = null
            failure = ViewerErrorReason.CORRUPT_OR_UNSUPPORTED
        } catch (_: OutOfMemoryError) {
            bitmap = null
            failure = ViewerErrorReason.TOO_LARGE
        } catch (_: Exception) {
            bitmap = null
            failure = ViewerErrorReason.CORRUPT_OR_UNSUPPORTED
        }
        loading = false
    }

    val errorReason = failure
    if (errorReason != null) {
        val titleRes = if (errorReason == ViewerErrorReason.TOO_LARGE) {
            R.string.viewer_error_too_large_title
        } else {
            R.string.viewer_error_corrupt_title
        }
        val messageRes = if (errorReason == ViewerErrorReason.TOO_LARGE) {
            R.string.viewer_error_too_large_message
        } else {
            R.string.viewer_error_corrupt_message
        }
        ViewerFallbackError(
            titleRes = titleRes,
            messageRes = messageRes,
            onRetry = { attempt += 1 },
            onOpenWith = onOpenWith,
            onShare = onShare,
            modifier = modifier,
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF121212))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
                    zoom = nextZoom
                    offset = if (nextZoom <= 1.001f) {
                        Offset.Zero
                    } else {
                        Offset(offset.x + pan.x, offset.y + pan.y)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = stringResource(
                    R.string.viewer_image_description,
                    documentTitle,
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = offset.x
                        translationY = offset.y
                    },
                contentScale = ContentScale.Fit,
            )
        }
        if (loading) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.viewer_image_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
        if (zoom > 1.01f) {
            Surface(
                color = Color(0xCC000000),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
            ) {
                TextButton(
                    onClick = {
                        zoom = 1f
                        offset = Offset.Zero
                    },
                ) {
                    Text(
                        text = stringResource(R.string.viewer_zoom_reset),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpreadsheetViewer(
    table: SpreadsheetTable,
    modifier: Modifier = Modifier,
) {
    val columnCount = table.rows.maxOfOrNull { it.size } ?: 0
    if (table.rows.isEmpty() || columnCount == 0) {
        ViewerMessageState(
            title = stringResource(R.string.viewer_table_empty),
            message = stringResource(R.string.viewer_table_empty_message),
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                table.sheetName?.takeIf { it.isNotBlank() }?.let { name ->
                    Text(
                        text = stringResource(R.string.viewer_table_sheet, name),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Text(
                    text = stringResource(R.string.viewer_table_summary, table.rows.size, columnCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (table.truncated) {
                    Text(
                        text = stringResource(R.string.viewer_table_truncated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(rememberScrollState()),
        ) {
            LazyColumn(
                modifier = Modifier
                    .width(CELL_WIDTH * columnCount.toFloat())
                    .fillMaxHeight(),
            ) {
                itemsIndexed(table.rows) { rowIndex, row ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (columnIndex in 0 until columnCount) {
                            val cell = row.getOrNull(columnIndex).orEmpty()
                            val cellColor = when {
                                rowIndex == 0 -> MaterialTheme.colorScheme.primaryContainer
                                (rowIndex + columnIndex) % 2 == 0 ->
                                    MaterialTheme.colorScheme.surface
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            Surface(
                                modifier = Modifier.width(CELL_WIDTH),
                                color = cellColor,
                            ) {
                                Text(
                                    text = cell,
                                    modifier = Modifier.padding(8.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (rowIndex == 0) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextViewer(
    text: ExtractedText,
    modifier: Modifier = Modifier,
) {
    if (text.text.isEmpty()) {
        ViewerMessageState(
            title = stringResource(R.string.viewer_format_text),
            message = stringResource(R.string.viewer_text_empty),
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier) {
        if (text.truncated) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.viewer_text_truncated),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = text.text,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ViewerMessageState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ViewerDetailsDialog(
    document: LibraryDocument,
    format: ViewerFormat,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.viewer_details_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailRow(
                    label = stringResource(R.string.viewer_detail_title),
                    value = document.title,
                )
                DetailRow(
                    label = stringResource(R.string.viewer_detail_file_name),
                    value = document.fileName,
                )
                val originalName = document.importDisplayName
                if (!originalName.isNullOrBlank() &&
                    originalName != document.title &&
                    originalName != document.fileName
                ) {
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_original_name),
                        value = originalName,
                    )
                }
                DetailRow(
                    label = stringResource(R.string.viewer_detail_type),
                    value = stringResource(formatLabelRes(format)),
                )
                if (document.mimeType.isNotBlank()) {
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_mime),
                        value = document.mimeType,
                    )
                }
                DetailRow(
                    label = stringResource(R.string.viewer_detail_size),
                    value = DocumentFormatting.formatSize(document.sizeBytes),
                )
                DetailRow(
                    label = stringResource(R.string.viewer_detail_category),
                    value = stringResource(categoryLabelRes(document.category)),
                )
                DetailRow(
                    label = stringResource(R.string.viewer_detail_source),
                    value = sourceDetail(document),
                )
                if (document.origin == DocumentOrigin.IMPORT) {
                    val provider = document.importProvider
                    val providerLabel = document.importProviderLabel
                    if (!provider.isNullOrBlank() && provider != providerLabel) {
                        DetailRow(
                            label = stringResource(R.string.viewer_detail_provider),
                            value = provider,
                        )
                    }
                }
                document.sourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_source_url),
                        value = url,
                    )
                }
                document.sourcePageTitle?.takeIf { it.isNotBlank() }?.let { title ->
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_source_page),
                        value = title,
                    )
                }
                document.sourcePageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_source_page_url),
                        value = url,
                    )
                }
                DetailRow(
                    label = stringResource(R.string.viewer_detail_added),
                    value = DocumentFormatting.formatDateTime(document.acquiredAt),
                )
                document.importLastModified?.let { modified ->
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_last_modified),
                        value = DocumentFormatting.formatDateTime(modified),
                    )
                }
                document.lastOpenedAt?.let { opened ->
                    DetailRow(
                        label = stringResource(R.string.viewer_detail_last_opened),
                        value = DocumentFormatting.formatDateTime(opened),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.viewer_close))
            }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun sourceDetail(document: LibraryDocument): String {
    return when {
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
    }
}

@Composable
private fun formatTypeDescription(format: ViewerFormat, document: LibraryDocument): String {
    val label = stringResource(formatLabelRes(format))
    val mime = document.mimeType.takeIf { it.isNotBlank() }
    return if (mime != null) "$label · $mime" else label
}

private fun formatLabelRes(format: ViewerFormat): Int = when (format) {
    ViewerFormat.PDF -> R.string.viewer_format_pdf
    ViewerFormat.IMAGE -> R.string.viewer_format_image
    ViewerFormat.CSV -> R.string.viewer_format_csv
    ViewerFormat.XLSX -> R.string.viewer_format_xlsx
    ViewerFormat.DOCX -> R.string.viewer_format_docx
    ViewerFormat.ODT -> R.string.viewer_format_odt
    ViewerFormat.TEXT -> R.string.viewer_format_text
    ViewerFormat.UNSUPPORTED -> R.string.viewer_format_unsupported
}

private val CELL_WIDTH = 140.dp
