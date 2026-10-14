package app.onionlive.checker.data.library

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.domain.OnionAddress
import app.onionlive.checker.probe.ProbeOutcome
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

/** Zustaende der Bibliothek fuer die Oberflaeche. */
sealed interface LibraryState {
    data object Loading : LibraryState
    data class Ready(val entries: List<LibraryEntry>) : LibraryState

    /** Bibliothek vorhanden, aber nicht lesbar – Nutzerentscheidung noetig. */
    data class Unreadable(val reason: EncryptedLibraryStore.Reason) : LibraryState
}

/**
 * Bibliothek: haelt die Eintraege im Speicher und schreibt sie verschluesselt
 * auf die Platte.
 *
 * Die Datenmenge ist klein (Nutzerbibliothek), deshalb wird bewusst im Speicher
 * gearbeitet und bei jeder Aenderung das gesamte Dokument neu geschrieben.
 * Das haelt die Logik einfach und die Datei konsistent - Teilaktualisierungen
 * einer Datenbank wuerden hier keinen Vorteil bringen.
 */
class LibraryRepository(
    private val store: EncryptedLibraryStore,
    private val scope: CoroutineScope,
    /**
     * Dispatcher fuer Dateizugriffe. Injiziert, damit Tests den Ablauf
     * kontrollieren koennen - mit einem echten `Dispatchers.IO` laesst sich das
     * Warten auf den Test nicht steuern.
     */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val _state = MutableStateFlow<LibraryState>(LibraryState.Loading)
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    /** Verhindert, dass parallele Schreibvorgaenge sich ins Gehege kommen. */
    private val writeLock = Mutex()

    private val entries = MutableStateFlow<List<LibraryEntry>>(emptyList())

    init {
        load()
    }

    fun load() {
        scope.launch {
            val result = withContext(ioDispatcher) { store.load() }
            _state.value = when (result) {
                is EncryptedLibraryStore.LoadResult.Empty -> {
                    entries.value = emptyList()
                    LibraryState.Ready(emptyList())
                }

                is EncryptedLibraryStore.LoadResult.Success -> {
                    entries.value = result.document.entries
                    LibraryState.Ready(result.document.entries)
                }

                is EncryptedLibraryStore.LoadResult.Undecryptable -> {
                    LibraryState.Unreadable(result.reason)
                }
            }
        }
    }

    /** Speichert einen Dienst in der Bibliothek. */
    fun save(outcome: ProbeOutcome): Boolean {
        val address = outcome.address ?: return false

        scope.launch {
            writeLock.withLock {
                val updated = upsert(address, outcome)
                entries.value = updated
                persist(updated)
            }
        }
        return true
    }

    /** Entfernt einen Eintrag. */
    fun remove(address: String) {
        scope.launch {
            writeLock.withLock {
                val updated = entries.value.filterNot { it.address == address }
                entries.value = updated
                persist(updated)
            }
        }
    }

    /** Traegt das Ergebnis einer Pruefung in den Verlauf ein (ohne zu speichern). */
    fun recordResult(outcome: ProbeOutcome) {
        val address = outcome.address ?: return
        scope.launch {
            writeLock.withLock {
                val updated = upsert(address, outcome)
                entries.value = updated
                persist(updated)
            }
        }
    }

    /**
     * Ersetzt den gesamten Inhalt (Import aus einer Exportdatei).
     *
     * Bestaehigung liegt bewusst **ausserhalb**: Loeschen und Ersetzen in einem
     * Schritt waere sonst nicht rueckgaengig zu machen, wenn der Import
     * scheitert.
     */
    fun replaceAll(document: LibraryDocument) {
        scope.launch {
            writeLock.withLock {
                store.save(document)
                entries.value = document.entries
                _state.value = LibraryState.Ready(document.entries)
            }
        }
    }

    /** Momentaufnahme fuer den Export. */
    fun snapshot(): LibraryDocument =
        LibraryDocument(entries = entries.value)

    /** Loescht die gesamte Bibliothek. */
    fun clear() {
        scope.launch {
            writeLock.withLock {
                store.delete()
                entries.value = emptyList()
                _state.value = LibraryState.Ready(emptyList())
            }
        }
    }

    private fun upsert(address: OnionAddress, outcome: ProbeOutcome): List<LibraryEntry> {
        val record = CheckRecord(
            timestamp = now(),
            status = outcome.status.name,
            httpStatus = outcome.httpStatus,
            elapsedMs = outcome.elapsedMs,
            title = outcome.title,
            attempts = outcome.attempts,
        )

        val existing = entries.value.firstOrNull { it.address == address.host }
        val updated = existing?.copy(
            publicKey = address.publicKeyBase32,
            lastCheckedAt = record.timestamp,
            lastStatus = record.status,
            history = (listOf(record) + existing.history).take(LibraryEntry.MAX_HISTORY),
        ) ?: LibraryEntry(
            address = address.host,
            publicKey = address.publicKeyBase32,
            lastCheckedAt = record.timestamp,
            lastStatus = record.status,
            history = listOf(record),
        )

        return (entries.value.filterNot { it.address == address.host } + updated)
            .sortedByDescending { it.lastCheckedAt }
    }

    private suspend fun persist(list: List<LibraryEntry>) {
        val document = LibraryDocument(entries = list)
        withContext(ioDispatcher) { store.save(document) }
        _state.value = LibraryState.Ready(list)
    }

    companion object {
        /** Wandelt einen gespeicherten Statusnamen wieder in ein Enum. */
        fun statusOf(entry: LibraryEntry): CheckStatus =
            entry.lastStatus?.let {
                runCatching { CheckStatus.valueOf(it) }.getOrNull()
            } ?: CheckStatus.UNKNOWN
    }
}
