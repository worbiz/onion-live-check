package app.onionlive.checker.probe

import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.TorConnectionState
import app.onionlive.checker.tor.TorController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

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
 * Standardimplementierung: verbindet Tor-Sitzung, Nutzereinstellungen und
 * [ProbeEngine].
 *
 * Die Einstellungen werden **pro Pruefung** gelesen, nicht einmal beim Start.
 * Sonst wuerde eine Aenderung erst nach einem Neustart wirken - bei einer App,
 * die ueber Tor arbeitet, waere das irrefuehrend.
 */
class DefaultLiveChecker(
    private val tor: TorController,
    private val settings: Flow<AppSettings>,
) : LiveChecker {

    override suspend fun check(input: String): ProbeOutcome = withContext(Dispatchers.IO) {
        tor.acquireUse()
        try {
            if (!tor.ensureReady()) {
                return@withContext ProbeOutcome(
                    address = null,
                    rawInput = input.trim(),
                    status = CheckStatus.TOR_UNAVAILABLE,
                    detail = tor.state.value.reasonName(),
                )
            }

            val config = ProbeConfig.from(settings.first())

            ProbeEngine(config).check(
                input = input,
                socksPort = tor.socksPort.value,
                torStateProvider = { tor.state.value },
            )
        } finally {
            tor.releaseUse()
        }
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
