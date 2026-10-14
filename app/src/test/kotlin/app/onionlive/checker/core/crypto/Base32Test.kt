package app.onionlive.checker.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Base32 (RFC 4648, Kleinbuchstaben) - Testvektoren aus RFC 4648 Abschnitt 10. */
class Base32Test {

    @Test
    fun `Dekodiert die RFC-4648-Testvektoren`() {
        // "foo" -> MZXW6
        assertArrayEquals("foo".toByteArray(), Base32.decode("mzxw6"))
        // "fo" -> MZXQ
        assertArrayEquals("fo".toByteArray(), Base32.decode("mzxq"))
        // "foobar" -> MZXW6YTBOI
        assertArrayEquals("foobar".toByteArray(), Base32.decode("mzxw6ytboi"))
    }

    @Test
    fun `Dekodiert toleriert Grossbuchstaben`() {
        assertArrayEquals("foobar".toByteArray(), Base32.decode("MZXW6YTBOI"))
    }

    @Test
    fun `Encode und Decode sind invers zueinander`() {
        val original = ByteArray(35) { (it * 11).toByte() }
        val encoded = Base32.encode(original)
        assertEquals(56, encoded.length) // 35 Byte = 280 Bit = 56 Zeichen
        assertArrayEquals(original, Base32.decode(encoded))
    }

    @Test
    fun `Encode liefert Tor-Alphabet`() {
        val encoded = Base32.encode("foobar".toByteArray())
        assertEquals("mzxw6ytboi", encoded)
        assertTrue(encoded.all { it in "abcdefghijklmnopqrstuvwxyz234567" })
    }

    @Test
    fun `Leere Eingabe wird abgelehnt`() {
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("") }
    }

    @Test
    fun `Ungueltiges Zeichen wird abgelehnt`() {
        // '1' und '0' sowie '!' gehoeren nicht zum Alphabet
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("mzxw1") }
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("mzxw!") }
    }

    @Test
    fun `Bit-Rest muss Null sein`() {
        // "mzxw5" hat ein gesetztes Restbit (25 Bit, letztes Bit = 1) -> ungueltig
        assertThrows(IllegalArgumentException::class.java) { Base32.decode("mzxw5") }
        // "aaaa" = 20 Bit, Restbits alle 0 -> gueltig, 2 Byte
        assertEquals(2, Base32.decode("aaaa").size)
        // "mzxw6" ist der RFC-4648-Vektor fuer "foo" mit korrekten Restbits
        assertArrayEquals("foo".toByteArray(), Base32.decode("mzxw6"))
    }

    private fun assertTrue(condition: Boolean) = org.junit.Assert.assertTrue(condition)
}