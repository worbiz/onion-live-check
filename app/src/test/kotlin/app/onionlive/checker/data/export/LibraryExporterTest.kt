package app.onionlive.checker.data.export

import app.onionlive.checker.core.crypto.Pbkdf2
import app.onionlive.checker.data.library.LibraryDocument
import app.onionlive.checker.data.library.LibraryEntry
import app.onionlive.checker.data.library.CheckRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests von Export und Import.
 *
 * Kern: Die Exportdatei muss ohne das Passwort **vollstaendig unlesbar** sein -
 * auch fuer jemanden, der die Datei direkt oeffnet. Sie ist schliesslich genau
 * dafuer gedacht, das Geraet zu verlassen.
 */
class LibraryExporterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val exporter = LibraryExporter()
    private val passphrase = "ein-sehr-langes-passwort"

    private val document = LibraryDocument(
        entries = listOf(
            LibraryEntry(
                address = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion",
                publicKey = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrs",
                lastCheckedAt = 1_700_000_000_000,
                lastStatus = "ONLINE",
                history = listOf(
                    CheckRecord(1_700_000_000_000, "ONLINE", 200, 842, "DuckDuckGo"),
                ),
            ),
        ),
    )

    @Test
    fun `Export und Import ergeben identische Daten`() {
        val ziel = File(tmp.root, "export.olcexp")
        assertTrue(exporter.export(ziel, document, passphrase) is LibraryExporter.ExportResult.Success)

        val ergebnis = exporter.import(ziel, passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Success)
        assertEquals(document, (ergebnis as LibraryExporter.ImportResult.Success).document)
    }

    @Test
    fun `Exportdatei enthaelt keinen lesbaren Inhalt`() {
        val ziel = File(tmp.root, "export.olcexp")
        exporter.export(ziel, document, passphrase)

        val text = ziel.readBytes().toString(Charsets.ISO_8859_1)

        assertFalse("Adresse darf nicht lesbar sein", text.contains("duckduckgo"))
        assertFalse("Titel darf nicht lesbar sein", text.contains("DuckDuckGo"))
        assertFalse("Status darf nicht lesbar sein", text.contains("ONLINE"))
        assertFalse("Feldname darf nicht lesbar sein", text.contains("lastCheckedAt"))
        assertFalse("Passwort darf nicht enthalten sein", text.contains(passphrase))
        assertTrue("Nur die Kennung ist erkennbar", text.contains("OLCEXP"))
    }

    @Test
    fun `Falsches Passwort wird abgelehnt`() {
        val ziel = File(tmp.root, "export.olcexp")
        exporter.export(ziel, document, passphrase)

        val ergebnis = exporter.import(ziel, "ganz-anderes-passwort")
        assertTrue(ergebnis is LibraryExporter.ImportResult.Failed)
        assertEquals(
            LibraryExporter.Reason.WRONG_PASSPHRASE,
            (ergebnis as LibraryExporter.ImportResult.Failed).reason,
        )
    }

    @Test
    fun `Kurzes Passwort wird abgelehnt`() {
        val ziel = File(tmp.root, "export.olcexp")
        val ergebnis = exporter.export(ziel, document, "kurz")

        assertTrue(ergebnis is LibraryExporter.ExportResult.Failed)
        assertEquals(
            LibraryExporter.Reason.WEAK_PASSPHRASE,
            (ergebnis as LibraryExporter.ExportResult.Failed).reason,
        )
        assertFalse("Es darf keine Datei entstehen", ziel.exists())
    }

    @Test
    fun `Leeres Passwort wird abgelehnt`() {
        val ziel = File(tmp.root, "export.olcexp")
        val ergebnis = exporter.export(ziel, document, "")

        assertTrue(ergebnis is LibraryExporter.ExportResult.Failed)
        assertEquals(
            LibraryExporter.Reason.WEAK_PASSPHRASE,
            (ergebnis as LibraryExporter.ExportResult.Failed).reason,
        )
    }

    @Test
    fun `Manipulierte Exportdatei wird abgelehnt`() {
        val ziel = File(tmp.root, "export.olcexp")
        exporter.export(ziel, document, passphrase)

        val bytes = ziel.readBytes()
        bytes[bytes.size - 1] = (bytes.last() + 1).toByte()
        ziel.writeBytes(bytes)

        val ergebnis = exporter.import(ziel, passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Failed)
    }

    @Test
    fun `Falsche Kennung wird erkannt`() {
        val fremd = File(tmp.root, "fremd.dat")
        fremd.writeBytes(ByteArray(200) { 0x42 })

        val ergebnis = exporter.import(fremd, passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Failed)
        assertEquals(
            LibraryExporter.Reason.UNKNOWN_FORMAT,
            (ergebnis as LibraryExporter.ImportResult.Failed).reason,
        )
    }

    @Test
    fun `Fehlende Datei wird erkannt`() {
        val ergebnis = exporter.import(File(tmp.root, "gibtesnicht.olcexp"), passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Failed)
    }

    @Test
    fun `Jeder Export nutzt ein neues Salt und eine neue Nonce`() {
        val a = File(tmp.root, "a.olcexp")
        val b = File(tmp.root, "b.olcexp")
        exporter.export(a, document, passphrase)
        exporter.export(b, document, passphrase)

        assertFalse(
            "Zwei Exporte mit gleichem Inhalt duerfen nicht gleich sein",
            a.readBytes().contentEquals(b.readBytes()),
        )
    }

    @Test
    fun `Leere Bibliothek laesst sich exportieren und importieren`() {
        val ziel = File(tmp.root, "leer.olcexp")
        val leer = LibraryDocument(entries = emptyList())

        assertTrue(exporter.export(ziel, leer, passphrase) is LibraryExporter.ExportResult.Success)
        val ergebnis = exporter.import(ziel, passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Success)
        assertTrue((ergebnis as LibraryExporter.ImportResult.Success).document.entries.isEmpty())
    }

    @Test
    fun `Gleiches Passwort auf zwei Geraeten erkennt dieselbe Datei`() {
        // Kern des Exports: der Schluessel haengt NICHT am Geraet
        val ziel = File(tmp.root, "export.olcexp")
        exporter.export(ziel, document, passphrase)

        val aufAnderemGeraet = LibraryExporter()   // frische Instanz = "anderes Geraet"
        val ergebnis = aufAnderemGeraet.import(ziel, passphrase)
        assertTrue(ergebnis is LibraryExporter.ImportResult.Success)
    }

    @Test
    fun `PBKDF2 liefert fuer gleiche Eingaben denselben Schluessel`() {
        val salt = Pbkdf2.newSalt()
        val a = Pbkdf2.deriveKey(passphrase.toCharArray(), salt, iterations = 1000)
        val b = Pbkdf2.deriveKey(passphrase.toCharArray(), salt, iterations = 1000)

        assertTrue(a.encoded.contentEquals(b.encoded))
    }

    @Test
    fun `PBKDF2 liefert fuer verschiedene Salts verschiedene Schluessel`() {
        val a = Pbkdf2.deriveKey(passphrase.toCharArray(), Pbkdf2.newSalt(), iterations = 1000)
        val b = Pbkdf2.deriveKey(passphrase.toCharArray(), Pbkdf2.newSalt(), iterations = 1000)

        assertFalse(a.encoded.contentEquals(b.encoded))
    }

    @Test
    fun `Passwortpruefung weist zu kurze Werte zurueck`() {
        listOf("", "a", "kurz123").forEach {
            val fehler = runCatching { Pbkdf2.requireStrongEnough(it) }.exceptionOrNull()
            assertTrue("'$it' muss abgelehnt werden", fehler is Pbkdf2.WeakPassphraseException)
        }
        listOf("        ", "\t\t\n").forEach {
            val fehler = runCatching { Pbkdf2.requireStrongEnough(it) }.exceptionOrNull()
            assertTrue("Nur Leerzeichen muss abgelehnt werden", fehler is Pbkdf2.WeakPassphraseException)
        }
    }

    @Test
    fun `Ausreichend langes Passwort wird akzeptiert`() {
        Pbkdf2.requireStrongEnough("achtzeichen")
    }
}
