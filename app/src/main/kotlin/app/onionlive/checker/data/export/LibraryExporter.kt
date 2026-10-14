package app.onionlive.checker.data.export

import app.onionlive.checker.core.crypto.Pbkdf2
import app.onionlive.checker.data.library.LibraryDocument
import kotlinx.serialization.json.Json
import app.onionlive.checker.data.crypto.GcmCipher
import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKey

/**
 * Export und Import der Bibliothek als passwortgeschuetzte Datei.
 *
 * Zweck: Der Keystore-Schluessel der Bibliothek ist an ein Geraet gebunden. Wer
 * den Datenbestand auf ein anderes Geraet bringen will, braucht deshalb einen
 * Weg **ausserhalb** des Geraeteschluessels - mit eigenem Passwort.
 *
 * Format:
 * ```
 * "OLCEXP" (6 B) │ Version (1 B) │ Salt (16 B) │ Nonce (12 B) │ AES-256-GCM(...)
 * ```
 * Salt und Nonce sind pro Export zufaellig, das Passwort schuetzt den Inhalt
 * auch dann, wenn die Datei in fremde Haende gerät.
 */
class LibraryExporter(
    private val json: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        // Standardwerte mitschreiben: sonst waere die Datei bei einer leeren
        // Bibliothek "{}" und ein spaeterer Formatwechsel schwer erkennbar.
        encodeDefaults = true
    },
) {

    sealed interface ExportResult {
        data class Success(val file: File) : ExportResult
        data class Failed(val reason: Reason) : ExportResult
    }

    sealed interface ImportResult {
        data class Success(val document: LibraryDocument) : ImportResult

        /** Passwort falsch oder Datei manipuliert. */
        data class Failed(val reason: Reason) : ImportResult
    }

    enum class Reason {
        WEAK_PASSPHRASE,
        WRONG_PASSPHRASE,
        DAMAGED,
        UNKNOWN_FORMAT,
    }

    fun export(
        target: File,
        document: LibraryDocument,
        passphrase: String,
    ): ExportResult {
        try {
            Pbkdf2.requireStrongEnough(passphrase)
        } catch (_: Pbkdf2.WeakPassphraseException) {
            return ExportResult.Failed(Reason.WEAK_PASSPHRASE)
        }

        return try {
            val salt = Pbkdf2.newSalt()
            val nonce = ByteArray(GcmCipher.NONCE_LENGTH).also { SecureRandom().nextBytes(it) }
            val key = Pbkdf2.deriveKey(passphrase.toCharArray(), salt)

            val header = MAGIC.toByteArray(Charsets.US_ASCII) +
                byteArrayOf(FORMAT_VERSION) +
                salt +
                nonce

            val plaintext = json.encodeToString(LibraryDocument.serializer(), document).encodeToByteArray()
            val cipherText = encryptWithNonce(key, nonce, plaintext, header)

            target.parentFile?.mkdirs()
            target.writeBytes(header + cipherText)
            ExportResult.Success(target)
        } catch (_: Exception) {
            ExportResult.Failed(Reason.DAMAGED)
        }
    }

    fun import(source: File, passphrase: String): ImportResult {
        if (!source.exists()) return ImportResult.Failed(Reason.DAMAGED)

        val bytes = try {
            source.readBytes()
        } catch (_: Exception) {
            return ImportResult.Failed(Reason.DAMAGED)
        }

        val headerSize = MAGIC.length + 1 + Pbkdf2.SALT_LENGTH + GcmCipher.NONCE_LENGTH
        if (bytes.size <= headerSize) return ImportResult.Failed(Reason.DAMAGED)

        val magic = String(bytes, 0, MAGIC.length, Charsets.US_ASCII)
        if (magic != MAGIC) return ImportResult.Failed(Reason.UNKNOWN_FORMAT)

        val salt = bytes.copyOfRange(MAGIC.length + 1, MAGIC.length + 1 + Pbkdf2.SALT_LENGTH)
        val nonce = bytes.copyOfRange(
            MAGIC.length + 1 + Pbkdf2.SALT_LENGTH,
            headerSize,
        )
        val header = bytes.copyOfRange(0, headerSize)
        val body = bytes.copyOfRange(headerSize, bytes.size)

        val plaintext = try {
            val key = Pbkdf2.deriveKey(passphrase.toCharArray(), salt)
            decryptWithNonce(key, nonce, body, header)
        } catch (_: javax.crypto.AEADBadTagException) {
            return ImportResult.Failed(Reason.WRONG_PASSPHRASE)
        } catch (_: Exception) {
            return ImportResult.Failed(Reason.DAMAGED)
        }

        return try {
            ImportResult.Success(
                json.decodeFromString(LibraryDocument.serializer(), plaintext.decodeToString()),
            )
        } catch (_: Exception) {
            ImportResult.Failed(Reason.DAMAGED)
        }
    }

    private fun encryptWithNonce(
        key: SecretKey,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
    ): ByteArray = GcmCipher.encrypt(key, nonce, plaintext, aad)

    private fun decryptWithNonce(
        key: SecretKey,
        nonce: ByteArray,
        body: ByteArray,
        aad: ByteArray,
    ): ByteArray = GcmCipher.decrypt(key, nonce, body, aad)

    companion object {
        const val MAGIC = "OLCEXP"
        const val FORMAT_VERSION: Byte = 1
    }
}
