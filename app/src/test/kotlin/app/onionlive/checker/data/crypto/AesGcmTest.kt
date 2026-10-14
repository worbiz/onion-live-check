package app.onionlive.checker.data.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

/**
 * Tests der Verschluesselung.
 *
 * Laeuft auf der JVM mit einem Schluessel aus dem Arbeitsspeicher - dadurch
 * laesst sich **ohne Geraet** beweisen, dass die Daten tatsaechlich
 * unlesbar sind und bei Manipulation auffallen.
 */
class AesGcmTest {

    private val keyProvider = InMemorySecretKeyProvider()
    private val crypto = AesGcm(keyProvider)

    @Test
    fun `Verschluesselter Text enthaelt den Klartext nicht`() {
        val klartext = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
        val cipher = crypto.encrypt(klartext.toByteArray())

        val alsText = String(cipher, Charsets.ISO_8859_1)
        assertFalse("Der Klartext darf nicht im Chiffretext auftauchen", alsText.contains(klartext))
        assertFalse(alsText.contains("duckduck"))
    }

    @Test
    fun `Entschluesseln liefert das Original zurueck`() {
        val original = "Onion Live Check – Inhalt mit Umlauten: äöü".toByteArray()
        val cipher = crypto.encrypt(original)

        assertArrayEquals(original, crypto.decrypt(cipher))
    }

    @Test
    fun `Jede Verschluesselung nutzt eine eigene Nonce`() {
        val a = crypto.encrypt("gleicher Text".toByteArray())
        val b = crypto.encrypt("gleicher Text".toByteArray())

        assertFalse("Gleicher Klartext darf nicht gleiche Chiffre ergeben", a.contentEquals(b))
        assertArrayEquals(crypto.decrypt(a), crypto.decrypt(b))
    }

    @Test
    fun `Manipulation des Chiffrats wird erkannt`() {
        val cipher = crypto.encrypt("geheimer Inhalt".toByteArray())
        cipher[cipher.size - 1] = (cipher.last() + 1).toByte()

        assertThrows(AEADBadTagException::class.java) {
            crypto.decrypt(cipher)
        }
    }

    @Test
    fun `Aenderungen an der Nonce werden erkannt`() {
        val cipher = crypto.encrypt("geheimer Inhalt".toByteArray())
        cipher[0] = (cipher[0] + 1).toByte()

        assertThrows(AEADBadTagException::class.java) {
            crypto.decrypt(cipher)
        }
    }

    @Test
    fun `Aenderungen am AAD werden erkannt`() {
        val aad = "OLCLIB".toByteArray()
        val cipher = crypto.encrypt("Nutzerdaten".toByteArray(), aad)

        // Richtiger Text, falscher Kontext -> Authentifizierung schlaegt fehl
        assertThrows(AEADBadTagException::class.java) {
            crypto.decrypt(cipher, "ANDER".toByteArray())
        }
        assertArrayEquals("Nutzerdaten".toByteArray(), crypto.decrypt(cipher, aad))
    }

    @Test
    fun `Ein anderer Schluessel kann nicht entschluesseln`() {
        val cipher = crypto.encrypt("geheim".toByteArray())
        val fremdes = AesGcm(InMemorySecretKeyProvider())

        assertFalse("Fremder Schluessel darf nicht entschluesseln koennen", fremdes.canDecrypt(cipher))
    }

    @Test
    fun `Kurze Eingaben funktionieren`() {
        listOf("", "a", "ab", "abc", "abcd", "abcde", "0123456789abcdef").forEach { text ->
            val cipher = crypto.encrypt(text.toByteArray())
            assertEquals(text, String(crypto.decrypt(cipher)))
        }
    }

    @Test
    fun `Leere Eingaben sind erlaubt und sicher`() {
        val cipher = crypto.encrypt(ByteArray(0))
        assertArrayEquals(ByteArray(0), crypto.decrypt(cipher))
    }

    @Test
    fun `Abgeschnittene Daten werden abgelehnt`() {
        assertThrows(IllegalArgumentException::class.java) {
            crypto.decrypt(ByteArray(AesGcm.NONCE_LENGTH))
        }
        assertThrows(IllegalArgumentException::class.java) {
            crypto.decrypt(ByteArray(3))
        }
    }

    @Test
    fun `Schluessel ist 256 Bit stark`() {
        assertEquals(32, keyProvider.getOrCreateKey().encoded.size)
    }

    @Test
    fun `Grosse Datenmenge wird korrekt verarbeitet`() {
        val gross = ByteArray(512 * 1024) { (it % 251).toByte() }
        val cipher = crypto.encrypt(gross)
        assertArrayEquals(gross, crypto.decrypt(cipher))
    }
}
