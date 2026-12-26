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
    fun bannerVisibilityHonorsScreenViewerDownloadsAndReadiness() {
        assertTrue(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
                isLibraryOrHistoryScreen = true,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
                isLibraryOrHistoryScreen = false,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = false,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
                isLibraryOrHistoryScreen = true,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = false,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = false,
                isLibraryOrHistoryScreen = true,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = true,
                isDocumentOrSharingScreenOpen = false,
                isLibraryOrHistoryScreen = true,
            ),
        )
        assertFalse(
            AdBannerPolicy.shouldShowBanner(
                adsEnabled = true,
                downloadsLoaded = true,
                hasActiveDownloads = false,
                isDocumentOrSharingScreenOpen = true,
                isLibraryOrHistoryScreen = true,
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
        val navHost = source("navigation/SoetConnectNavHost.kt")
        assertFalse(mainScreen.contains("DeveloperCredits"))
        assertFalse("MainScreen must not host the banner", mainScreen.contains("AdMobBanner("))
        assertTrue(mainScreen.contains("modifier = Modifier.padding(innerPadding)"))
        assertTrue(mainScreen.contains("isDocumentOrSharingScreenOpen = activeDocumentId != null"))
        assertTrue(mainScreen.contains("currentRoute == AppDestination.Library.route"))
        assertTrue(mainScreen.contains("currentRoute == AppDestination.History.route"))
        assertTrue(mainScreen.contains("if (activeDocumentId != null)"))
        assertTrue(mainScreen.contains("DocumentViewerScreen("))
        assertTrue(navHost.contains("showAdBanner = showAdBanner"))

        val libraryScreen = source("documents/LibraryScreen.kt")
        val historyScreen = source("downloads/DownloadHistoryScreen.kt")
        listOf("documents/LibraryScreen.kt" to libraryScreen, "downloads/DownloadHistoryScreen.kt" to historyScreen)
            .forEach { (path, content) ->
                assertTrue("$path should conditionally render the banner", content.contains("if (showAdBanner)"))
                assertTrue("$path should render AdMobBanner", content.contains("AdMobBanner("))
                assertTrue("$path should separate the banner", content.contains("Modifier.padding(vertical = 8.dp)"))
            }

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
    fun bannerIsNativeLifecycleAwareAndAbsentFromWebsiteSettingsViewerAndSharing() {
        val mainScreen = source("navigation/MainScreen.kt")
        val navHost = source("navigation/SoetConnectNavHost.kt")
        assertTrue(mainScreen.contains("AdBannerPolicy.shouldShowBanner"))
        assertTrue(mainScreen.contains("showAdBanner = showAdBanner"))
        assertFalse(mainScreen.contains("AdMobBanner("))

        val libraryStart = navHost.indexOf("composable(AppDestination.Library.route)")
        val historyStart = navHost.indexOf("composable(AppDestination.History.route)")
        val settingsStart = navHost.indexOf("composable(AppDestination.Settings.route)")
        assertTrue(libraryStart in 0 until historyStart)
        assertTrue(historyStart in 0 until settingsStart)
        assertTrue(navHost.substring(libraryStart, historyStart).contains("showAdBanner = showAdBanner"))
        assertTrue(navHost.substring(historyStart, settingsStart).contains("showAdBanner = showAdBanner"))
        assertFalse(navHost.substring(settingsStart).contains("showAdBanner"))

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
            "settings/SettingsScreen.kt",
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

    @Test
    fun libraryFullScreenAdIsFirstOpenPerSessionMemoryOnlyWithBoundedCountdown() {
        assertEquals(5, LIBRARY_AD_MAX_DURATION_SECONDS)

        val session = LibraryAdSession()
        assertFalse(session.hasShown)
        assertTrue(session.consumeFirstOpen())
        assertTrue(session.hasShown)
        assertFalse(session.consumeFirstOpen())
        assertFalse(session.consumeFirstOpen())

        val freshSession = LibraryAdSession()
        assertFalse(freshSession.hasShown)
        assertTrue(freshSession.consumeFirstOpen())

        val sessionSource = source("ads/LibraryAdSession.kt")
        assertTrue(sessionSource.contains("private var consumed = false"))
        assertTrue(sessionSource.contains("fun consumeFirstOpen(): Boolean"))
        assertFalse(sessionSource.contains("SharedPreferences"))
        assertFalse(sessionSource.contains("DataStore"))
        assertFalse(sessionSource.contains("Room"))
        assertFalse(sessionSource.contains("File"))
        assertFalse(sessionSource.contains("firebase", ignoreCase = true))
        assertFalse(sessionSource.contains("http", ignoreCase = true))

        val viewModel = source("ads/AdDisplayViewModel.kt")
        assertTrue(viewModel.contains("private val libraryAdSession: LibraryAdSession"))
        assertTrue(viewModel.contains("fun consumeLibraryFullScreenAd(): Boolean = libraryAdSession.consumeFirstOpen()"))
        assertTrue(viewModel.contains("libraryAdSession = container.libraryAdSession"))

        val container = source("AppContainer.kt")
        assertTrue(container.contains("val libraryAdSession: LibraryAdSession = LibraryAdSession()"))

        val mainScreen = source("navigation/MainScreen.kt")
        assertTrue(mainScreen.contains("consumeLibraryFullScreenAd = remember(adDisplayViewModel)"))
        assertTrue(mainScreen.contains("{ adDisplayViewModel.consumeLibraryFullScreenAd() }"))
        assertTrue(mainScreen.contains("consumeLibraryFullScreenAd = consumeLibraryFullScreenAd"))

        val libraryScreen = source("documents/LibraryScreen.kt")
        assertTrue(libraryScreen.contains("LaunchedEffect(Unit)"))
        assertTrue(libraryScreen.contains("consumeLibraryFullScreenAd()"))
        assertTrue(libraryScreen.contains("showLibraryFullScreenAd = true"))
        assertTrue(libraryScreen.contains("if (showLibraryFullScreenAd)"))
        assertTrue(libraryScreen.contains("LibraryFullScreenAdOverlay("))
        assertTrue(libraryScreen.contains("onDismiss = { showLibraryFullScreenAd = false }"))

        val overlay = source("ads/LibraryFullScreenAdOverlay.kt")
        assertTrue(overlay.contains("durationSeconds: Int = LIBRARY_AD_MAX_DURATION_SECONDS"))
        assertTrue(overlay.contains("mutableIntStateOf(durationSeconds.coerceAtLeast(0))"))
        assertTrue(overlay.contains("while (remainingSeconds > 0)"))
        assertTrue(overlay.contains("delay(1_000L)"))
        assertTrue(overlay.contains("remainingSeconds -= 1"))
        assertTrue(overlay.contains("onDismiss()"))
        assertTrue(overlay.contains("stringResource(R.string.library_ad_countdown, remainingSeconds)"))
        assertTrue(overlay.contains("TextButton(onClick = onDismiss)"))
        assertTrue(overlay.contains("BackHandler(onBack = onDismiss)"))
        assertTrue(overlay.contains("AdMobConfig.bannerAdUnitId"))
        assertTrue(overlay.contains("AdMobConfig.bannerAdsEnabled"))
        assertFalse(overlay.contains("ca-app-pub"))
        assertEquals(1, Regex("""\.loadAd\(""").findAll(overlay).count())
        assertTrue(overlay.contains("sdkReady && !sdkFailed && loadState == FullScreenAdLoadState.LOADING"))
        assertTrue(overlay.contains("if (sdkFailed) onDismiss()"))
        val failureHandler = overlay.substringAfter("override fun onAdFailedToLoad")
            .substringBefore("onDispose")
        assertTrue(failureHandler.contains("onDismiss()"))
        assertFalse(failureHandler.contains("loadAd("))
        assertTrue(overlay.contains("LifecycleResumeEffect(adView)"))
        assertTrue(overlay.contains("adView.resume()"))
        assertTrue(overlay.contains("adView.pause()"))
        assertTrue(overlay.contains("adView.destroy()"))
        assertTrue(overlay.contains(".fillMaxSize()"))

        val navHost = source("navigation/SoetConnectNavHost.kt")
        assertTrue(navHost.contains("consumeLibraryFullScreenAd = consumeLibraryFullScreenAd"))
        assertFalse(source("website/WebsiteScreen.kt").contains("LibraryFullScreenAdOverlay"))
        assertFalse(source("settings/SettingsScreen.kt").contains("LibraryFullScreenAdOverlay"))

        val strings = projectFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("name=\"library_ad_overlay_title\">Advertisement<"))
        assertTrue(strings.contains("name=\"library_ad_countdown\">Closing in %1\$ds<"))
        assertTrue(strings.contains("name=\"library_ad_close\">Close<"))
        assertTrue(strings.contains("name=\"library_ad_loading\">"))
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
