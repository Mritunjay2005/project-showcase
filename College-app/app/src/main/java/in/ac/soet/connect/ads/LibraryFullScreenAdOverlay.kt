package `in`.ac.soet.connect.ads

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import kotlinx.coroutines.delay
import `in`.ac.soet.connect.R

private enum class FullScreenAdLoadState { LOADING, LOADED }

/**
 * Full-screen native ad container shown over the Library area on the first Library open of an
 * app session. It displays an official-test anchored adaptive AdView, a visible 5s -> 0s
 * countdown, and a Close action, and it always dismisses itself at [LIBRARY_AD_MAX_DURATION_SECONDS]
 * (or immediately on ad/SDK load failure). No ad code is injected into the website or WebView.
 */
@Suppress("DEPRECATION") // Small anchored adaptive unit; matches the app's official test banner ID.
@Composable
fun LibraryFullScreenAdOverlay(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    durationSeconds: Int = LIBRARY_AD_MAX_DURATION_SECONDS,
) {
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    val adUnitId = if (AdMobConfig.bannerAdsEnabled) AdMobConfig.bannerAdUnitId else null
    if (adUnitId == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    var remainingSeconds by remember(durationSeconds) {
        mutableIntStateOf(durationSeconds.coerceAtLeast(0))
    }
    LaunchedEffect(durationSeconds) {
        if (durationSeconds <= 0) {
            onDismiss()
            return@LaunchedEffect
        }
        while (remainingSeconds > 0) {
            delay(1_000L)
            remainingSeconds -= 1
        }
        onDismiss()
    }

    val containerSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val widthDp = with(density) {
        containerSize.width.toDp().value.toInt()
    }.coerceAtLeast(1)
    val isLandscape = containerSize.width >= containerSize.height
    val adSize = remember(adUnitId, widthDp, isLandscape) {
        AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
    }
    val adView = remember(adUnitId, widthDp, isLandscape) {
        AdView(context).apply {
            this.adUnitId = adUnitId
            setAdSize(adSize)
        }
    }
    val reservedHeight = adSize.height.coerceAtLeast(0).dp
    var loadState by remember(adView) {
        mutableStateOf(FullScreenAdLoadState.LOADING)
    }
    val sdkReady by AdMobInitializer.ready.collectAsState()
    val sdkFailed by AdMobInitializer.failed.collectAsState()
    val inspectionMode = LocalInspectionMode.current

    LaunchedEffect(sdkFailed) {
        if (sdkFailed) onDismiss()
    }

    LifecycleResumeEffect(adView) {
        adView.resume()
        onPauseOrDispose { adView.pause() }
    }

    DisposableEffect(adView) {
        AdMobInitializer.ensureInitialized(context)
        adView.adListener = object : AdListener() {
            override fun onAdLoaded() {
                loadState = FullScreenAdLoadState.LOADED
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                // Never leave the user looking at a blank locked screen.
                onDismiss()
            }
        }
        onDispose {
            (adView.parent as? ViewGroup)?.removeView(adView)
            adView.destroy()
        }
    }

    LaunchedEffect(adView, sdkReady) {
        if (!inspectionMode && sdkReady && !sdkFailed && loadState == FullScreenAdLoadState.LOADING) {
            adView.loadAd(AdRequest.Builder().build())
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val paneTitleText = stringResource(R.string.library_ad_overlay_title)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .semantics { paneTitle = paneTitleText }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {},
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.library_ad_overlay_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.library_ad_countdown, remainingSeconds),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.library_ad_close))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (loadState == FullScreenAdLoadState.LOADED) {
                                        Modifier.wrapContentHeight()
                                    } else {
                                        Modifier.height(reservedHeight.coerceAtLeast(50.dp))
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!inspectionMode) {
                                AndroidView(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (loadState == FullScreenAdLoadState.LOADED) {
                                                Modifier.wrapContentHeight()
                                            } else {
                                                Modifier.fillMaxSize()
                                            },
                                        ),
                                    factory = { adView },
                                )
                            }
                            if (loadState == FullScreenAdLoadState.LOADING) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_ad_loading),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
