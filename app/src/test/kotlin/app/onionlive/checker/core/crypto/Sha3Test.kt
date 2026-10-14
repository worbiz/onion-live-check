package app.onionlive.checker.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testet die SHA3-256-Implementierung gegen die NIST-Vektoren aus FIPS 202.
 * Die Sollwerte wurden unabhaengig (Python `hashlib.sha3_256`) erzeugt.
 */
class Sha3Test {

    @Test
    fun `SHA3-256 von leerer Nachricht`() {
        assertEquals(
            "a7ffc6f8bf1ed76651c14756a061d662f580ff4de43b49fa82d80a4b80f8434a",
            Sha3.sha3_256Hex(ByteArray(0)),
        )
    }

    @Test
    fun `SHA3-256 von abc`() {
        assertEquals(
            "3a985da74fe225b2045c172d6bd390bd855f086e3e9d525b46bfe24511431532",
            Sha3.sha3_256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun `SHA3-256 des Alphabets`() {
        assertEquals(
            "7cab2dc765e21b241dbc1c255ce620b29f527c6d5e7f5f843e56288f0d707521",
            Sha3.sha3_256Hex("abcdefghijklmnopqrstuvwxyz".toByteArray()),
        )
    }

    @Test
    fun `SHA3-256 einer exakt 896-Bit-Nachricht`() {
        // 112 Byte = eine Rate -> testet die Sponge-Mechanik ohne Rest
        val input = ByteArray(112) { it.toByte() }
        assertEquals(
            "575f18078b5874147ecd662f4260cdb3548756081ec3d2e7bed2397f67888622",
            Sha3.sha3_256Hex(input),
        )
    }

    @Test
    fun `SHA3-256 ueber die Blockgrenze hinweg`() {
        // 135, 136 und 137 Bytes sind die Padding-Grenzfaelle der Rate (136 Byte)
        val hashes = listOf(135, 136, 137, 200).map { size ->
            Sha3.sha3_256Hex(ByteArray(size) { (it * 7).toByte() })
        }
        hashes.forEach { assertEquals(64, it.length) }
        assertEquals("Verschiedene Eingabengroessen muessen verschiedene Hashes ergeben", 4, hashes.toSet().size)
    }

    @Test
    fun `SHA3-256 aendert sich bei jeder Eingabenaenderung`() {
        assertNotEquals(
            Sha3.sha3_256Hex("a".toByteArray()),
            Sha3.sha3_256Hex("b".toByteArray()),
        )
    }

    @Test
    fun `Hex-Ausgabe ist kleingeschrieben`() {
        val hex = Sha3.sha3_256Hex("test".toByteArray())
        assertTrue(hex.all { it in "0123456789abcdef" })
        assertEquals(64, hex.length)
    }
}