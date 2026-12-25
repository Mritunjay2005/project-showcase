package `in`.ac.soet.connect.website

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.downloads.DownloadStatusBanner
import `in`.ac.soet.connect.ui.components.ErrorState
import `in`.ac.soet.connect.ui.components.LoadingState

/**
 * Live college website hosted in an Android WebView.
 *
 * The website remains unmodified; this screen only provides browser capabilities,
 * progress/error feedback, pull-to-refresh and back navigation.
 */
@Composable
fun WebsiteScreen(
    viewModel: WebsiteViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity

    BackHandler(enabled = true) {
        if (!viewModel.goBack()) {
            activity?.finish()
        }
    }

    val indicatorColor = MaterialTheme.colorScheme.primary.toArgb()
    val indicatorBackground = MaterialTheme.colorScheme.surface.toArgb()
    val showWebView = state.error == null && state.hasLoadedOnce

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        ) {
            if (state.isLoading && state.error == null) {
                LinearProgressIndicator(
                    progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }

        DownloadStatusBanner(downloads = state.activeDownloads)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    SwipeRefreshLayout(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setColorSchemeColors(indicatorColor)
                        setProgressBackgroundColorSchemeColor(indicatorBackground)
                        setOnRefreshListener { viewModel.refresh() }
                        viewModel.bindContainer(this)
                    }
                },
                update = { swipeRefreshLayout ->
                    if (swipeRefreshLayout.isRefreshing != state.isRefreshing) {
                        swipeRefreshLayout.isRefreshing = state.isRefreshing
                    }
                    swipeRefreshLayout.visibility =
                        if (showWebView) View.VISIBLE else View.INVISIBLE
                },
                onRelease = { swipeRefreshLayout ->
                    swipeRefreshLayout.setOnRefreshListener(null)
                    viewModel.unbindContainer(swipeRefreshLayout)
                },
            )

            val error = state.error
            when {
                error != null -> {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        ErrorState(
                            message = stringResource(errorMessageRes(error.kind)),
                            onRetry = viewModel::retry,
                        )
                    }
                }
                !state.hasLoadedOnce -> {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        LoadingState()
                    }
                }
            }
        }
    }
}

private fun errorMessageRes(kind: WebsiteErrorKind): Int = when (kind) {
    WebsiteErrorKind.NO_CONNECTION -> R.string.error_offline
    WebsiteErrorKind.TIMEOUT -> R.string.error_timeout
    WebsiteErrorKind.SSL -> R.string.error_ssl
    WebsiteErrorKind.SERVER -> R.string.error_server
    WebsiteErrorKind.RENDERER -> R.string.error_renderer
    WebsiteErrorKind.GENERIC -> R.string.error_default_message
}
