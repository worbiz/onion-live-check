package app.onionlive.checker

import android.app.Application
import app.onionlive.checker.di.AppContainer
import app.onionlive.checker.di.DefaultAppContainer

class OnionLiveCheckApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }

    override fun onTerminate() {
        // Wird auf Geraeten seltener aufgerufen, ist aber die richtige Stelle,
        // um den Tor-Prozess sauber zu beenden.
        container.shutdown()
        super.onTerminate()
    }
}