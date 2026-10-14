package app.onionlive.checker.ui.library

import app.onionlive.checker.data.library.EncryptedLibraryStore
import app.onionlive.checker.data.library.LibraryRepository
import app.onionlive.checker.data.library.LibraryState
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.domain.OnionAddress
import app.onionlive.checker.probe.LiveChecker
import app.onionlive.checker.probe.ProbeOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    @get:org.junit.Rule
    val tmp = TemporaryFolder()

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
    private val other = "q7yco2ucdtcxcyiswidsg4axwedijcjlwzwcytde54akhskowbz2dxad.onion"

    private val dispatcher = StandardTestDispatcher()

    private lateinit var repository: LibraryRepository
    private lateinit var checker: FakeChecker
    private lateinit var viewModel: LibraryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val scope = TestScope(dispatcher)
        repository = LibraryRepository(
            store = EncryptedLibraryStore(
                file = File(tmp.root, "library.olc"),
                crypto = app.onionlive.checker.data.crypto.AesGcm(
                    app.onionlive.checker.data.crypto.InMemorySecretKeyProvider(),
                ),
            ),
            scope = scope,
            ioDispatcher = dispatcher,
            now = { 1_000L },
        )
        checker = FakeChecker()
        viewModel = LibraryViewModel(repository, checker)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun outcome(host: String, status: CheckStatus = CheckStatus.ONLINE) = ProbeOutcome(
        address = (OnionAddress.parse(host) as OnionAddress.Companion.Result.Valid).address,
        rawInput = host,
        status = status,
        httpStatus = 200,
    )

    @Test
    fun `Startet im Ladezustand und wird dann bereit`() = runTest(dispatcher) {
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.state is LibraryState.Ready)
    }

    @Test
    fun `Speichern legt einen Eintrag an`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.totalCount)
    }

    @Test
    fun `Filter grenzt die Liste ein`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()
        viewModel.save(outcome(other))
        advanceUntilIdle()

        viewModel.onFilterChange("q7yco")
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.totalCount)
        assertEquals(1, viewModel.uiState.value.visibleEntries.size)
        assertEquals(other, viewModel.uiState.value.visibleEntries.first().address)
    }

    @Test
    fun `Leerer Filter zeigt wieder alle Eintraege`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        viewModel.save(outcome(other))
        advanceUntilIdle()

        viewModel.onFilterChange("q7yco")
        advanceUntilIdle()
        viewModel.onFilterChange("")
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.visibleEntries.size)
    }

    @Test
    fun `Bulk-Recheck prueft alle Eintraege sequenziell`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()
        viewModel.save(outcome(other))
        advanceUntilIdle()

        viewModel.recheckAll()
        advanceUntilIdle()

        assertEquals("Beide Dienste muessen geprueft werden", 2, checker.calls)
        assertNull("Fortschritt muss am Ende zurueckgesetzt sein", viewModel.uiState.value.recheckProgress)
    }

    @Test
    fun `Bulk-Recheck meldet den Fortschritt`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        checker.gate = gate

        viewModel.recheckAll()
        runCurrent()

        val fortschritt = viewModel.uiState.value.recheckProgress
        assertEquals(1, fortschritt?.total)
        assertTrue(fortschritt!!.isRunning)

        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.recheckProgress)
    }

    @Test
    fun `Bulk-Recheck bricht ab, wenn keine Eintraege da sind`() = runTest(dispatcher) {
        viewModel.recheckAll()
        advanceUntilIdle()

        assertEquals("Ohne Eintraege wird nichts geprueft", 0, checker.calls)
    }

    @Test
    fun `Recheck-Ergebnis landet im Verlauf des Eintrags`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        checker.status = CheckStatus.OFFLINE
        viewModel.recheckAll()
        advanceUntilIdle()

        val eintrag = (viewModel.uiState.value.state as LibraryState.Ready).entries.first()
        assertEquals("OFFLINE", eintrag.lastStatus)
        assertEquals(2, eintrag.history.size)
    }

    @Test
    fun `Recheck laesst sich abbrechen`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        viewModel.save(outcome(other))
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        checker.gate = gate
        viewModel.recheckAll()
        runCurrent()

        viewModel.cancelRecheck()
        assertNull(viewModel.uiState.value.recheckProgress)
    }

    @Test
    fun `Entfernen loescht einen Eintrag`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        viewModel.remove(onion)
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.totalCount)
    }

    @Test
    fun `Alles loeschen leert die Bibliothek`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        viewModel.save(outcome(other))
        advanceUntilIdle()

        viewModel.clearAll()
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.totalCount)
        assertTrue(viewModel.uiState.value.visibleEntries.isEmpty())
    }

    @Test
    fun `Fortschritt wird nach dem Recheck zurueckgesetzt`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        viewModel.recheckAll()
        assertEquals("Vor dem Start darf kein Fortschritt stehen", 0, viewModel.uiState.value.recheckProgress?.done ?: 0)

        advanceUntilIdle()
        assertNull(viewModel.uiState.value.recheckProgress)
    }

    @Test
    fun `Beim Rechen bleiben die Eintraege erhalten`() = runTest(dispatcher) {
        viewModel.save(outcome(onion))
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        checker.gate = gate
        viewModel.recheckAll()
        runCurrent()

        assertEquals("Eintraege duerfen waehrend des Rechecks nicht verschwinden", 1, viewModel.uiState.value.totalCount)
        gate.complete(Unit)
        advanceUntilIdle()
    }

    private class FakeChecker : LiveChecker {
        var calls: Int = 0
        var gate: CompletableDeferred<Unit>? = null
        var status: CheckStatus = CheckStatus.ONLINE

        override suspend fun check(input: String): ProbeOutcome {
            calls++
            gate?.await()
            val host = input
            return ProbeOutcome(
                address = (OnionAddress.parse(host) as OnionAddress.Companion.Result.Valid).address,
                rawInput = host,
                status = status,
                httpStatus = if (status == CheckStatus.ONLINE) 200 else null,
            )
        }
    }
}
