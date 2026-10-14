package app.onionlive.checker.tor

import android.content.Context
import android.util.Log
import io.matthewnelson.kmp.tor.resource.exec.tor.ResourceLoaderTorExec
import io.matthewnelson.kmp.tor.runtime.Action
import io.matthewnelson.kmp.tor.runtime.TorRuntime
import io.matthewnelson.kmp.tor.runtime.core.config.TorOption
import io.matthewnelson.kmp.tor.runtime.core.net.Port.Ephemeral.Companion.toPortEphemeral
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.ServerSocket

/**
 * Verwaltet den Lebenszyklus des eingebetteten Tor-Daemons (Tor 0.4.9.5).
 *
 * Tor laeuft **nicht** durchgehend: Der Daemon startet bei der ersten Pruefung
 * und wird nach [IDLE_TIMEOUT_MS] ohne Pruefung wieder beendet.
 *
 * Datenschutz-Massnahmen:
 * - Arbeits- und Cache-Verzeichnis liegen in `cacheDir` (vom System raeumbar),
 *   niemals in `filesDir` - sonst wuerde der Zustand ein Cloud-Backup erleben.
 * - `AvoidDiskWrites 1`: Guards und Circuit-Zustand bleiben nur im RAM.
 * - `SafeLogging 1`: IP-Adressen werden in Tor-Logs redigiert.
 * - `IsolateSOCKSAuth`: jeder Pruefvorgang bekommt dadurch einen eigenen Circuit.
 * - Der SOCKS-Port wird zufaellig gewaehlt; Tor bindet ihn ausschliesslich auf
 *   Loopback.
 *
 * Bekannte Einschraenkung: Der Tor-Build enthaelt **keine** Pluggable Transports
 * (kein obfs4, kein Snowflake). In zensierten Netzen muss daher auf eine externe
 * Tor-Instanz (Orbot) zurueckgefallen werden - siehe `OrbotSocksProvider`.
 */
class TorRuntimeManager(context: Context) {

    private val appContext: Context = context.applicationContext

    private val _state = MutableStateFlow<TorConnectionState>(TorConnectionState.Idle)
    val state: StateFlow<TorConnectionState> = _state.asStateFlow()

    private val _socksPort = MutableStateFlow(0)
    val socksPort: StateFlow<Int> = _socksPort.asStateFlow()

    private var runtime: TorRuntime? = null

    /** Startet Tor, falls es nicht laeuft. Blockierend bis der Start abgeschlossen ist. */
    @Synchronized
    fun start(): TorStateSnapshot {
        runtime?.takeIf { it.state().daemon.isOn }?.let { return it.state().toSnapshot() }

        return try {
            val port = freeEphemeralPort()
            val newRuntime = buildRuntime(port)

            _state.value = TorConnectionState.Starting
            _socksPort.value = port
            runtime = newRuntime

            with(Action) { newRuntime.startDaemonSync() }
            refreshState()

            newRuntime.state().toSnapshot()
        } catch (t: Throwable) {
            // Kein Stacktrace in Logs: koennte Pfade oder Adressen enthalten.
            logDebug("Tor-Start fehlgeschlagen: ${t.javaClass.simpleName}")
            _state.value = TorConnectionState.Failed(FailureReason.START_FAILED)
            runtime = null
            _socksPort.value = 0
            TorStateSnapshot(bootstrapped = false, bootstrapPercent = 0, daemonOn = false)
        }
    }

    /**
     * Wartet, bis Tor gebootstrapped hat.
     * @return `true`, wenn der SOCKS-Port benutzbar ist.
     */
    suspend fun awaitReady(timeoutMs: Long = BOOTSTRAP_TIMEOUT_MS): Boolean {
        val current = runtime ?: return false

        val reached = withTimeoutOrNull(timeoutMs) {
            while (true) {
                refreshState()
                val s = _state.value
                if (s == TorConnectionState.Ready) return@withTimeoutOrNull true
                if (s is TorConnectionState.Failed) return@withTimeoutOrNull false
                delay(POLL_INTERVAL_MS)
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }

        if (reached == true) return true

        if (_state.value !is TorConnectionState.Failed) {
            _state.value = TorConnectionState.Failed(
                if (runtime?.state()?.daemon?.isOn == false) FailureReason.DAEMON_CRASHED
                else FailureReason.BOOTSTRAP_TIMEOUT,
            )
        }
        return false
    }

    /** Beendet Tor. Idempotent. */
    @Synchronized
    fun stop() {
        val current = runtime
        try {
            if (current?.state()?.daemon?.isOn == true) {
                with(Action) { current.stopDaemonSync() }
            }
        } catch (t: Throwable) {
            logDebug("Tor-Stopp fehlgeschlagen: ${t.javaClass.simpleName}")
        } finally {
            runtime = null
            _socksPort.value = 0
            _state.value = TorConnectionState.Idle
        }
    }

    private fun refreshState() {
        val current = runtime ?: return
        val s = current.state()
        _state.value = when {
            s.daemon.isBootstrapped -> TorConnectionState.Ready
            s.daemon.bootstrap in 1..<100 -> TorConnectionState.Bootstrapping(s.daemon.bootstrap.toInt())
            s.daemon.isOff && _state.value !is TorConnectionState.Idle ->
                TorConnectionState.Failed(FailureReason.DAEMON_CRASHED)

            else -> _state.value
        }
    }

    private fun buildRuntime(socksPort: Int): TorRuntime {
        val base = File(appContext.cacheDir, WORK_DIR_NAME)
        val workDir = File(base, "work").apply { mkdirs() }
        val cacheDir = File(base, "cache").apply { mkdirs() }

        val environment = TorRuntime.Environment.Builder(
            workDir,
            cacheDir,
            ResourceLoaderTorExec::getOrCreate,
        )

        return TorRuntime.Builder(environment) {
            config {
                TorOption.ClientOnly.configure(true)
                TorOption.AvoidDiskWrites.configure(true)
                // SafeLogging hat keinen typisierten Kontrakt, ist aber in Tor
                // standardmaessig "1" (IP-Adressen werden in Logs redigiert).
                TorOption.SocksPort.configure {
                    port(socksPort.toPortEphemeral())
                    flagsIsolation { IsolateSOCKSAuth = true }
                }
            }
        }
    }

    /** Waehlt einen freien Port im ephemeren Bereich. */
    private fun freeEphemeralPort(): Int = ServerSocket(0).use { it.localPort }

    private fun io.matthewnelson.kmp.tor.runtime.TorState.toSnapshot() = TorStateSnapshot(
        bootstrapped = daemon.isBootstrapped,
        bootstrapPercent = daemon.bootstrap.toInt(),
        daemonOn = daemon.isOn,
    )

    private inline fun logDebug(message: String) {
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, message)
    }

    /**
     * Unabhaengige Momentaufnahme des Tor-Zustands, damit UI und Domäne
     * nicht an die Tor-Bibliothek gekoppelt sind.
     */
    data class TorStateSnapshot(
        val bootstrapped: Boolean,
        val bootstrapPercent: Int,
        val daemonOn: Boolean,
    )

    companion object {
        private const val TAG = "TorManager"
        private const val WORK_DIR_NAME = "tor"

        const val BOOTSTRAP_TIMEOUT_MS = 90_000L
        private const val POLL_INTERVAL_MS = 250L

        /** Nach dieser Zeit ohne Pruefung wird Tor beendet. */
        const val IDLE_TIMEOUT_MS = 5 * 60_000L
    }
}