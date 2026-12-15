package app.onionlive.checker.tor.bridge

import app.onionlive.checker.data.crypto.AesGcm
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Speichert die Bridge-Konfiguration als **eine verschluesselte Datei**.
 *
 * Bridge-Zeilen sind sensibel: Sie verraten, ueber welche Einstiegspunkte der
 * Nutzer Tor benutzt. Die Datei liegt deshalb im app-privaten `filesDir`, mit
 * AES-256-GCM und einem eigenen Keystore-Alias - getrennt von der Bibliothek.
 * Bei nicht entschluesselbarer Datei wird **nichts automatisch geloescht**;
 * die Oberflaeche muss den Nutzer entscheiden lassen.
 *
 * Aufbau: `"OLCBRG"` (6 Byte) | Version (1 Byte) | Nonce (12 Byte) | Ciphertext+Tag
 */
class EncryptedBridgeStore(
    private val file: File,
    private val crypto: AesGcm,
    /** Loescht optional den zugehoerigen Keystore-Schluessel. */
    private val keyDeleter: (() -> Unit)? = null,
) : BridgeStore {

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    sealed interface LoadResult {
        data class Success(val document: BridgeDocument) : LoadResult

        /** Noch keine Bridge-Datei - normaler Startzustand. */
        data object Empty : LoadResult

        /** Datei vorhanden, aber nicht lesbar (falscher Schluessel oder manipuliert). */
        data class Undecryptable(val reason: Reason) : LoadResult
    }

    enum class Reason {
        WRONG_KEY,
        DAMAGED,
        TRUNCATED,
    }

    override fun load(): LoadResult {
        if (!file.exists()) return LoadResult.Empty

        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return LoadResult.Undecryptable(Reason.DAMAGED)
        }

        if (bytes.isEmpty()) return LoadResult.Empty
        if (bytes.size > MAX_FILE_BYTES) return LoadResult.Undecryptable(Reason.DAMAGED)
        if (bytes.size < HEADER_SIZE) return LoadResult.Undecryptable(Reason.TRUNCATED)

        val header = bytes.copyOfRange(0, HEADER_SIZE)
        val magic = String(header, 0, MAGIC.length, Charsets.US_ASCII)
        if (magic != MAGIC) return LoadResult.Undecryptable(Reason.DAMAGED)

        val plaintext = try {
            crypto.decrypt(bytes.copyOfRange(HEADER_SIZE, bytes.size), header)
        } catch (_: javax.crypto.AEADBadTagException) {
            return LoadResult.Undecryptable(Reason.WRONG_KEY)
        } catch (_: Exception) {
            return LoadResult.Undecryptable(Reason.DAMAGED)
        }

        return try {
            val document = json.decodeFromString(BridgeDocument.serializer(), plaintext.decodeToString())
            if (document.version > BridgeDocument.CURRENT_VERSION) {
                LoadResult.Undecryptable(Reason.DAMAGED)
            } else {
                LoadResult.Success(document)
            }
        } catch (_: Exception) {
            LoadResult.Undecryptable(Reason.DAMAGED)
        }
    }

    /** Atomar schreiben: erst temporaer, dann umbenennen. */
    override fun save(document: BridgeDocument) {
        val plaintext = json.encodeToString(BridgeDocument.serializer(), document).encodeToByteArray()
        val header = MAGIC.toByteArray(Charsets.US_ASCII) + byteArrayOf(FORMAT_VERSION)
        val payload = header + crypto.encrypt(plaintext, header)

        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")

        temp.outputStream().use { out ->
            out.write(payload)
            out.flush()
            runCatching { out.fd.sync() }
        }

        if (!temp.renameTo(file)) {
            runCatching { file.delete() }
            if (!temp.renameTo(file)) {
                file.writeBytes(payload)
                temp.delete()
            }
        }
    }

    /**
     * Loescht Datei und (falls konfiguriert) den Keystore-Schluessel.
     * Beim naechsten Speichern wird ein frischer Schluessel erzeugt.
     */
    override fun delete() {
        val temp = File(file.parentFile, file.name + ".tmp")
        if (temp.exists() && !temp.delete()) {
            throw IOException("Temporaere Bridge-Datei konnte nicht geloescht werden")
        }

        if (file.exists() && !file.delete()) {
            throw IOException("Bridge-Datei konnte nicht geloescht werden")
        }

        // Schluessel erst entfernen, wenn keine verschluesselte Datei mehr
        // darauf verweist. Sonst bleibt eine unlesbare Datei zurueck.
        keyDeleter?.invoke()
    }

    val exists: Boolean get() = file.exists()

    companion object {
        const val FILE_NAME = "bridges.olc"
        const val MAGIC = "OLCBRG"
        const val FORMAT_VERSION: Byte = 1
        const val HEADER_SIZE = MAGIC.length + 1
        private const val MAX_FILE_BYTES = 64 * 1024
    }
}
