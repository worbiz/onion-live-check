package app.onionlive.checker.tor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tor Lebenszyklus fuer die Oberflaeche.
 *
 * Tor laeuft **nicht** dauerhaft: Beim ersten Check wird der Daemon gestartet,
 * nach [idleTimeoutMs] ohne Aktivitaet wieder beendet. Das spart Akku und
 * hinterlaesst moeglichst wenig Spuren auf dem Geraet.
 */
interface TorController {

    /** Aktueller Zustand fuer die Statusleiste. */
    val state: StateFlow<TorConnectionState>

    /** Port des lokalen SOCKS-Servers, 0 solange Tor nicht laeuft. */
    val socksPort: StateFlow<Int>

    /**
     * Startet Tor bei Bedarf und wartet, bis es bereit ist.
     * @return true, wenn der SOCKS-Port benutzbar ist
     */
    suspend fun ensureReady(): Boolean

    /** Beendet Tor sofort. */
    fun stop()

    /**
     * Laesst Tor dauerhaft laufen (Einstellung). Standard ist aus: Tor
     * laeuft nur waehrend einer Pruefung und wird danach beendet.
     */
    fun setKeepAlive(enabled: Boolean)

    /** Welche Quelle aktuell genutzt wird; null, solange keine aktiv ist. */
    val activeSource: StateFlow<TorSource?>
}

/**
 * Standardimplementierung auf Basis von [TorRuntimeManager].
 *
 * @param scope Lebenszyklus-Scope; wird beim Beenden abgebrochen
 */
class TorSession(
    private val manager: TorRuntimeManager,
    private val scope: CoroutineScope,
    private val idleTimeoutMs: Long = TorRuntimeManager.IDLE_TIMEOUT_MS,
) : TorController {

    override val state: StateFlow<TorConnectionState> = manager.state
    override val socksPort: StateFlow<Int> = manager.socksPort

    // Die Quelle wird aus dem Zustand abgeleitet: TorSession umschliesst das
    // eingebettete Tor, es gibt hier keine andere Quelle.
    override val activeSource: StateFlow<TorSource?> =
        manager.state.map { if (it == TorConnectionState.Ready) TorSource.EMBEDDED else null }
            .stateIn(scope, SharingStarted.Eagerly, null)

    private var idleJob: Job? = null

    @Volatile
    private var keepAlive: Boolean = false

    /** Schützt die Sitzung vor parallelen Starts aus mehreren Coroutines. */
    private val lock = Mutex()

    override suspend fun ensureReady(): Boolean = lock.withLock {
        // Vorhandene Sitzung weiterverwenden
        if (state.value == TorConnectionState.Ready && socksPort.value > 0) {
            restartIdleTimer()
            return true
        }

        manager.start()

        // Bei auto() ist der SOCKS-Port erst bekannt, wenn Tor Listener meldet.
        // Nicht vorzeitig abbrechen - awaitReady() pollt bis Ready/Failed/Timeout.
        if (state.value is TorConnectionState.Failed) return false

        val ready = manager.awaitReady()
        if (ready) restartIdleTimer()
        ready
    }

    @Synchronized
    override fun setKeepAlive(enabled: Boolean) {
        keepAlive = enabled
        if (enabled) idleJob?.cancel() else restartIdleTimer()
    }

    @Synchronized
    override fun stop() {
        idleJob?.cancel()
        idleJob = null
        manager.stop()
    }

    private fun restartIdleTimer() {
        idleJob?.cancel()
        if (keepAlive) {
            // Soll dauerhaft laufen: kein Beenden nach Idle-Zeit
            return
        }
        idleJob = scope.launch {
            delay(idleTimeoutMs)
            // Nur beenden, wenn weiterhin niemand etwas anfordert
            if (isActive && state.value != TorConnectionState.Ready) return@launch
            manager.stop()
        }
    }
}

/**
 * Aufraeumen fuer Tests und fuer den Fall, dass die App beendet wird.
 */
class RecordingTorController(
    initial: TorConnectionState = TorConnectionState.Ready,
    private val port: Int = 19050,
) : TorController {
    private val _state = MutableStateFlow(initial)
    private val _port = MutableStateFlow(if (initial == TorConnectionState.Ready) port else 0)
    private val _source = MutableStateFlow<TorSource?>(if (initial == TorConnectionState.Ready) TorSource.EMBEDDED else null)

    override val state: StateFlow<TorConnectionState> = _state.asStateFlow()
    override val socksPort: StateFlow<Int> = _port.asStateFlow()
    override val activeSource: StateFlow<TorSource?> = _source.asStateFlow()

    fun setSource(next: TorSource?) {
        _source.value = next
    }

    var ensureReadyCalls: Int = 0
        private set
    var stopCalls: Int = 0
        private set
    var keepAliveCalls: Int = 0
        private set

    fun setState(next: TorConnectionState) {
        _state.value = next
        _port.value = if (next == TorConnectionState.Ready) port else 0
        _source.value = if (next == TorConnectionState.Ready) TorSource.EMBEDDED else null
    }

    override suspend fun ensureReady(): Boolean {
        ensureReadyCalls++
        return _state.value == TorConnectionState.Ready && _port.value > 0
    }

    override fun stop() {
        stopCalls++
        _state.value = TorConnectionState.Idle
        _port.value = 0
    }

    override fun setKeepAlive(enabled: Boolean) {
        keepAliveCalls++
    }
}