package `in`.ac.soet.connect.ads

import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

private enum class BannerLoadState { LOADING, LOADED, FAILED }

/**
 * Small native anchored adaptive AdMob banner rendered in the app's Compose layout.
 *
 * The [AdView] is created once per ad unit/screen width/orientation, loaded once, paused and
 * resumed with the Android lifecycle, and destroyed when it leaves composition. The adaptive
 * banner's height is reserved while loading so ad delivery does not shift content; loading
 * failures collapse the banner to zero height, and no retry loop is triggered by recomposition.
 */
@Suppress("DEPRECATION") // Standard (small) anchored adaptive banner; large variant is taller.
@Composable
fun AdMobBanner(
    modifier: Modifier = Modifier,
) {
    if (!AdMobConfig.bannerAdsEnabled) return
    val adUnitId = AdMobConfig.bannerAdUnitId ?: return
    if (LocalInspectionMode.current) return

    val context = LocalContext.current
    val containerSize = LocalWindowInfo.current.containerSize
    if (containerSize.width <= 0 || containerSize.height <= 0) return
    val density = LocalDensity.current
    val widthDp = with(density) { containerSize.width.toDp().value.toInt() }.coerceAtLeast(1)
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
    var loadState by remember(adView) { mutableStateOf(BannerLoadState.LOADING) }
    val sdkReady by AdMobInitializer.ready.collectAsState()
    val sdkFailed by AdMobInitializer.failed.collectAsState()

    LifecycleResumeEffect(adView) {
        adView.resume()
        onPauseOrDispose { adView.pause() }
    }

    DisposableEffect(adView) {
        AdMobInitializer.ensureInitialized(context)
        adView.adListener = object : AdListener() {
            override fun onAdLoaded() {
                loadState = BannerLoadState.LOADED
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                loadState = BannerLoadState.FAILED
            }
        }
        onDispose {
            (adView.parent as? ViewGroup)?.removeView(adView)
            adView.destroy()
        }
    }

    LaunchedEffect(adView, sdkReady) {
        if (sdkReady && !sdkFailed && loadState == BannerLoadState.LOADING) {
            adView.loadAd(AdRequest.Builder().build())
        }
    }

    if (sdkFailed || loadState == BannerLoadState.FAILED) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (loadState == BannerLoadState.LOADED) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (loadState == BannerLoadState.LOADED) {
                            Modifier.wrapContentHeight()
                        } else {
                            Modifier.height(reservedHeight)
                        },
                    ),
                factory = { adView },
            )
        }
    }
}
