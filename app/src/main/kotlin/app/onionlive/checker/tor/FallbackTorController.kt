package app.onionlive.checker.tor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.data.settings.TorSourcePreference

/**
 * Tor-Quelle mit Ausweichmöglichkeit.
 *
 * Reihenfolge im Modus [TorSourcePreference.AUTO]:
 * 1. Eingebettetes Tor - datensparsamste Variante, keine Fremd-App nötig
 * 2. Orbot, falls das eingebettete Tor das Netzwerk nicht erreicht
 *
 * Die Wahl ist **sichtbar**: [activeSource] zeigt, welche Quelle tatsächlich
 * genutzt wird. Ein stilles Umschalten wäre unhinweisend - gerade bei einem
 * Wechsel auf eine Fremd-App sollte der Nutzer wissen, was passiert.
 */
class FallbackTorController(
    private val embedded: TorController,
    private val orbot: OrbotSocksClient,
    private val settings: Flow<AppSettings>,
    private val scope: CoroutineScope,
) : TorController {

    private val _activeSource = MutableStateFlow<TorSource?>(null)
    override val activeSource: StateFlow<TorSource?> = _activeSource.asStateFlow()

    private val _state = MutableStateFlow<TorConnectionState>(TorConnectionState.Idle)
    override val state: StateFlow<TorConnectionState> = _state.asStateFlow()

    private val _socksPort = MutableStateFlow(0)
    override val socksPort: StateFlow<Int> = _socksPort.asStateFlow()

    private val lock = Mutex()

    /** Spiegelung des eingebetteten Tors, solange dieses die Quelle ist. */
    private var embeddedWatcher: Job? = null

    override suspend fun ensureReady(): Boolean = lock.withLock {
        val wunsch = settings.first().torSource

        // Bereits bereit? Quelle nicht wechseln.
        if (_state.value == TorConnectionState.Ready && _socksPort.value > 0) return true

        when (wunsch) {
            TorSourcePreference.EMBEDDED -> startEmbedded()
            TorSourcePreference.ORBOT -> useOrbot()
            // Erst das eigene Tor, dann Orbot als Ausweichweg.
            TorSourcePreference.AUTO -> startEmbedded() || useOrbot()
        }
    }

    private suspend fun useOrbot(): Boolean {
        val port = orbot.findPort() ?: return false
        if (port <= 0) return false

        _activeSource.value = TorSource.ORBOT
        _socksPort.value = port
        _state.value = TorConnectionState.Ready
        return true
    }

    /**
     * Startet das eingebettete Tor und richtet die Spiegelung ein.
     *
     * Schlaegt der Start fehl, wird die Quelle bewusst **nicht** gesetzt:
     * [useOrbot] darf dann uebernehmen.
     */
    private suspend fun startEmbedded(): Boolean {
        // Spiegelung schon **waehrend** des Starts: Sonst zeigt die
        // Statusleiste bis zum fertigen Bootstrap "Tor nicht gestartet" und
        // der Nutzer sieht keinen Fortschritt.
        watchEmbedded()
        if (!embedded.ensureReady()) {
            // Fehlerzustand sichtbar machen (sonst bleibt "Idle" stehen und die
            // echte Ursache - z. B. BOOTSTRAP_TIMEOUT - verschwindet).
            // In AUTO darf useOrbot() diesen Zustand bei Erfolg ueberschreiben.
            embeddedWatcher?.cancel()
            embeddedWatcher = null
            _activeSource.value = null
            _socksPort.value = 0
            _state.value = embedded.state.value
            return false
        }

        _activeSource.value = TorSource.EMBEDDED

        // Zustand und Port **synchron** uebernehmen, nicht erst ueber den
        // Beobachter: sonst waere ein zweiter Aufruf kurz danach (z. B. ein
        // Doppeltipp auf "Live Check") nicht als "laeuft bereits" erkannt
        // und wuerde Tor ein zweites Mal starten.
        _state.value = embedded.state.value
        _socksPort.value = embedded.socksPort.value

        return true
    }

    private fun watchEmbedded() {
        embeddedWatcher?.cancel()
        embeddedWatcher = scope.launch {
            embedded.state.collect { zustand ->
                // Waehrend eines Startversuchs ist die Quelle noch nicht
                // gesetzt (null) - auch dann den Fortschritt spiegeln.
                if (_activeSource.value == null || _activeSource.value == TorSource.EMBEDDED) {
                    _state.value = zustand
                    _socksPort.value = embedded.socksPort.value
                    if (zustand is TorConnectionState.Failed) {
                        // Der eingebettete Daemon ist gescheitert: die Wahl
                        // wird fuer den naechsten Versuch zurueckgesetzt.
                        _activeSource.value = null
                        _socksPort.value = 0
                    }
                }
            }
        }
    }

    override fun setKeepAlive(enabled: Boolean) {
        embedded.setKeepAlive(enabled)
    }

    override fun acquireUse() {
        embedded.acquireUse()
    }

    override fun releaseUse() {
        embedded.releaseUse()
    }

    override fun stop() {
        embeddedWatcher?.cancel()
        embeddedWatcher = null
        _activeSource.value = null
        _socksPort.value = 0
        _state.value = TorConnectionState.Idle
        embedded.stop()
    }
}
