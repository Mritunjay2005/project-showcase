package `in`.ac.soet.connect.ads

/**
 * Centralized AdMob configuration for the native app shell.
 *
 * Development/tests use Google's official demo IDs only. Production IDs are placeholders and
 * production ads remain disabled until real AdMob IDs are configured and
 * [PRODUCTION_ADS_ENABLED] is explicitly changed. AdMob is never used inside the college website.
 */
object AdMobConfig {
    /** Google's official sample AdMob application ID, for testing only. */
    const val TEST_APPLICATION_ID = "ca-app-pub-3940256099942544~3347511713"

    /** Google's official anchored adaptive banner test ad unit ID, for testing only. */
    const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"

    // Production placeholders only. Replace with the real IDs from the AdMob console before
    // enabling production ads; do not commit invented values here.
    const val PRODUCTION_APPLICATION_ID = "REPLACE_WITH_ADMOB_APPLICATION_ID"
    const val PRODUCTION_BANNER_AD_UNIT_ID = "REPLACE_WITH_ADMOB_BANNER_AD_UNIT_ID"

    /** Keep production ads disabled until actual production IDs are configured. */
    const val PRODUCTION_ADS_ENABLED = false

    private val applicationIdPattern = Regex("^ca-app-pub-\\d{16}~\\d{10}$")
    private val bannerAdUnitIdPattern = Regex("^ca-app-pub-\\d{16}/\\d{10}$")

    private fun isConfiguredApplicationId(id: String): Boolean =
        !id.startsWith("REPLACE_") && applicationIdPattern.matches(id)

    private fun isConfiguredBannerAdUnitId(id: String): Boolean =
        !id.startsWith("REPLACE_") && bannerAdUnitIdPattern.matches(id)

    /** True only when production mode is enabled and both production IDs are real IDs. */
    val productionAdsConfigured: Boolean
        get() = isConfiguredApplicationId(PRODUCTION_APPLICATION_ID) &&
            isConfiguredBannerAdUnitId(PRODUCTION_BANNER_AD_UNIT_ID)

    /** Whether AdMob initialization and ad requests are allowed. */
    val bannerAdsEnabled: Boolean
        get() = if (PRODUCTION_ADS_ENABLED) productionAdsConfigured else true

    /** Ad unit ID to request, or null when production is enabled but not configured. */
    val bannerAdUnitId: String?
        get() = resolveBannerAdUnitId(
            productionAdsEnabled = PRODUCTION_ADS_ENABLED,
            productionApplicationId = PRODUCTION_APPLICATION_ID,
            productionBannerAdUnitId = PRODUCTION_BANNER_AD_UNIT_ID,
        )

    /**
     * Application ID expected in the manifest metadata for the active mode. Development uses
     * Google's official sample app ID; production uses the configured production app ID.
     */
    val expectedManifestApplicationId: String
        get() = if (PRODUCTION_ADS_ENABLED && productionAdsConfigured) {
            PRODUCTION_APPLICATION_ID
        } else {
            TEST_APPLICATION_ID
        }

    internal fun resolveBannerAdUnitId(
        productionAdsEnabled: Boolean,
        productionApplicationId: String,
        productionBannerAdUnitId: String,
    ): String? = when {
        !productionAdsEnabled -> TEST_BANNER_AD_UNIT_ID
        isConfiguredApplicationId(productionApplicationId) &&
            isConfiguredBannerAdUnitId(productionBannerAdUnitId) ->
            productionBannerAdUnitId
        // Fail closed instead of requesting an ad with placeholder or invalid IDs.
        else -> null
    }
}
