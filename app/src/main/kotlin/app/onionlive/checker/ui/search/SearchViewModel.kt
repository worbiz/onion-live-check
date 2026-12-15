package app.onionlive.checker.ui.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.onionlive.checker.BuildConfig
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.domain.OnionAddress
import app.onionlive.checker.domain.OnionAddress.Companion.Reason as AddressReason
import app.onionlive.checker.domain.OnionAddress.Companion.Result as AddressResult
import app.onionlive.checker.probe.LiveChecker
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.tor.TorConnectionState
import app.onionlive.checker.tor.TorController
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Was die Startseite gerade anzeigt. */
sealed interface SearchPhase {
    /** Noch nichts eingegeben oder geprueft. */
    data object Idle : SearchPhase

    /** Eingabe wird geprueft. */
    data class Checking(val input: String, val validatingOnly: Boolean) : SearchPhase

    /** Ergebnis liegt vor. */
    data class Done(val outcome: ProbeOutcome) : SearchPhase
}

/** Vollstaendiger Zustand der Startseite. */
data class SearchUiState(
    val input: String = "",
    val phase: SearchPhase = SearchPhase.Idle,
    val torState: TorConnectionState = TorConnectionState.Idle,
) {
    /** Laeuft gerade eine Pruefung? */
    val isBusy: Boolean get() = phase is SearchPhase.Checking

    /**
     * Live-Vorschau der Eingabe. Wird schon waehrend des Tippens angezeigt,
     * damit der Nutzer Tippfehler sieht, **bevor** etwas ins Netz geht.
     */
    val inputValidation: AddressResult
        get() = if (input.isBlank()) AddressResult.Invalid(AddressReason.LEER)
        else OnionAddress.parse(input)

    /**
     * Der Button ist aktiv, wenn eine **syntaktisch gueltige** Adresse steht.
     * Das Feedback bekommt der Nutzer bereits beim Tippen; ein Klick koennte
     * ohnehin nur `INVALID` ergeben.
     */
    val canCheck: Boolean
        get() = canPress && inputValidation is AddressResult.Valid

    /**
     * Bedingung, einen Check ueberhaupt zu starten. Bewusst schwacher als
     * [canCheck]: das ViewModel muss auch dann noch korrekt mit ungueltiger
     * Eingabe umgehen, wenn sich der Text zwischen Tastendruck und Auswertung
     * aendert.
     */
    val canPress: Boolean get() = input.isNotBlank() && !isBusy
}

/**
 * ViewModel der Startseite.
 *
 * Enthaelt keine Android-spezifischen Abhaengigkeiten und ist deshalb mit
 * Attrappen testbar (`SearchViewModelTest`).
 */
class SearchViewModel(
    private val tor: TorController,
    private val checker: LiveChecker,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var runningJob: Job? = null

    init {
        log("init")
        // Tor-Zustand fuer die Statusleiste spiegeln
        viewModelScope.launch {
            tor.state.collect { zustand ->
                _uiState.update { it.copy(torState = zustand) }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { state ->
            if (state.phase is SearchPhase.Done) {
                log(
                    "Eingabe geaendert -> Ergebnis verworfen " +
                        "(gleicher Text=${value == state.input}, alt=${state.input.length}, neu=${value.length})",
                )
            }
            // Eingabe aendern hebt ein altes Ergebnis auf - sonst wuerde zu einer
            // anderen Adresse ein fremdes Ergebnis angezeigt.
            state.copy(
                input = value,
                phase = if (state.phase is SearchPhase.Done) SearchPhase.Idle else state.phase,
            )
        }
    }

    fun onCheck() {
        val state = _uiState.value
        log("onCheck phase=${state.phase.javaClass.simpleName} canPress=${state.canPress}")
        if (!state.canPress) return

        val input = state.input.trim()

        runningJob?.cancel()
        runningJob = viewModelScope.launch {
            // Zuerst lokal pruefen: das Ergebnis steht sofort fest, ohne Netzwerk
            val parsed = OnionAddress.parse(input)
            if (parsed is AddressResult.Invalid) {
                _uiState.update {
                    it.copy(
                        phase = SearchPhase.Done(
                            ProbeOutcome(
                                address = null,
                                rawInput = input,
                                status = CheckStatus.INVALID,
                                detail = parsed.reason.name,
                            ),
                        ),
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(phase = SearchPhase.Checking(input, validatingOnly = false)) }
            log("Check gestartet")
            val outcome = try {
                checker.check(input)
            } catch (t: Throwable) {
                // Fehler nicht verschlucken: sichtbar machen, sonst wirkt die App
                // "tot" (Karte verschwindet einfach). Keine Onion-Adresse loggen.
                log("Check geworfen: ${t.javaClass.simpleName}")
                ProbeOutcome(
                    address = null,
                    rawInput = input,
                    status = app.onionlive.checker.domain.CheckStatus.UNKNOWN,
                    detail = "${t.javaClass.simpleName}: ${t.message ?: "(keine Nachricht)"}",
                )
            }
            log("Check beendet: ${outcome.status}")
            _uiState.update { it.copy(phase = SearchPhase.Done(outcome)) }
        }
    }

    fun onResultDismissed() {
        log("Ergebnis geschlossen")
        _uiState.update { it.copy(phase = SearchPhase.Idle) }
    }

    override fun onCleared() {
        log("onCleared")
        runningJob?.cancel()
        super.onCleared()
    }

    private fun log(message: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    private companion object {
        const val TAG = "SearchViewModel"
    }
}
