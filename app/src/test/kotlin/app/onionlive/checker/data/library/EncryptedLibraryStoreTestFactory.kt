package app.onionlive.checker.data.library

import app.onionlive.checker.data.crypto.AesGcm
import app.onionlive.checker.data.crypto.InMemorySecretKeyProvider
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Testhilfe: erzeugt Stores mit reproduzierbarem Schluessel.
 *
 * Ein fester Schluessel macht die Tests wiederholbar; ein variabler Seed
 * erlaubt den Fall "anderer Schluessel" gezielt zu pruefen.
 */
object EncryptedLibraryStoreTestFactory {

    fun create(file: File, seed: Int = 1, now: () -> Long = { 1_000L }): EncryptedLibraryStore {
        val key: SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")
        return EncryptedLibraryStore(
            file = file,
            crypto = AesGcm(InMemorySecretKeyProvider(key)),
        )
    }
}
