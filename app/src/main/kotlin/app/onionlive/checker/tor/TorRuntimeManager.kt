package app.onionlive.checker.tor

import android.content.Context
import android.util.Log
import app.onionlive.checker.BuildConfig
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
 * Bridges laufen ueber den mitgelieferten Pluggable Transport `lyrebird`
 * (obfs4 + Snowflake). Die zugehoerigen Tor-Optionen erzeugt [TorRawSettings],
 * weil kmp-tor 2.6.0 dafuer keinen oeffentlichen Kontrakt anbietet.
 *
 * In zensierten Netzen bleibt Orbot der Ausweichweg - siehe
 * `OrbotSocksProvider`.
 */
class TorRuntimeManager(context: Context) {

    private val appContext: Context = context.applicationContext

    private val _state = MutableStateFlow<TorConnectionState>(TorConnectionState.Idle)
    val state: StateFlow<TorConnectionState> = _state.asStateFlow()

    private val _socksPort = MutableStateFlow(0)
    val socksPort: StateFlow<Int> = _socksPort.asStateFlow()

    private var runtime: TorRuntime? = null
    private var appliedLaunch: TorLaunchConfig? = null

    /** Startet Tor, falls es nicht laeuft. Blockierend bis der Start abgeschlossen ist. */
    @Synchronized
    fun start(launch: TorLaunchConfig = TorLaunchConfig()): TorStateSnapshot {
        val current = runtime
        if (current != null && current.state().daemon.isOn && !restartRequired(appliedLaunch, launch)) {
            logDebug("start: laeuft bereits")
            refreshState()
            return current.state().toSnapshot()
        }

        logDebug(
            "start: neu (runtime=${current != null}, daemonOn=${current?.state()?.daemon?.isOn})",
        )

        // Laufende oder halb gestartete Instanz verwerfen, bevor eine neue gebaut wird.
        if (current != null) {
            stopQuietly(current)
            runtime = null
            appliedLaunch = null
        }

        var newRuntime: TorRuntime? = null
        return try {
            newRuntime = buildRuntime(launch)

            _state.value = TorConnectionState.Starting
            _socksPort.value = 0
            runtime = newRuntime
            appliedLaunch = launch

            logDebug("start: Daemon startet")
            with(Action) { newRuntime.startDaemonSync() }
            logDebug("start: Daemon gestartet")
            refreshState()

            newRuntime.state().toSnapshot()
        } catch (e: TorConfigException) {
            // Nur der Grund, niemals Bridge-Zeilen oder Fingerabdruecke.
            Log.w(TAG, "Tor-Konfiguration abgelehnt: ${e.reason.name}")
            stopQuietly(newRuntime ?: runtime)
            runtime = null
            appliedLaunch = null
            _socksPort.value = 0
            _state.value = TorConnectionState.Failed(e.reason.toFailureReason(), e.reason.name)
            TorStateSnapshot(bootstrapped = false, bootstrapPercent = 0, daemonOn = false)
        } catch (t: Throwable) {
            // Klassenname + kurze Nachricht helfen bei Geraeteproblemen
            // (z. B. Exec/ABI/SELinux), ohne Onion-Adressen zu enthalten.
            val detail = "${t.javaClass.simpleName}: ${t.message ?: "(keine Nachricht)"}"
            Log.w(TAG, "Tor-Start fehlgeschlagen: $detail")
            stopQuietly(newRuntime ?: runtime)
            runtime = null
            appliedLaunch = null
            _socksPort.value = 0
            _state.value = TorConnectionState.Failed(FailureReason.START_FAILED, detail)
            TorStateSnapshot(bootstrapped = false, bootstrapPercent = 0, daemonOn = false)
        }
    }

    /**
     * Wartet, bis Tor gebootstrapped hat.
     * @return `true`, wenn der SOCKS-Port benutzbar ist.
     */
    suspend fun awaitReady(timeoutMs: Long = BOOTSTRAP_TIMEOUT_MS): Boolean {
        if (runtime == null) {
            logDebug("awaitReady: kein Runtime")
            return false
        }

        logDebug("awaitReady: warte bis ${timeoutMs}ms")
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
        logDebug("awaitReady: erreicht=$reached zustand=${_state.value}")

        if (reached == true) return true

        val failed = _state.value as? TorConnectionState.Failed
        val reason = failed?.reason ?: run {
            val daemon = runtime?.state()?.daemon
            if (daemon?.isOff == true && !daemon.isStarting) {
                FailureReason.DAEMON_CRASHED
            } else {
                FailureReason.BOOTSTRAP_TIMEOUT
            }
        }
        val detail = failed?.detail

        // Fehlgeschlagenen Daemon nicht weiterlaufen lassen. Sonst kann der
        // naechste ensureReady() auf einem halb gestarteten oder haengenden
        // Prozess landen und sofort/erneut fehlschlagen.
        stopQuietly(runtime)
        runtime = null
        appliedLaunch = null
        _socksPort.value = 0
        _state.value = TorConnectionState.Failed(reason, detail)
        return false
    }

    /** Beendet Tor. Idempotent. */
    @Synchronized
    fun stop() {
        logDebug("stop()")
        stopQuietly(runtime)
        runtime = null
        appliedLaunch = null
        _socksPort.value = 0
        _state.value = TorConnectionState.Idle
    }

    /**
     * Stoppt einen Daemon bestmoeglich. Kein isOn-Gate: ein startender oder
     * fehlgeschlagener Daemon darf nicht als Waisenkind weiterlaufen.
     */
    @Synchronized
    private fun stopQuietly(current: TorRuntime?) {
        if (current == null) return
        try {
            with(Action) { current.stopDaemonSync() }
        } catch (t: Throwable) {
            logDebug("Tor-Stopp fehlgeschlagen: ${t.javaClass.simpleName}")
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

        val previous = _state.value
        _state.value = when {
            s.daemon.isBootstrapped && actualPort > 0 -> TorConnectionState.Ready
            s.daemon.isBootstrapped -> TorConnectionState.Bootstrapping(100)
            s.daemon.bootstrap in 1..<100 -> TorConnectionState.Bootstrapping(s.daemon.bootstrap.toInt())
            // Wichtig: waehrend des Starts ist isOn=false, aber der Daemon ist
            // NICHT beendet. Nur als abgestuerzt werten, wenn er wirklich aus ist
            // und nicht mehr startet.
            s.daemon.isOff && !s.daemon.isStarting && previous !is TorConnectionState.Idle ->
                previous as? TorConnectionState.Failed
                    ?: TorConnectionState.Failed(FailureReason.DAEMON_CRASHED)

            else -> previous
        }
    }

    private fun buildRuntime(launch: TorLaunchConfig): TorRuntime {
        val base = File(appContext.cacheDir, WORK_DIR_NAME)
        val workDir = File(base, "work").apply { mkdirs() }
        val cacheDir = File(base, "cache").apply { mkdirs() }

        // Bridges brauchen ein ausfuehrbares lyrebird fuer die Geraete-ABI.
        // Auf dem x86-Emulator ist das bewusst nicht vorhanden; dort muss
        // ohne Bridges oder ueber Orbot gearbeitet werden.
        val ptExecutable = if (launch.bridges.isActive) {
            val candidate = File(appContext.applicationInfo.nativeLibraryDir, PT_NAME)
            if (!candidate.isFile || !candidate.canExecute()) {
                throw TorConfigException(TorConfigReason.PT_MISSING)
            }
            candidate.absolutePath
        } else {
            null
        }

        val rawSettings = TorRawSettings.build(
            bridges = launch.bridges,
            guard = launch.guard,
            transportExecutable = ptExecutable,
        )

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

                rawSettings.forEach { put(it) }
            }
        }
    }


    private fun io.matthewnelson.kmp.tor.runtime.TorState.toSnapshot() = TorStateSnapshot(
        bootstrapped = daemon.isBootstrapped,
        bootstrapPercent = daemon.bootstrap.toInt(),
        daemonOn = daemon.isOn,
    )

    private fun logDebug(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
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

        /** Name der lyrebird-Binary in `nativeLibraryDir`. */
        private const val PT_NAME = "liblyrebird.so"

        const val BOOTSTRAP_TIMEOUT_MS = 90_000L

        /** Snowflake braucht oft laenger als ein direkter Tor-Start. */
        const val BRIDGED_BOOTSTRAP_TIMEOUT_MS = 150_000L

        private const val POLL_INTERVAL_MS = 250L

        /** Nach dieser Zeit ohne Pruefung wird Tor beendet. */
        const val IDLE_TIMEOUT_MS = 5 * 60_000L
    }
}

private fun TorConfigReason.toFailureReason(): FailureReason = when (this) {
    TorConfigReason.BRIDGE_CONFIG -> FailureReason.BRIDGE_CONFIG
    TorConfigReason.GUARD_CONFIG -> FailureReason.GUARD_CONFIG
    TorConfigReason.PT_MISSING -> FailureReason.PT_MISSING
    TorConfigReason.RAW_OPTIONS -> FailureReason.START_FAILED
}
