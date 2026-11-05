package app.onionlive.checker.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.onionlive.checker.data.library.LibraryEntry
import app.onionlive.checker.data.library.LibraryRepository
import app.onionlive.checker.data.library.LibraryState
import app.onionlive.checker.probe.LiveChecker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Zustand des Bibliotheksbildschirms. */
data class LibraryUiState(
    val state: LibraryState = LibraryState.Loading,
    val filter: String = "",
    val recheckProgress: RecheckProgress? = null,
) {
    /** Sichtbare Eintraege nach Filter. */
    val visibleEntries: List<LibraryEntry>
        get() = when (state) {
            is LibraryState.Ready -> {
                val suche = filter.trim().lowercase()
                if (suche.isEmpty()) state.entries
                else state.entries.filter { it.address.lowercase().contains(suche) }
            }

            else -> emptyList()
        }

    val totalCount: Int get() = (state as? LibraryState.Ready)?.entries?.size ?: 0
}

/** Fortschritt eines Sammel-Rechecks. */
data class RecheckProgress(
    val done: Int,
    val total: Int,
    val current: String,
) {
    val isRunning: Boolean get() = done < total
}

/**
 * ViewModel der Bibliothek.
 *
 * Der Bulk-Recheck laeuft **sequenziell** und nicht parallel: Tor-Dienste sind
 * ohnehin langsam, und parallele Pruefungen wuerden Circuits und den
 * Bootstrap des Clients ueberlasten - mit dem Risiko, dass alles als
 * "instabil" gemeldet wird.
 */
class LibraryViewModel(
    private val repository: LibraryRepository,
    private val checker: LiveChecker,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private var recheckJob: Job? = null

    init {
        viewModelScope.launch {
            repository.state.collect { state ->
                _uiState.update { it.copy(state = state) }
            }
        }
    }

    fun onFilterChange(value: String) {
        _uiState.update { it.copy(filter = value) }
    }

    fun save(outcome: app.onionlive.checker.probe.ProbeOutcome) {
        repository.save(outcome)
    }

    fun remove(address: String) {
        repository.remove(address)
    }

    fun clearAll() {
        repository.clear()
    }

    /**
     * Prueft alle gespeicherten Dienste nacheinander erneut.
     */
    fun recheckAll() {
        val eintraege = _uiState.value.visibleEntries
        if (eintraege.isEmpty() || recheckJob?.isActive == true) return

        recheckJob = viewModelScope.launch {
            _uiState.update {
                it.copy(recheckProgress = RecheckProgress(0, eintraege.size, eintraege.first().address))
            }

            eintraege.forEachIndexed { index, eintrag ->
                _uiState.update {
                    it.copy(recheckProgress = RecheckProgress(index, eintraege.size, eintrag.address))
                }
                try {
                    repository.recordResult(checker.check(eintrag.address))
                } catch (_: Throwable) {
                    // Einzelner Fehler darf den Recheck nicht abbrechen.
                }
            }

            _uiState.update { it.copy(recheckProgress = null) }
        }
    }

    /** Prueft einen einzelnen Dienst erneut. */
    fun recheckOne(address: String) {
        if (recheckJob?.isActive == true) return

        recheckJob = viewModelScope.launch {
            _uiState.update { it.copy(recheckProgress = RecheckProgress(0, 1, address)) }
            try {
                repository.recordResult(checker.check(address))
            } catch (_: Throwable) {
                // Fehler wird im Verlauf nicht sichtbar - aber das UI darf nicht
                // im Zustand "prueft" haengenbleiben.
            }
            _uiState.update { it.copy(recheckProgress = null) }
        }
    }

    fun cancelRecheck() {
        recheckJob?.cancel()
        recheckJob = null
        _uiState.update { it.copy(recheckProgress = null) }
    }

    /** Loest die Bibliothek neu aus, z. B. nach einem Lesefehler. */
    fun reload() = repository.load()

    override fun onCleared() {
        recheckJob?.cancel()
        super.onCleared()
    }
}
