package app.onionlive.checker.tor.bridge

import app.onionlive.checker.data.crypto.AesGcm
import app.onionlive.checker.data.crypto.InMemorySecretKeyProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.createTempDirectory

class EncryptedBridgeStoreTest {

    private fun store(
        file: File = createTempDirectory().toFile().resolve(EncryptedBridgeStore.FILE_NAME),
        key: InMemorySecretKeyProvider = InMemorySecretKeyProvider(),
        deleted: MutableList<Boolean> = mutableListOf(),
    ): EncryptedBridgeStore = EncryptedBridgeStore(
        file = file,
        crypto = AesGcm(key),
        keyDeleter = { deleted += true },
    )

    @Test
    fun `leere Datei liefert Empty`() {
        val dir = createTempDirectory().toFile()
        val store = store(file = File(dir, EncryptedBridgeStore.FILE_NAME))

        assertTrue(store.load() is EncryptedBridgeStore.LoadResult.Empty)
    }

    @Test
    fun `speichern und laden roundtrip`() {
        val file = createTempDirectory().toFile().resolve(EncryptedBridgeStore.FILE_NAME)
        val key = InMemorySecretKeyProvider()
        val s = store(file = file, key = key)
        val config = BridgeDocument(
            enabled = true,
            lines = listOf("obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc"),
        )

        s.save(config)
        val loaded = s.load() as EncryptedBridgeStore.LoadResult.Success

        assertEquals(config, loaded.document)
    }

    @Test
    fun `falscher Schluessel wird als Undecryptable gemeldet`() {
        val file = createTempDirectory().toFile().resolve(EncryptedBridgeStore.FILE_NAME)
        store(file = file, key = fixedKey(1)).save(
            BridgeDocument(enabled = true, lines = listOf("obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc")),
        )

        val loaded = store(file = file, key = fixedKey(2)).load()

        assertTrue(loaded is EncryptedBridgeStore.LoadResult.Undecryptable)
        assertEquals(
            EncryptedBridgeStore.Reason.WRONG_KEY,
            (loaded as EncryptedBridgeStore.LoadResult.Undecryptable).reason,
        )
    }

    @Test
    fun `manipulierte Datei wird nicht als Erfolg geladen`() {
        val file = createTempDirectory().toFile().resolve(EncryptedBridgeStore.FILE_NAME)
        val s = store(file = file)
        s.save(BridgeDocument(enabled = true, lines = listOf("obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc")))

        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last() + 1).toByte()
        file.writeBytes(bytes)

        assertTrue(s.load() is EncryptedBridgeStore.LoadResult.Undecryptable)
    }

    @Test
    fun `delete entfernt Datei und ruft Key-Loeschung`() {
        val file = createTempDirectory().toFile().resolve(EncryptedBridgeStore.FILE_NAME)
        val deleted = mutableListOf<Boolean>()
        val s = store(file = file, deleted = deleted)
        s.save(BridgeDocument(enabled = true, lines = emptyList()))

        s.delete()

        assertFalse(file.exists())
        assertEquals(listOf(true), deleted)
    }

    private fun fixedKey(seed: Int): InMemorySecretKeyProvider =
        InMemorySecretKeyProvider(SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES"))
}
