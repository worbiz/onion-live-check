package app.onionlive.checker.di

import android.content.Context
import app.onionlive.checker.probe.DefaultLiveChecker
import app.onionlive.checker.probe.LiveChecker
import app.onionlive.checker.probe.ProbeEngine
import app.onionlive.checker.tor.TorRuntimeManager
import app.onionlive.checker.tor.TorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Schlanker Service-Locator statt eines DI-Frameworks.
 *
 * Bewusste Entscheidung fuer M3: die Abhaengigkeiten sind zahlreich, aber
 * ueberschaubar. Der Umstieg auf Hilt erfolgt mit der Datenbank (M4), wo ohnehin
 * ein Annotationsprozessor eingefuehrt wird - bis dahin bleibt der Build
 * frei von Kompilierungsaufwand ohne Nutzen.
 */
interface AppContainer {
    val checker: LiveChecker
    val tor: TorSession

    fun shutdown()
}

class DefaultAppContainer(
    private val applicationContext: Context,
) : AppContainer {

    /** Lebenszyklus-Scope fuer Tor-Aufgaben. */
    private val scope = CoroutineScope(SupervisorJob())

    private val torManager = TorRuntimeManager(applicationContext)

    override val tor: TorSession = TorSession(torManager, scope)

    override val checker: LiveChecker = DefaultLiveChecker(
        tor = tor,
        engine = ProbeEngine(),
    )

    override fun shutdown() {
        scope.cancel()
        torManager.stop()
    }
}
