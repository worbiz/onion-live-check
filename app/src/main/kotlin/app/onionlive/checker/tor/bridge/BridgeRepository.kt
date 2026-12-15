package app.onionlive.checker.tor.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Haelt die Bridge-Konfiguration im Speicher und schreibt sie verschluesselt.
 *
 * Der Tor-Start wartet ueber [awaitConfig] auf den ersten Ladevorgang: Sonst
 * koennte ein sehr frueher Check ohne die gespeicherten Bridges starten.
 */
class BridgeRepository(
    private val store: EncryptedBridgeStore,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    data class State(
        val config: BridgeConfig = BridgeConfig.Disabled,
        /** Datei vorhanden, aber nicht lesbar. Null im Normalfall. */
        val issue: EncryptedBridgeStore.Reason? = null,
        val loaded: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val firstLoad = CompletableDeferred<Unit>()
    private val mutex = Mutex()

    init {
        scope.launch {
            mutex.withLock {
                try {
                    val result = withContext(ioDispatcher) { store.load() }
                    _state.value = when (result) {
                        is EncryptedBridgeStore.LoadResult.Empty ->
                            State(config = BridgeConfig.Disabled, issue = null, loaded = true)

                        is EncryptedBridgeStore.LoadResult.Success ->
                            State(config = result.document.toConfig(), issue = null, loaded = true)

                        is EncryptedBridgeStore.LoadResult.Undecryptable ->
                            // Nicht loeschen: Der Nutzer entscheidet ueber den Verlust.
                            State(config = BridgeConfig.Disabled, issue = result.reason, loaded = true)
                    }
                } catch (_: Throwable) {
                    // Tor-Start darf nicht haengen bleiben; Fehler bleibt sichtbar als leerer Zustand.
                    _state.value = State(config = BridgeConfig.Disabled, issue = null, loaded = true)
                } finally {
                    firstLoad.complete(Unit)
                }
            }
        }
    }

    /** Wartet auf den ersten Ladevorgang und liefert die aktuelle Konfiguration. */
    suspend fun awaitConfig(): BridgeConfig {
        firstLoad.await()
        return mutex.withLock { _state.value.config }
    }

    /** Speichert die Konfiguration verschluesselt. Wirft bei Schreibfehlern. */
    suspend fun save(config: BridgeConfig) {
        val document = BridgeDocument.from(config)
        mutex.withLock {
            withContext(ioDispatcher) { store.save(document) }
            _state.value = State(config = config, issue = null, loaded = true)
            if (!firstLoad.isCompleted) firstLoad.complete(Unit)
        }
    }

    /** Loescht Datei und Schluessel. Danach ist die Konfiguration leer. */
    suspend fun clear() {
        mutex.withLock {
            withContext(ioDispatcher) { store.delete() }
            _state.value = State(config = BridgeConfig.Disabled, issue = null, loaded = true)
            if (!firstLoad.isCompleted) firstLoad.complete(Unit)
        }
    }
}
