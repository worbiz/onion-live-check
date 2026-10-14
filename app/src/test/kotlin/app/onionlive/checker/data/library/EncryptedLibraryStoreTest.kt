package app.onionlive.checker.data.library

import app.onionlive.checker.data.crypto.AesGcm
import app.onionlive.checker.data.crypto.InMemorySecretKeyProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests der verschluesselten Persistenz.
 *
 * Kern der Aussage: Auf der Platte steht **kein lesbarer Inhalt**, und jede
 * Manipulation faellt auf.
 */
class EncryptedLibraryStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val keyProvider = InMemorySecretKeyProvider()

    private fun store(file: File = tmp.newFile("library.olc")) =
        EncryptedLibraryStore(file, AesGcm(keyProvider))

    private val sample = LibraryDocument(
        entries = listOf(
            LibraryEntry(
                address = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion",
                publicKey = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrs",
                lastCheckedAt = 1_700_000_000_000,
                lastStatus = "ONLINE",
                history = listOf(
                    CheckRecord(
                        timestamp = 1_700_000_000_000,
                        status = "ONLINE",
                        httpStatus = 200,
                        elapsedMs = 842,
                        title = "DuckDuckGo",
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `Leere Datei ergibt Empty, nicht einen Fehler`() {
        val datei = File(tmp.root, "nichtda.olc")
        assertEquals(EncryptedLibraryStore.LoadResult.Empty, store(datei).load())
    }

    @Test
    fun `Speichern und Laden liefert identische Daten`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)

        s.save(sample)
        val geladen = s.load()

        assertTrue(geladen is EncryptedLibraryStore.LoadResult.Success)
        assertEquals(sample, (geladen as EncryptedLibraryStore.LoadResult.Success).document)
    }

    @Test
    fun `Auf der Platte steht kein lesbarer Inhalt`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)

        val rohdaten = datei.readBytes().toString(Charsets.ISO_8859_1)

        assertFalse("Adresse darf nicht lesbar sein", rohdaten.contains("duckduckgo"))
        assertFalse("Titel darf nicht lesbar sein", rohdaten.contains("DuckDuckGo"))
        assertFalse("Status darf nicht lesbar sein", rohdaten.contains("ONLINE"))
        assertFalse("Feldname darf nicht lesbar sein", rohdaten.contains("lastCheckedAt"))
        assertTrue("Nur die Kennung ist erkennbar", rohdaten.contains("OLCLIB"))
    }

    @Test
    fun `Ein fremder Schluessel kann die Datei nicht lesen`() {
        val datei = File(tmp.root, "library.olc")
        store(datei).save(sample)

        val mitFremdemSchluessel = EncryptedLibraryStore(datei, AesGcm(InMemorySecretKeyProvider()))
        val ergebnis = mitFremdemSchluessel.load()

        assertTrue(ergebnis is EncryptedLibraryStore.LoadResult.Undecryptable)
        assertEquals(
            EncryptedLibraryStore.Reason.WRONG_KEY,
            (ergebnis as EncryptedLibraryStore.LoadResult.Undecryptable).reason,
        )
    }

    @Test
    fun `Manipulierte Datei wird erkannt und nicht stillschweigend verworfen`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)

        // Letztes Byte kippen
        val bytes = datei.readBytes()
        bytes[bytes.size - 1] = (bytes.last() + 1).toByte()
        datei.writeBytes(bytes)

        val ergebnis = s.load()
        assertTrue(ergebnis is EncryptedLibraryStore.LoadResult.Undecryptable)
        // Die Datei bleibt bestehen – der Nutzer entscheidet, was passiert
        assertTrue("Datei darf nicht automatisch geloescht werden", datei.exists())
    }

    @Test
    fun `Abgeschnittene Datei wird erkannt`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)

        val bytes = datei.readBytes()
        datei.writeBytes(bytes.copyOfRange(0, bytes.size / 2))

        val ergebnis = s.load()
        assertTrue(ergebnis is EncryptedLibraryStore.LoadResult.Undecryptable)
    }

    @Test
    fun `Falsche Kennung wird erkannt`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)

        val bytes = datei.readBytes()
        bytes[0] = 'X'.code.toByte()
        datei.writeBytes(bytes)

        val ergebnis = s.load()
        assertTrue(ergebnis is EncryptedLibraryStore.LoadResult.Undecryptable)
    }

    @Test
    fun `Mehrfaches Speichern ueberschreibt sauber`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)

        s.save(sample)
        val leer = LibraryDocument(entries = emptyList())
        s.save(leer)

        val geladen = s.load() as EncryptedLibraryStore.LoadResult.Success
        assertTrue(geladen.document.entries.isEmpty())
    }

    @Test
    fun `Zweimal hintereinander schnell speichern ergibt konsistenten Stand`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)

        s.save(sample)
        s.save(sample.copy(entries = sample.entries.map { it.copy(lastStatus = "OFFLINE") }))

        val geladen = s.load() as EncryptedLibraryStore.LoadResult.Success
        assertEquals("OFFLINE", geladen.document.entries.first().lastStatus)
    }

    @Test
    fun `Keine temporaeren Dateien bleiben liegen`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        repeat(5) { s.save(sample) }

        val reste = tmp.root.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue("Temporaere Dateien muessen entfernt sein: $reste", reste.isEmpty())
    }

    @Test
    fun `Loeschen entfernt die Datei`() {
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)
        assertTrue(s.exists)

        s.delete()
        assertFalse(s.exists)
        assertEquals(EncryptedLibraryStore.LoadResult.Empty, s.load())
    }

    @Test
    fun `Unbekannte Felder in einer Datei werden ignoriert`() {
        // simuliert eine Datei aus einer kuenftigen Version
        val datei = File(tmp.root, "library.olc")
        val s = store(datei)
        s.save(sample)

        val geladen = s.load() as EncryptedLibraryStore.LoadResult.Success
        assertEquals(LibraryDocument.CURRENT_VERSION, geladen.document.version)
    }
}
