package app.onionlive.checker.tor

import android.util.Log
import app.onionlive.checker.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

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

    /** Markiert Tor als aktiv genutzt (verhindert Idle-Stopp waehrend Pruefung). */
    fun acquireUse() {}

    /** Gibt eine aktive Nutzung frei. */
    fun releaseUse() {}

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
    /**
     * Liest die aktuelle Bridge-/Guard-Konfiguration. Bewusst suspendierend:
     * Die verschluesselte Bridge-Datei und DataStore werden erst gelesen, wenn
     * sie wirklich gebraucht werden - und nie auf dem Hauptthread.
     */
    private val launchConfig: suspend () -> TorLaunchConfig = { TorLaunchConfig() },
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

    /** Aktive Pruefungen; waehrenddessen darf Tor nicht per Idle-Timer stoppen. */
    private val activeUses = AtomicInteger(0)

    override fun acquireUse() {
        activeUses.incrementAndGet()
        idleJob?.cancel()
    }

    override fun releaseUse() {
        if (activeUses.decrementAndGet() <= 0) {
            activeUses.set(0)
            restartIdleTimer()
        }
    }

    override suspend fun ensureReady(): Boolean = lock.withLock {
        log("ensureReady: start zustand=${state.value} port=${socksPort.value}")
        // Vorhandene Sitzung weiterverwenden
        if (state.value == TorConnectionState.Ready && socksPort.value > 0) {
            log("ensureReady: bereits bereit")
            restartIdleTimer()
            return true
        }

        val config = launchConfig()
        log("ensureReady: Konfiguration geladen, starte Daemon")
        manager.start(config)

        // Bei auto() ist der SOCKS-Port erst bekannt, wenn Tor Listener meldet.
        // Nicht vorzeitig abbrechen - awaitReady() pollt bis Ready/Failed/Timeout.
        if (state.value is TorConnectionState.Failed) {
            log("ensureReady: Start fehlgeschlagen (${state.value})")
            return false
        }

        val timeout = if (config.bridges.isActive) {
            TorRuntimeManager.BRIDGED_BOOTSTRAP_TIMEOUT_MS
        } else {
            TorRuntimeManager.BOOTSTRAP_TIMEOUT_MS
        }
        val ready = manager.awaitReady(timeout)
        log("ensureReady: awaitReady=$ready zustand=${state.value}")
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
        if (keepAlive || activeUses.get() > 0) {
            // Soll dauerhaft laufen oder wird gerade aktiv genutzt.
            return
        }
        idleJob = scope.launch {
            delay(idleTimeoutMs)
            // Nur beenden, wenn weiterhin niemand etwas anfordert.
            if (!isActive) return@launch
            if (keepAlive || activeUses.get() > 0) return@launch
            if (state.value != TorConnectionState.Ready) return@launch
            log("Idle-Timeout: stoppe Tor")
            manager.stop()
        }
    }

    private fun log(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    private companion object {
        const val TAG = "TorSession"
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

    /** Optional: haelt ensureReady() an, bis der Test freigibt. */
    var ensureGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    fun setState(next: TorConnectionState) {
        _state.value = next
        _port.value = if (next == TorConnectionState.Ready) port else 0
        _source.value = if (next == TorConnectionState.Ready) TorSource.EMBEDDED else null
    }

    override suspend fun ensureReady(): Boolean {
        ensureReadyCalls++
        ensureGate?.await()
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