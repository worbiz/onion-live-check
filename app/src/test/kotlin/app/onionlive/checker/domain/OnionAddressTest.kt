package app.onionlive.checker.domain

import app.onionlive.checker.domain.OnionAddress.Companion.Reason
import app.onionlive.checker.domain.OnionAddress.Companion.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests des v3-Adressparsers.
 *
 * Die Solladressen wurden unabhaengig mit Python erzeugt
 * (base32 + SHA3-256(".onion checksum" || pubkey || 0x03)[0..1]).
 * `DuckDuckGo` ist eine echte, oeffentlich bekannte Adresse.
 */
class OnionAddressTest {

    private val duckDuckGo = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
    private val alpha = "6osly42owiltf4gujbovjg32qyarmudehhb6fxnoele3kzetvsfj7hyd.onion"
    private val beta = "q7yco2ucdtcxcyiswidsg4axwedijcjlwzwcytde54akhskowbz2dxad.onion"

    // Wird von Python erzeugt und entspricht NICHT mehr der Pruefsumme
    // Veraendert Position 10 -> betrifft den Public Key, die Version bleibt 3,
    // also muss die Pruefsumme scheitern.
    private val korrupt = "6osly42owiatf4gujbovjg32qyarmudehhb6fxnoele3kzetvsfj7hyd.onion"

    @Test
    fun `Erkennt eine echte oeffentliche Adresse`() {
        val result = OnionAddress.parse(duckDuckGo)
        assertTrue("DuckDuckGo muss gueltig sein", result is Result.Valid)

        val address = (result as Result.Valid).address
        assertEquals(duckDuckGo, address.host)
        assertEquals(3, address.version)
        assertEquals(32, address.publicKey.size)
        assertEquals(2, address.checksum.size)
    }

    @Test
    fun `Leitet den Fingerabdruck korrekt ab`() {
        val address = (OnionAddress.parse(duckDuckGo) as Result.Valid).address
        assertEquals(64, address.fingerprint.length)
        assertTrue(address.fingerprint.startsWith("1d04a1d04a338c6e6ae970bf"))
        assertTrue(address.fingerprint.endsWith("673f4ec034ad"))
        // 32 Byte = 256 Bit -> 52 Base32-Zeichen (nicht 56: die Gesamtlage
        // von 56 enthaelt zusaetzlich Pruefsumme und Version)
        assertEquals(52, address.publicKeyBase32.length)
    }

    @Test
    fun `Erkennt synthetische Testadressen`() {
        listOf(alpha, beta).forEach {
            assertTrue("$it muss gueltig sein", OnionAddress.isValid(it))
        }
    }

    @Test
    fun `Tippfehler werden ueber die Pruefsumme erkannt`() {
        // Ein einziges veraendertes Zeichen aendert die Pruefsumme
        val result = OnionAddress.parse(korrupt)
        assertEquals(Result.Invalid(Reason.PRUEFSUMME_FALSCH), result)
    }

    @Test
    fun `Vertauschte Zeichen werden erkannt`() {
        val swapped = "6osly42owiltf4gujbovjg32qyarmudehhb6fxnoele3kzetvsfj7hdy.onion"
        assertFalse("Vertauschte Zeichen muessen auffallen", OnionAddress.isValid(swapped))
    }

    @Test
    fun `Veraenderung der Versionsbyte wird erkannt`() {
        // Letztes Zeichen aendern -> betrifft das Versionsbyte
        val body = alpha.removeSuffix(".onion")
        val falscheVersion = body.dropLast(1) + (if (body.last() == 'a') 'b' else 'a') + ".onion"
        assertEquals(Result.Invalid(Reason.VERSION_UNBEKANNT), OnionAddress.parse(falscheVersion))
    }

    @Test
    fun `Akzeptiert gaengige Eingaben des Nutzers`() {
        val varianten = listOf(
            duckDuckGo,
            "  $duckDuckGo  ",
            "https://$duckDuckGo",
            "http://$duckDuckGo",
            "https://$duckDuckGo/",
            "https://$duckDuckGo/some/path",
            "https://$duckDuckGo/search?q=test",
            "https://www.$duckDuckGo",
            "https://$duckDuckGo:443",
            "https://$duckDuckGo#anchor",
            duckDuckGo.uppercase(),
        )
        varianten.forEach { eingabe ->
            assertTrue("Muss akzeptiert werden: '$eingabe'", OnionAddress.isValid(eingabe))
        }
    }

    @Test
    fun `Normalisierung liefert die kanonische Form`() {
        val bereinigt = OnionAddress.normalizeInput("  HTTPS://WWW.DuckDuckGogg42XjOc72X3sjasowoarfbgcmvfimaftt6tWagsWzczad.Onion:443/path  ")
        assertEquals(duckDuckGo, bereinigt)
    }

    @Test
    fun `Lehnt falsche Laenge ab`() {
        assertEquals(Result.Invalid(Reason.LAENGE_FALSCH), OnionAddress.parse("abc.onion"))
        assertEquals(Result.Invalid(Reason.LAENGE_FALSCH), OnionAddress.parse("a".repeat(55) + ".onion"))
        assertEquals(Result.Invalid(Reason.LAENGE_FALSCH), OnionAddress.parse("a".repeat(57) + ".onion"))
    }

    @Test
    fun `Lehnt Nicht-Onion-Eingaben ab`() {
        assertEquals(Result.Invalid(Reason.KEIN_ONION), OnionAddress.parse("example.com"))
        assertEquals(Result.Invalid(Reason.KEIN_ONION), OnionAddress.parse("https://example.com/onion"))
        assertEquals(Result.Invalid(Reason.KEIN_ONION), OnionAddress.parse(duckDuckGo.removeSuffix(".onion")))
    }

    @Test
    fun `Lehnt leere Eingabe ab`() {
        assertEquals(Result.Invalid(Reason.LEER), OnionAddress.parse(""))
        assertEquals(Result.Invalid(Reason.LEER), OnionAddress.parse("    "))
        assertEquals(Result.Invalid(Reason.LEER), OnionAddress.parse("https://"))
    }

    @Test
    fun `Lehnt ungueltige Zeichen ab`() {
        // '1' und '0' sind nicht im base32-Alphabet
        val mitEins = duckDuckGo.replaceFirst('x', '1')
        assertEquals(Result.Invalid(Reason.ZEICHEN_UNGUELTIG), OnionAddress.parse(mitEins))
    }

    @Test
    fun `Lehnt alte v2-Adressen ab`() {
        // v2-Adressen sind 16 Zeichen lang - hier als falsche Laenge
        val v2 = "onionaddress.onion"
        assertFalse(OnionAddress.isValid(v2))
    }

    @Test
    fun `Gleiche Adresse ist gleich, verschiedene nicht`() {
        val a = (OnionAddress.parse(alpha) as Result.Valid).address
        val b = (OnionAddress.parse(alpha) as Result.Valid).address
        val c = (OnionAddress.parse(beta) as Result.Valid).address

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
    }

    @Test
    fun `Pruefsumme ist reproduzierbar`() {
        val address = (OnionAddress.parse(duckDuckGo) as Result.Valid).address
        val berechnet = OnionAddress.checksumFor(address.publicKey, 3)
        assertEquals(address.checksum.toList(), berechnet.toList())
    }
}