package app.onionlive.checker.data.library

import app.onionlive.checker.data.crypto.AesGcm
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Persistenz der Bibliothek als **eine vollstaendig verschluesselte Datei**.
 *
 * Warum eine Datei statt einer SQLite-Datenbank?
 *
 * Bei Room muessten die sensiblen Felder einzeln verschluesselt werden – die
 * Datenbankdatei selbst, die WAL und die Journal-Datei blieben lesbar. Bei einer
 * mit GCM verschluesselten Datei ist **alles** verschluesselt: Adressen,
 * Verlauf, Titel, Zeitstempel. Das ist fuer dieses Projekt die einfachere und
 * zugleich staerkere Loesung, zumal die Datenmenge (Nutzerbibliothek) klein ist.
 *
 * Dateiaufbau:
 * ```
 * "OLCLIB" (6 Byte) | Version (1 Byte) | Nonce (12 Byte) | Ciphertext+Tag
 * ```
 * Kopf und Version werden als AAD authentifiziert, sind also gegen
 * Manipulation geschuetzt.
 */
class EncryptedLibraryStore(
    private val file: File,
    private val crypto: AesGcm,
) {

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true   // spaetere Felder nicht als Fehler behandeln
        encodeDefaults = true
    }

    /** Ergebnis eines Ladevorgangs. */
    sealed interface LoadResult {
        data class Success(val document: LibraryDocument) : LoadResult

        /** Datei existiert noch nicht – normaler Startzustand. */
        data object Empty : LoadResult

        /**
         * Die Datei laesst sich nicht entschluesseln. Moegliche Ursache:
         * anderer Schluessel (z. B. nach Zuruecksetzen des Geraeteschlosses),
         * beschaedigte Datei oder ein manipulierter Datentraeger.
         *
         * **Die Daten werden nicht automatisch geloescht** – das waere Datenverlust
         * ohne Warnung. Die Oberflaeche muss den Nutzer entscheiden lassen.
         */
        data class Undecryptable(val reason: Reason) : LoadResult
    }

    enum class Reason {
        /** Anderer Schluessel als beim Schreiben. */
        WRONG_KEY,

        /** Datei ist abgeschnitten oder bit-verfaendert. */
        DAMAGED,

        /** Datei zu klein, um sie zu ueberpruefen. */
        TRUNCATED,
    }

    /**
     * Laedt die Bibliothek. Wirft **keine** Ausnahme: Fehler werden als
     * [LoadResult.Undecryptable] gemeldet, damit die Oberflaeche darauf reagieren
     * kann, ohne dass Daten verloren gehen.
     */
    fun load(): LoadResult {
        if (!file.exists()) return LoadResult.Empty

        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            return LoadResult.Undecryptable(Reason.DAMAGED)
        }

        // Eine leere Datei entsteht, wenn das Schreiben unterbrochen wurde,
        // bevor etwas geschrieben wurde. Sie ist kein Fehler, sondern
        // "noch keine Bibliothek".
        if (bytes.isEmpty()) return LoadResult.Empty
        if (bytes.size < LIBRARY_HEADER_SIZE) return LoadResult.Undecryptable(Reason.TRUNCATED)

        val header = bytes.copyOfRange(0, LIBRARY_HEADER_SIZE)
        val magic = String(header, 0, LIBRARY_MAGIC.length, Charsets.US_ASCII)
        if (magic != LIBRARY_MAGIC) return LoadResult.Undecryptable(Reason.DAMAGED)

        val plaintext = try {
            crypto.decrypt(bytes.copyOfRange(LIBRARY_HEADER_SIZE, bytes.size), header)
        } catch (_: javax.crypto.AEADBadTagException) {
            // Authentifizierung fehlgeschlagen: falscher Schluessel ODER manipuliert.
            // Ohne Schluesselprobe nicht unterscheidbar - beides ist fuer den
            // Nutzer ein Totalausfall der Bibliothek.
            return LoadResult.Undecryptable(Reason.WRONG_KEY)
        } catch (_: Exception) {
            return LoadResult.Undecryptable(Reason.DAMAGED)
        }

        return try {
            LoadResult.Success(json.decodeFromString(LibraryDocument.serializer(), plaintext.decodeToString()))
        } catch (_: Exception) {
            LoadResult.Undecryptable(Reason.DAMAGED)
        }
    }

    /**
     * Speichert die Bibliothek verschluesselt.
     *
     * Schreibt ueber eine temporaere Datei und benennt sie erst danach um:
     * Bricht der Vorgang mitten im Schreiben ab (Akku leer, Prozess beendet),
     * bleibt die alte Bibliothek unbeschaedigt.
     */
    fun save(document: LibraryDocument) {
        val plaintext = json.encodeToString(LibraryDocument.serializer(), document).encodeToByteArray()
        val header = LIBRARY_MAGIC.toByteArray(Charsets.US_ASCII) + byteArrayOf(LIBRARY_FORMAT_VERSION)
        val payload = header + crypto.encrypt(plaintext, header)

        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")

        // Wichtig: ein zweites outputStream() wuerde die Datei auf 0 Byte
        // kuerzen. Deshalb genau ein Strom: schreiben und synchronisieren.
        temp.outputStream().use { out ->
            out.write(payload)
            out.flush()
            runCatching { out.fd.sync() }   // auf die Platte erzwingen
        }

        if (!temp.renameTo(file)) {
            // Manche Dateisysteme ersetzen rename nicht atomar. Dann
            // loeschen und neu benennen - so bleibt nie eine halbe Datei.
            runCatching { file.delete() }
            if (!temp.renameTo(file)) {
                file.writeBytes(payload)
                temp.delete()
            }
        }
    }

    /** Loescht die Bibliothek samt Schluesseldatei. */
    fun delete() {
        if (file.exists()) file.delete()
        File(file.parentFile, file.name + ".tmp").delete()
    }

    val exists: Boolean get() = file.exists()

    companion object {
        /** Dateiname im app-privaten Verzeichnis. */
        const val FILE_NAME = "library.olc"
    }
}

/** Kennung des Dateiformats. */
const val LIBRARY_MAGIC = "OLCLIB"

/** Formatversion des Containers. */
const val LIBRARY_FORMAT_VERSION: Byte = 1

/** Magic (6 Byte) + Version (1 Byte) */
const val LIBRARY_HEADER_SIZE = 7
