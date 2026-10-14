package app.onionlive.checker.probe

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.TorConnectionState
import app.onionlive.checker.tor.TorController

/**
 * Schnittstelle der Prueflogik fuer die Oberflaeche.
 *
 * Bewusst als Interface: die ViewModel bleiben dadurch ohne Tor- und
 * Netzabhaengigkeiten testbar.
 */
interface LiveChecker {
    suspend fun check(input: String): ProbeOutcome
}

/**
 * Standardimplementierung: verbindet Tor-Sitzung und [ProbeEngine].
 *
 * Ist Tor nicht bereit, wird **nicht** geprueft, sondern `TOR_UNAVAILABLE`
 * gemeldet - mit dem konkreten Fehlergrund fuer die Statusleiste.
 */
class DefaultLiveChecker(
    private val tor: TorController,
    private val engine: ProbeEngine = ProbeEngine(),
) : LiveChecker {

    override suspend fun check(input: String): ProbeOutcome {
        if (!tor.ensureReady()) {
            return ProbeOutcome(
                address = null,
                rawInput = input.trim(),
                status = CheckStatus.TOR_UNAVAILABLE,
                detail = tor.state.value.reasonName(),
            )
        }

        return engine.check(
            input = input,
            socksPort = tor.socksPort.value,
            torStateProvider = { tor.state.value },
        )
    }
}

/**
 * Stabiler Name des Tor-Zustands fuer Logs und technische Anzeigen.
 * Enthaelt keine Adressen und keine Netzwerkinformationen.
 */
fun TorConnectionState.reasonName(): String = when (this) {
    TorConnectionState.Idle -> "IDLE"
    TorConnectionState.Starting -> "STARTING"
    is TorConnectionState.Bootstrapping -> "BOOTSTRAPPING_$percent"
    TorConnectionState.Ready -> "READY"
    is TorConnectionState.Failed -> reason.name
}
