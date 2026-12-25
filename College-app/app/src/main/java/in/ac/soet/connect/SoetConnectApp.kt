package `in`.ac.soet.connect

import android.app.Application
import `in`.ac.soet.connect.ads.AdMobInitializer

class SoetConnectApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.storage.ensureBaseDirectories()
        AdMobInitializer.ensureInitialized(this)
    }
}
