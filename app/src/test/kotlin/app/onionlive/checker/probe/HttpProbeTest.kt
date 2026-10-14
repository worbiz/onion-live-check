package app.onionlive.checker.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests der HTTP-Teilstuecke, die ohne Netzwerk pruefbar sind:
 * Header-Parsing, Titel-Extraktion, Redirect-Regeln und Laengenbegrenzung.
 *
 * Die End-to-End-Variante laeuft ueber [MockSocks5Server], das auf der
 * aufgebauten Verbindung selbst HTTP antwortet.
 */
class HttpProbeTest {

    // --- Titel -----------------------------------------------------------------

    @Test
    fun `Liest den Seitentitel`() {
        assertEquals(
            "DuckDuckGo",
            HttpProbe.extractTitle("<html><head><title>DuckDuckGo</title></head><body>x</body></html>"),
        )
    }

    @Test
    fun `Titel ueber mehrere Zeilen und mit Attributen`() {
        assertEquals(
            "Mein Dienst",
            HttpProbe.extractTitle("<TITLE lang=\"de\">Mein\n  Dienst</TITLE>"),
        )
    }

    @Test
    fun `Entfernt HTML aus dem Titel`() {
        assertEquals(
            "Wichtiger Hinweis",
            HttpProbe.extractTitle("<title>Wichtiger <b>Hinweis</b></title>"),
        )
    }

    @Test
    fun `Wandelt HTML-Entities um`() {
        assertEquals("Tom & Jerry", HttpProbe.extractTitle("<title>Tom &amp; Jerry</title>"))
        assertEquals("a < b > c", HttpProbe.extractTitle("<title>a &lt; b &gt; c</title>"))
    }

    @Test
    fun `Normalisiert Leerraum im Titel auf einzelne Leerzeichen`() {
        assertEquals(
            "viel platz",
            HttpProbe.extractTitle("<title>viel \n\t  platz</title>"),
        )
    }

    @Test
    fun `Kuerzt sehr lange Titel`() {
        val lang = "x".repeat(500)
        assertEquals(120, HttpProbe.extractTitle("<title>$lang</title>")?.length)
    }

    @Test
    fun `Ohne Titel wird null zurueckgegeben`() {
        assertNull(HttpProbe.extractTitle("<html><body>kein Titel</body></html>"))
        assertNull(HttpProbe.extractTitle(""))
        assertNull(HttpProbe.extractTitle("<title></title>"))
        assertNull(HttpProbe.extractTitle("<title>   </title>"))
    }

    // --- Redirect-Regeln --------------------------------------------------------

    @Test
    fun `Nur Onion-Ziele gelten als internes Weiterleiten`() {
        assertTrue(HttpProbe.isOnionLocation("https://abc.onion/login"))
        assertTrue(HttpProbe.isOnionLocation("http://ABC.ONION"))
        assertFalse(HttpProbe.isOnionLocation("https://example.com/login"))
        assertFalse(HttpProbe.isOnionLocation("https://google.com"))
        assertFalse(HttpProbe.isOnionLocation("/intern/ Seite"))
    }

    // --- Grenzen und Robustheit -------------------------------------------------

    @Test
    fun `Titel aus einem nicht-HTML-Inhalt bleibt leer`() {
        assertNull(HttpProbe.extractTitle("\u0000\u0001\u0002 bin\u00e4rdaten"))
        assertNull(HttpProbe.extractTitle("{\"json\": true}"))
    }

    @Test
    fun `Titel mit verschachtelten Tags`() {
        assertEquals(
            "a-b-c",
            HttpProbe.extractTitle("<title>a<span>-<b>b</b>-</span>c</title>"),
        )
    }
}