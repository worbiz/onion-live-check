package app.onionlive.checker.tor

import android.content.Context
import android.util.Log
import io.matthewnelson.kmp.tor.resource.exec.tor.ResourceLoaderTorExec
import io.matthewnelson.kmp.tor.runtime.Action
import io.matthewnelson.kmp.tor.runtime.TorRuntime
import io.matthewnelson.kmp.tor.runtime.core.config.TorOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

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
        runtime?.takeIf { it.state().daemon.isOn }?.let {
            refreshState()
            return it.state().toSnapshot()
        }

        return try {
            val newRuntime = buildRuntime()

            _state.value = TorConnectionState.Starting
            _socksPort.value = 0
            runtime = newRuntime

            with(Action) { newRuntime.startDaemonSync() }
            refreshState()

            newRuntime.state().toSnapshot()
        } catch (t: Throwable) {
            // Klassenname + kurze Nachricht helfen bei Geraeteproblemen
            // (z. B. Exec/ABI/SELinux), ohne Onion-Adressen zu enthalten.
            val detail = "${t.javaClass.simpleName}: ${t.message ?: "(keine Nachricht)"}"
            Log.w(TAG, "Tor-Start fehlgeschlagen: $detail")
            _state.value = TorConnectionState.Failed(FailureReason.START_FAILED, detail)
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
            val daemon = runtime?.state()?.daemon
            _state.value = TorConnectionState.Failed(
                if (daemon?.isOff == true && !daemon.isStarting) FailureReason.DAEMON_CRASHED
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

        // Tatsaechlichen SOCKS-Port aus den Listenern lesen (nicht selbst raten).
        val actualPort = current.listeners().socks.firstOrNull()?.port?.value ?: 0
        if (actualPort > 0) {
            _socksPort.value = actualPort
        }

        _state.value = when {
            s.daemon.isBootstrapped && actualPort > 0 -> TorConnectionState.Ready
            s.daemon.isBootstrapped -> TorConnectionState.Bootstrapping(100)
            s.daemon.bootstrap in 1..<100 -> TorConnectionState.Bootstrapping(s.daemon.bootstrap.toInt())
            // Wichtig: waehrend des Starts ist isOn=false, aber der Daemon ist
            // NICHT beendet. Nur als abgestuerzt werten, wenn er wirklich aus ist
            // und nicht mehr startet.
            s.daemon.isOff && !s.daemon.isStarting && _state.value !is TorConnectionState.Idle ->
                TorConnectionState.Failed(FailureReason.DAEMON_CRASHED)

            else -> _state.value
        }
    }

    private fun buildRuntime(): TorRuntime {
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
                    // Port nicht selbst raten: Tor/kmp-tor waehlt den echten Port.
                    // Den tatsaechlichen Port lesen wir spaeter aus listeners().
                    auto()
                    flagsIsolation { IsolateSOCKSAuth = true }
                }
            }
        }
    }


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