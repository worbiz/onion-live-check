package app.onionlive.checker.ui.search

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.probe.LiveChecker
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.tor.RecordingTorController
import app.onionlive.checker.tor.TorConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests der Startseiten-Logik ohne Geraet und ohne Netz.
 *
 * Tor und Prueflogik werden durch Attrappen ersetzt - dadurch sind die
 * Zusammenhaenge zwischen Eingabe, Tor-Zustand und Ergebnis pruefbar.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

    private lateinit var tor: RecordingTorController
    private lateinit var checker: FakeChecker
    private lateinit var viewModel: SearchViewModel

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        tor = RecordingTorController(TorConnectionState.Ready)
        checker = FakeChecker()
        viewModel = SearchViewModel(tor, checker)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `Startet im Leerzustand mit inaktivem Button`() = runTest(dispatcher) {
        val state = viewModel.uiState.value
        assertEquals("", state.input)
        assertEquals(SearchPhase.Idle, state.phase)
        assertFalse(state.canCheck)
    }

    @Test
    fun `Gueltige Adresse aktiviert den Button`() = runTest(dispatcher) {
        viewModel.onInputChange(onion)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canCheck)
    }

    @Test
    fun `Ungueltige Adresse laesst den Button inaktiv`() = runTest(dispatcher) {
        viewModel.onInputChange("keine-onion-adresse")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.canCheck)
    }

    @Test
    fun `Leerer Input wird als leer gemeldet, nicht als Fehler`() = runTest(dispatcher) {
        val state = viewModel.uiState.value
        assertTrue(state.inputValidation is app.onionlive.checker.domain.OnionAddress.Companion.Result.Invalid)
    }

    @Test
    fun `Tor-Zustand wird in die Oberflaeche gespiegelt`() = runTest(dispatcher) {
        tor.setState(TorConnectionState.Bootstrapping(42))
        advanceUntilIdle()

        assertEquals(
            TorConnectionState.Bootstrapping(42),
            viewModel.uiState.value.torState,
        )
    }

    @Test
    fun `Ungueltige Adresse fuehrt zu INVALID, ohne den Checker zu rufen`() = runTest(dispatcher) {
        viewModel.onInputChange("https://example.com")
        viewModel.onCheck()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.phase
        assertTrue(phase is SearchPhase.Done)
        assertEquals(CheckStatus.INVALID, (phase as SearchPhase.Done).outcome.status)
        assertEquals("Der Checker darf bei ungueltiger Adresse nicht laufen", 0, checker.calls)
    }

    @Test
    fun `Gueltige Adresse fuehrt zum Ergebnis des Checkers`() = runTest(dispatcher) {
        checker.outcome = ProbeOutcome(
            address = null,
            rawInput = onion,
            status = CheckStatus.ONLINE,
            httpStatus = 200,
            title = "Test",
        )

        viewModel.onInputChange("https://$onion")
        viewModel.onCheck()
        advanceUntilIdle()

        val phase = viewModel.uiState.value.phase
        assertTrue(phase is SearchPhase.Done)
        val outcome = (phase as SearchPhase.Done).outcome
        assertEquals(CheckStatus.ONLINE, outcome.status)
        assertEquals(200, outcome.httpStatus)
        assertEquals(1, checker.calls)
    }

    @Test
    fun `Aenderung der Eingabe verwirft ein altes Ergebnis`() = runTest(dispatcher) {
        checker.outcome = ProbeOutcome(null, onion, CheckStatus.ONLINE)

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.phase is SearchPhase.Done)

        // Neuer Text: das alte Ergebnis darf nicht mehr stehen
        viewModel.onInputChange("a")
        advanceUntilIdle()

        assertEquals(SearchPhase.Idle, viewModel.uiState.value.phase)
    }

    @Test
    fun `Waehrend der Pruefung ist der Button gesperrt`() = runTest(dispatcher) {
        // Der Checker wartet, bis der Test ihn freigibt. Ein Polling mit delay()
        // wuerde unter virtueller Zeit endlos laufen - deshalb ein Deferred.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        checker.gate = gate

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        runCurrent()

        val state = viewModel.uiState.value
        assertTrue("Phase muss Checking sein", state.isBusy)
        assertFalse("Waehrend der Pruefung nicht erneut ausloesbar", state.canCheck)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.phase is SearchPhase.Done)
    }

    @Test
    fun `Ergebnis kann geschlossen werden`() = runTest(dispatcher) {
        checker.outcome = ProbeOutcome(null, onion, CheckStatus.OFFLINE)

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        advanceUntilIdle()

        viewModel.onResultDismissed()
        advanceUntilIdle()

        assertEquals(SearchPhase.Idle, viewModel.uiState.value.phase)
    }

    @Test
    fun `Leerer Input startet keine Pruefung`() = runTest(dispatcher) {
        viewModel.onInputChange("")
        viewModel.onCheck()
        advanceUntilIdle()

        assertEquals(0, checker.calls)
        assertEquals(0, tor.ensureReadyCalls)
        assertNull((viewModel.uiState.value.phase as? SearchPhase.Done)?.outcome?.address)
    }

    @Test
    fun `Doppelter onCheck waehrend laufender Pruefung startet keinen zweiten Check`() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        checker.gate = gate

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        runCurrent()
        viewModel.onCheck()
        viewModel.onCheck()

        assertEquals(1, checker.calls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, checker.calls)
    }

    @Test
    fun `Erneutes Druecken nach einem Ergebnis startet einen neuen Check`() = runTest(dispatcher) {
        checker.outcome = ProbeOutcome(null, onion, CheckStatus.ONLINE)

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.phase is SearchPhase.Done)

        // Der IME-Trigger ist entfernt; ein weiterer Aufruf kommt jetzt bewusst
        // vom Button und darf die Pruefung wiederholen.
        viewModel.onCheck()
        advanceUntilIdle()

        assertEquals(2, checker.calls)
    }

    @Test
    fun `Nach Ergebnis kann dieselbe Adresse erneut geprueft werden wenn Ergebnis geschlossen wurde`() = runTest(dispatcher) {
        checker.outcome = ProbeOutcome(null, onion, CheckStatus.ONLINE)

        viewModel.onInputChange(onion)
        viewModel.onCheck()
        advanceUntilIdle()
        viewModel.onResultDismissed()

        viewModel.onCheck()
        advanceUntilIdle()

        assertEquals(2, checker.calls)
    }

    /** Attrappe des Checkers mit einstellbarem Ergebnis und optionaler Blockade. */
    private class FakeChecker : LiveChecker {
        var calls: Int = 0
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var outcome: ProbeOutcome = ProbeOutcome(null, "", CheckStatus.UNKNOWN)

        override suspend fun check(input: String): ProbeOutcome {
            calls++
            gate?.await()
            return outcome
        }
    }
}