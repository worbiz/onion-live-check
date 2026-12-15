package app.onionlive.checker.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Host- und Schema-Policy des Tor-HTTP-Clients.
 *
 * Diese Regeln schuetzen den Update-Pfad: Auch nach Weiterleitungen darf nur
 * ein bekannter Host angesprochen werden, und niemals Klartext-HTTP.
 */
class TorHttpClientHostPolicyTest {

    private val client = TorHttpClient()
    private val github = setOf("github.com")

    @Test
    fun `HTTPS mit Host ist erlaubt`() {
        val uri = client.validate("https://github.com/worbiz/onion-live-check")

        assertEquals("https", uri.scheme)
        assertEquals("github.com", uri.host)
    }

    @Test
    fun `Klartext-HTTP wird abgelehnt`() {
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("http://github.com/")
        }
    }

    @Test
    fun `Andere Schemata werden abgelehnt`() {
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("file:///etc/passwd")
        }
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("ftp://github.com/")
        }
    }

    @Test
    fun `URL ohne Host wird abgelehnt`() {
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("https:///pfad")
        }
    }

    @Test
    fun `Zugangsdaten in der URL werden abgelehnt`() {
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("https://nutzer:geheim@github.com/")
        }
    }

    @Test
    fun `Fragment wird entfernt statt gesendet`() {
        val uri = client.validate("https://github.com/pfad?x=1#abschnitt")

        assertNull(uri.fragment)
        assertEquals("/pfad", uri.path)
        assertEquals("x=1", uri.query)
    }

    @Test
    fun `Erlaubter Host wird akzeptiert`() {
        val uri = client.validate("https://github.com/releases", github)

        assertEquals("github.com", uri.host)
    }

    @Test
    fun `Unterdomain des erlaubten Hosts wird akzeptiert`() {
        val uri = client.validate("https://objects.github.com/datei", github)

        assertEquals("objects.github.com", uri.host)
    }

    @Test
    fun `Grossschreibung im Host aendert nichts`() {
        val uri = client.validate("https://GitHub.COM/releases", github)

        assertEquals("GitHub.COM", uri.host)
    }

    @Test
    fun `Aehnlicher Host wird abgelehnt`() {
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("https://evilgithub.com/", github)
        }
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("https://github.com.evil.example/", github)
        }
        assertThrows(TorHttpClient.HttpException::class.java) {
            client.validate("https://github.com@evil.example/", github)
        }
    }

    @Test
    fun `Ohne Allowlist ist jeder HTTPS-Host erlaubt`() {
        val uri = client.validate("https://example.org/")

        assertTrue(uri.host == "example.org")
    }

    @Test
    fun `Pfad und Query bleiben erhalten`() {
        val uri = client.validate("https://dist.torproject.org/tor-0.4.9.5.tar.gz?x=1")

        assertEquals("/tor-0.4.9.5.tar.gz", uri.path)
        assertEquals("x=1", uri.query)
    }
}
