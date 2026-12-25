package `in`.ac.soet.connect.ads

import android.content.Context
import com.google.android.gms.ads.MobileAds
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Initializes the Google Mobile Ads SDK once per process on a background thread.
 *
 * Banner loading waits for [ready] so the SDK is initialized first. When production ads are
 * enabled with missing or invalid IDs, initialization is skipped (fail closed).
 */
object AdMobInitializer {
    private val initializationStarted = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    fun ensureInitialized(context: Context) {
        if (!AdMobConfig.bannerAdsEnabled) return
        if (!initializationStarted.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch {
            runCatching {
                MobileAds.initialize(appContext) {
                    _ready.value = true
                }
            }.onFailure {
                // Fail closed: the banner releases its reserved space and makes no ad request.
                _failed.value = true
            }
        }
    }
}
