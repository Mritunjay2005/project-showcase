package `in`.ac.soet.connect.ads

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import `in`.ac.soet.connect.downloads.DownloadStatus

class AdMobIntegrationTest {

    @Test
    fun usesOfficialTestIdsWhileProductionPlaceholdersStayDisabled() {
        assertEquals("ca-app-pub-3940256099942544~3347511713", AdMobConfig.TEST_APPLICATION_ID)
        assertEquals("ca-app-pub-3940256099942544/9214589741", AdMobConfig.TEST_BANNER_AD_UNIT_ID)
        assertFalse(AdMobConfig.PRODUCTION_ADS_ENABLED)
        assertFalse(AdMobConfig.productionAdsConfigured)
        assertTrue(AdMobConfig.bannerAdsEnabled)
        assertEquals(AdMobConfig.TEST_BANNER_AD_UNIT_ID, AdMobConfig.bannerAdUnitId)
        assertEquals(AdMobConfig.TEST_APPLICATION_ID, AdMobConfig.expectedManifestApplicationId)
        assertTrue(AdMobConfig.PRODUCTION_APPLICATION_ID.startsWith("REPLACE_"))
        assertTrue(AdMobConfig.PRODUCTION_BANNER_AD_UNIT_ID.startsWith("REPLACE_"))

        assertEquals(
            AdMobConfig.TEST_BANNER_AD_UNIT_ID,
            AdMobConfig.resolveBannerAdUnitId(
                productionAdsEnabled = false,
                productionApplicationId = AdMobConfig.PRODUCTION_APPLICATION_ID,
                productionBannerAdUnitId = AdMobConfig.PRODUCTION_BANNER_AD_UNIT_ID,
            ),
        )
        assertNull(
            AdMobConfig.resolveBannerAdUnitId(
                productionAdsEnabled = true,
                productionApplicationId = AdMobConfig.PRODUCTION_APPLICATION_ID,
                productionBannerAdUnitId = AdMobConfig.PRODUCTION_BANNER_AD_UNIT_ID,
            ),
        )
        val validAppId = "ca-app-pub-0000000000000000~0000000000"
        val validBannerId = "ca-app-pub-0000000000000000/0000000000"
        assertEquals(
            validBannerId,
            AdMobConfig.resolveBannerAdUnitId(
                productionAdsEnabled = true,
                productionApplicationId = validAppId,
                productionBannerAdUnitId = validBannerId,
            ),
        )
        assertNull(
            AdMobConfig.resolveBannerAdUnitId(
                productionAdsEnabled = true,
                productionApplicationId = "INVALID",
                productionBannerAdUnitId = validBannerId,
            ),
        )
        assertNull(
            AdMobConfig.resolveBannerAdUnitId(
                productionAdsEnabled = true,
                productionApplicationId = validAppId,
                productionBannerAdUnitId = "INVALID",
            ),
        )
    }

    @Test
    fun bannerVisibilityHonorsViewerDownloadsAndReadiness() {
        assertTrue(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = false,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = false,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = true,
                isDocumentOrSharingScreenOpen = false,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = true,
            ),
        )

        DownloadStatus.entries.forEach { status ->
            val expected = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING
            assertEquals("status $status", expected, AdBannerPolicy.isActiveDownload(status))
        }
        assertTrue(
            AdBannerPolicy.hasActiveDownloads(listOf(DownloadStatus.COMPLETED, DownloadStatus.DOWNLOADING)),
        )
        assertFalse(
            AdBannerPolicy.hasActiveDownloads(
                listOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.CANCELLED),
            ),
        )
    }

    @Test
    fun manifestAndGradleDeclareGoogleMobileAdsSdk() {
        val manifest = projectFile("src/main/AndroidManifest.xml").readText()
        val match = Regex(
            """android:name="com\.google\.android\.gms\.ads\.APPLICATION_ID"\s+android:value="([^"]+)"""",
        ).find(manifest)
        assertNotNull("Missing AdMob APPLICATION_ID metadata", match)
        assertEquals(AdMobConfig.expectedManifestApplicationId, match!!.groupValues[1])

        val catalog = projectFile("gradle/libs.versions.toml").readText()
        assertTrue(catalog.contains("play-services-ads"))
        assertTrue(catalog.contains("playServicesAds = \"25.6.0\""))
        val buildScript = projectFile("build.gradle.kts").readText()
        assertTrue(buildScript.contains("implementation(libs.google.mobile.ads)"))
        assertFalse(buildScript.contains("firebase", ignoreCase = true))

        val app = source("SoetConnectApp.kt")
        assertTrue(app.contains("AdMobInitializer.ensureInitialized(this)"))

        val initializer = source("ads/AdMobInitializer.kt")
        assertTrue(initializer.contains("compareAndSet(false, true)"))
        assertTrue(initializer.contains("runCatching"))
        assertTrue(initializer.contains("MobileAds.initialize(appContext)"))
        assertTrue(initializer.contains("_failed.value = true"))
        assertTrue(initializer.contains("val failed: StateFlow<Boolean>"))
    }

    @Test
    fun bannerIsSeparatedFromContentAndControlsAndReservesLoadingSpace() {
        val mainScreen = source("navigation/MainScreen.kt")
        val bottomBarStart = mainScreen.indexOf("bottomBar = {")
        val bannerStart = mainScreen.indexOf("AdMobBanner(")
        val creditsStart = mainScreen.indexOf("DeveloperCreditsFooter()")
        val navBarStart = mainScreen.indexOf("NavigationBar {")
        assertTrue(bottomBarStart in 0 until bannerStart)
        assertTrue(bannerStart < creditsStart)
        assertTrue(creditsStart < navBarStart)
        assertTrue(mainScreen.contains("modifier = Modifier.padding(vertical = 8.dp)"))
        assertTrue(mainScreen.contains("modifier = Modifier.padding(innerPadding)"))
        assertTrue(mainScreen.contains("isDocumentOrSharingScreenOpen = activeDocumentId != null"))
        assertTrue(mainScreen.contains("if (activeDocumentId != null)"))
        assertTrue(mainScreen.contains("DocumentViewerScreen("))

        val banner = source("ads/AdMobBanner.kt")
        assertEquals(1, Regex("""\.loadAd\(""").findAll(banner).count())
        assertTrue(banner.contains("loadState == BannerLoadState.LOADING"))
        assertTrue(banner.contains("if (loadState == BannerLoadState.LOADED)"))
        assertTrue(banner.contains("Modifier.height(reservedHeight)"))
        assertTrue(banner.contains("if (sdkFailed || loadState == BannerLoadState.FAILED) return"))
        assertTrue(banner.contains("sdkReady && !sdkFailed"))
        val failureHandler = banner.substringAfter("override fun onAdFailedToLoad")
            .substringBefore("onDispose")
        assertFalse(failureHandler.contains("loadAd("))
    }

    @Test
    fun bannerIsNativeLifecycleAwareAndAbsentFromWebsiteAndViewer() {
        val mainScreen = source("navigation/MainScreen.kt")
        assertTrue(mainScreen.contains("AdBannerPolicy.shouldShowBanner"))
        assertTrue(mainScreen.contains("if (showAdBanner)"))
        assertTrue(mainScreen.contains("AdMobBanner("))
        val bottomBarStart = mainScreen.indexOf("bottomBar = {")
        val navBarStart = mainScreen.indexOf("NavigationBar {")
        val bannerStart = mainScreen.indexOf("AdMobBanner(")
        assertTrue(bottomBarStart in 0 until bannerStart)
        assertTrue(bannerStart in 0 until navBarStart)

        val banner = source("ads/AdMobBanner.kt")
        assertTrue(banner.contains("getCurrentOrientationAnchoredAdaptiveBannerAdSize"))
        assertTrue(banner.contains("LaunchedEffect(adView, sdkReady)"))
        assertTrue(banner.contains("adView.loadAd(AdRequest.Builder().build())"))
        assertTrue(banner.contains("onAdFailedToLoad"))
        assertTrue(banner.contains("LifecycleResumeEffect(adView)"))
        assertTrue(banner.contains("adView.resume()"))
        assertTrue(banner.contains("adView.pause()"))
        assertTrue(banner.contains("adView.destroy()"))

        val forbidden = listOf("AdMob", "AdView", "MobileAds", "AdBanner", "AdRequest")
        val protectedSources = listOf(
            "website/WebsiteScreen.kt",
            "website/WebsiteViewModel.kt",
            "website/WebsiteUiState.kt",
            "website/LinkPolicy.kt",
            "viewer/DocumentViewerScreen.kt",
            "sharing/DocumentSharingManager.kt",
            "sharing/ShareFilePolicy.kt",
        )
        protectedSources.forEach { path ->
            val content = source(path)
            forbidden.forEach { marker ->
                assertFalse("$path must not reference $marker", content.contains(marker))
            }
        }
    }

    private fun source(relativePath: String): String =
        projectFile("src/main/java/in/ac/soet/connect/$relativePath").readText()

    private fun projectFile(relativePath: String): File {
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var directory: File? = start
        while (directory != null) {
            val direct = File(directory, relativePath)
            if (direct.isFile) return direct
            val underApp = File(directory, "app/$relativePath")
            if (underApp.isFile) return underApp
            directory = directory.parentFile
        }
        error("Could not locate $relativePath from $start")
    }
}
