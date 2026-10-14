package app.onionlive.checker.data.library

import app.onionlive.checker.domain.OnionAddress
import app.onionlive.checker.probe.ProbeOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
    private val other = "q7yco2ucdtcxcyiswidsg4axwedijcjlwzwcytde54akhskowbz2dxad.onion"

    private fun outcome(
        host: String = onion,
        status: app.onionlive.checker.domain.CheckStatus = app.onionlive.checker.domain.CheckStatus.ONLINE,
        elapsed: Long = 100,
    ) = ProbeOutcome(
        address = (OnionAddress.parse(host) as OnionAddress.Companion.Result.Valid).address,
        rawInput = host,
        status = status,
        httpStatus = if (status == app.onionlive.checker.domain.CheckStatus.ONLINE) 200 else null,
        elapsedMs = elapsed,
    )

    @Test
    fun `Neue Bibliothek startet leer`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()

        val state = repo.state.value
        assertTrue(state is LibraryState.Ready)
        assertTrue((state as LibraryState.Ready).entries.isEmpty())
    }

    @Test
    fun `Speichern fuegt einen Eintrag hinzu`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()

        repo.save(outcome())
        advanceUntilIdle()

        val eintraege = (repo.state.value as LibraryState.Ready).entries
        assertEquals(1, eintraege.size)
        assertEquals(onion, eintraege.first().address)
        assertEquals("ONLINE", eintraege.first().lastStatus)
    }

    @Test
    fun `Erneutes Speichern aktualisiert statt zu duplizieren`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()

        repo.save(outcome())
        advanceUntilIdle()
        repo.save(outcome(status = app.onionlive.checker.domain.CheckStatus.OFFLINE))
        advanceUntilIdle()

        val eintraege = (repo.state.value as LibraryState.Ready).entries
        assertEquals("Es darf nur einen Eintrag geben", 1, eintraege.size)
        assertEquals("OFFLINE", eintraege.first().lastStatus)
    }

    @Test
    fun `Verlauf waechst und wird begrenzt`() = runTest {
        var zeit = 1_000L
        val repo = repository(this, now = { zeit++ })
        advanceUntilIdle()

        repeat(LibraryEntry.MAX_HISTORY + 10) { repo.save(outcome()) }
        advanceUntilIdle()

        val eintrag = (repo.state.value as LibraryState.Ready).entries.first()
        assertEquals(
            "Verlauf muss begrenzt bleiben",
            LibraryEntry.MAX_HISTORY,
            eintrag.history.size,
        )
    }

    @Test
    fun `Verlauf traegt die Metadaten der Pruefung`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()

        repo.save(outcome(elapsed = 842))
        advanceUntilIdle()

        val record = (repo.state.value as LibraryState.Ready).entries.first().history.first()
        assertEquals("ONLINE", record.status)
        assertEquals(200, record.httpStatus)
        assertEquals(842, record.elapsedMs)
    }

    @Test
    fun `Public Key wird gespeichert und beim Laden geprueft`() = runTest {
        val datei = File(tmp.root, "library.olc")
        val repo1 = repository(this, datei)
        advanceUntilIdle()
        repo1.save(outcome())
        advanceUntilIdle()

        val repo2 = repository(this, datei)
        advanceUntilIdle()

        val eintrag = (repo2.state.value as LibraryState.Ready).entries.first()
        val erwartet = (OnionAddress.parse(onion) as OnionAddress.Companion.Result.Valid).address
        assertEquals(erwartet.publicKeyBase32, eintrag.publicKey)
    }

    @Test
    fun `Mehrere Dienste werden nach Aktualitaet sortiert`() = runTest {
        var zeit = 1_000L
        val repo = repository(this, now = { zeit += 1000; zeit })
        advanceUntilIdle()

        repo.save(outcome(host = onion))
        advanceUntilIdle()
        repo.save(outcome(host = other))
        advanceUntilIdle()

        val eintraege = (repo.state.value as LibraryState.Ready).entries
        assertEquals(2, eintraege.size)
        assertEquals("Zuletzt geprueft muss vorne stehen", other, eintraege.first().address)
    }

    @Test
    fun `Entfernen loescht den Eintrag`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()
        repo.save(outcome())
        advanceUntilIdle()

        repo.remove(onion)
        advanceUntilIdle()

        assertTrue((repo.state.value as LibraryState.Ready).entries.isEmpty())
    }

    @Test
    fun `Ungueltiges Ergebnis wird nicht gespeichert`() = runTest {
        val repo = repository(this)
        advanceUntilIdle()

        val gespeichert = repo.save(
            ProbeOutcome(
                address = null,
                rawInput = "ungueltig",
                status = app.onionlive.checker.domain.CheckStatus.INVALID,
            ),
        )
        advanceUntilIdle()

        assertFalse("Ohne Adresse gibt es nichts zu speichern", gespeichert)
        assertTrue((repo.state.value as LibraryState.Ready).entries.isEmpty())
    }

    @Test
    fun `Daten ueberleben ein Neustart hinweg`() = runTest {
        val datei = File(tmp.root, "library.olc")

        repository(this, datei).also { repo ->
            advanceUntilIdle()
            repo.save(outcome())
            advanceUntilIdle()
        }

        val neu = repository(this, datei)
        advanceUntilIdle()

        assertEquals(1, (neu.state.value as LibraryState.Ready).entries.size)
    }

    @Test
    fun `Falscher Schluessel fuehrt zu Unreadable, nicht zu Datenverlust`() = runTest {
        val datei = File(tmp.root, "library.olc")

        val r1 = repository(this, datei)
        advanceUntilIdle()
        r1.save(outcome())
        advanceUntilIdle()

        val r2 = LibraryRepository(
            store = EncryptedLibraryStoreTestFactory.create(datei, seed = 2),
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = r2.state.value
        assertTrue("Zustand muss Unreadable sein, war $state", state is LibraryState.Unreadable)
        assertTrue(
            "Die Datei darf nicht geloescht werden",
            datei.exists(),
        )
    }

    @Test
    fun `Loeschen leert die Bibliothek und die Datei`() = runTest {
        val datei = File(tmp.root, "library.olc")
        val repo = repository(this, datei)
        advanceUntilIdle()
        repo.save(outcome())
        advanceUntilIdle()

        repo.clear()
        advanceUntilIdle()

        assertTrue((repo.state.value as LibraryState.Ready).entries.isEmpty())
        assertFalse(datei.exists())
    }

    @Test
    fun `Status laesst sich aus dem Eintrag ableiten`() {
        val eintrag = LibraryEntry(address = onion, publicKey = "", lastStatus = "OFFLINE")
        assertEquals(app.onionlive.checker.domain.CheckStatus.OFFLINE, LibraryRepository.statusOf(eintrag))

        val kaputt = LibraryEntry(address = onion, publicKey = "", lastStatus = "QUATSCH")
        assertEquals(app.onionlive.checker.domain.CheckStatus.UNKNOWN, LibraryRepository.statusOf(kaputt))

        val leer = LibraryEntry(address = onion, publicKey = "")
        assertEquals(app.onionlive.checker.domain.CheckStatus.UNKNOWN, LibraryRepository.statusOf(leer))
    }

    private fun repository(
        scope: kotlinx.coroutines.CoroutineScope,
        file: File = File(tmp.root, "library.olc"),
        now: () -> Long = { 1_000L },
    ) = LibraryRepository(
        store = EncryptedLibraryStoreTestFactory.create(file, now = now),
        scope = scope,
        // Der Test steuert den Ablauf; Dispatchers.IO waere nicht kontrollierbar
        ioDispatcher = StandardTestDispatcher((scope as TestScope).testScheduler),
        now = now,
    )
}
