package app.onionlive.checker.tor.bridge

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Tests des Bridge-Speichers ohne Android-Keystore und ohne Dateisystem.
 *
 * Der Fokus liegt auf den Zustaenden, die die Oberflaeche unterscheiden muss:
 * geladen, leer, nicht entschluesselbar und Lesefehler. Eine unlesbare Datei
 * darf niemals automatisch geloescht werden.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BridgeRepositoryTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = FakeStore()

    private val obfs4 = "obfs4 192.0.2.10:443 0123456789ABCDEF0123456789ABCDEF01234567 " +
        "cert=abcdefghijklmnopqrstuvwxyz0123456789ABCDEF iat-mode=0"

    @Test
    fun `Gespeicherte Bridges werden beim Start geladen`() = runTest(dispatcher) {
        store.result = EncryptedBridgeStore.LoadResult.Success(
            BridgeDocument(enabled = true, lines = listOf(obfs4)),
        )

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        val state = repository.state.value
        assertTrue(state.loaded)
        assertNull(state.issue)
        assertTrue(state.config.enabled)
        assertEquals(listOf(obfs4), state.config.lines)

        assertEquals(state.config, repository.awaitConfig())
    }

    @Test
    fun `Leere Datei ergibt deaktivierte Bridges`() = runTest(dispatcher) {
        store.result = EncryptedBridgeStore.LoadResult.Empty

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        assertTrue(repository.state.value.loaded)
        assertEquals(BridgeConfig.Disabled, repository.state.value.config)
        assertNull(repository.state.value.issue)
    }

    @Test
    fun `Unlesbare Datei bleibt sichtbar und wird nicht geloescht`() = runTest(dispatcher) {
        store.result = EncryptedBridgeStore.LoadResult.Undecryptable(
            EncryptedBridgeStore.Reason.WRONG_KEY,
        )

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        val state = repository.state.value
        assertTrue(state.loaded)
        assertEquals(EncryptedBridgeStore.Reason.WRONG_KEY, state.issue)
        assertEquals(BridgeConfig.Disabled, state.config)
        assertEquals("Eine unlesbare Datei darf nie automatisch geloescht werden", 0, store.deleteCalls)
    }

    @Test
    fun `Lesefehler blockiert den Tor-Start nicht`() = runTest(dispatcher) {
        store.loadError = IOException("kaputt")

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        val state = repository.state.value
        assertTrue(state.loaded)
        assertEquals(BridgeConfig.Disabled, state.config)
        assertNull(state.issue)
        assertEquals(0, store.deleteCalls)
    }

    @Test
    fun `Speichern schreibt die Konfiguration und aktualisiert den Zustand`() = runTest(dispatcher) {
        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        val config = BridgeConfig(enabled = true, lines = listOf(obfs4))
        repository.save(config)

        assertEquals(BridgeDocument(enabled = true, lines = listOf(obfs4)), store.saved)
        assertEquals(config, repository.state.value.config)
        assertNull(repository.state.value.issue)
        assertTrue(repository.state.value.loaded)
    }

    @Test
    fun `Loeschen entfernt Datei und setzt den Zustand zurueck`() = runTest(dispatcher) {
        store.result = EncryptedBridgeStore.LoadResult.Success(
            BridgeDocument(enabled = true, lines = listOf(obfs4)),
        )

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()

        repository.clear()

        assertEquals(1, store.deleteCalls)
        assertEquals(BridgeConfig.Disabled, repository.state.value.config)
        assertNull(repository.state.value.issue)
        assertTrue(repository.state.value.loaded)
    }

    @Test
    fun `Speichern nach unlesbarer Datei macht den Zustand wieder gesund`() = runTest(dispatcher) {
        store.result = EncryptedBridgeStore.LoadResult.Undecryptable(
            EncryptedBridgeStore.Reason.DAMAGED,
        )

        val repository = BridgeRepository(store, this, dispatcher)
        advanceUntilIdle()
        assertEquals(EncryptedBridgeStore.Reason.DAMAGED, repository.state.value.issue)

        repository.save(BridgeConfig.Disabled)

        assertNull(repository.state.value.issue)
        assertTrue(repository.state.value.loaded)
        assertFalse(repository.state.value.config.enabled)
    }

    private class FakeStore : BridgeStore {
        var result: EncryptedBridgeStore.LoadResult = EncryptedBridgeStore.LoadResult.Empty
        var loadError: Throwable? = null
        var saved: BridgeDocument? = null
        var deleteCalls: Int = 0
            private set

        override fun load(): EncryptedBridgeStore.LoadResult {
            loadError?.let { throw it }
            return result
        }

        override fun save(document: BridgeDocument) {
            saved = document
        }

        override fun delete() {
            deleteCalls++
        }
    }
}
