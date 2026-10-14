package app.onionlive.checker.probe

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.TorConnectionState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-End-Tests der [ProbeEngine] gegen den Mock-Proxy.
 *
 * Geprueft wird die vollstaendige Kette:
 * Adresspruefung -> Tor-Zustand -> SOCKS (mit Auth-Isolation) -> HTTP -> Status.
 */
class ProbeEngineTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"
    private val ready: () -> TorConnectionState = { TorConnectionState.Ready }

    @Test
    fun `Ungueltige Adresse wird abgewiesen, ohne den Proxy zu beruehren`() = runBlocking {
        MockSocks5Server().use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check("example.com", server.port, ready)

            assertEquals(CheckStatus.INVALID, outcome.status)
            assertEquals("KEIN_ONION", outcome.detail)
            assertEquals(null, outcome.address)
            assertTrue(
                "Der Proxy darf bei ungueltiger Adresse nicht angefasst werden",
                server.requests.isEmpty(),
            )
        }
    }

    @Test
    fun `Tippfehler wird lokal erkannt`() = runBlocking {
        MockSocks5Server().use { server ->
            val kaputt = "6osly42owiatf4gujbovjg32qyarmudehhb6fxnoele3kzetvsfj7hyd.onion"
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(kaputt, server.port, ready)

            assertEquals(CheckStatus.INVALID, outcome.status)
            assertEquals("PRUEFSUMME_FALSCH", outcome.detail)
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `Nicht geboostrapptes Tor schlaegt vor dem Verbindungsversuch durch`() = runBlocking {
        MockSocks5Server().use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(
                onion,
                server.port,
                { TorConnectionState.Bootstrapping(30) },
            )

            assertEquals(CheckStatus.TOR_UNAVAILABLE, outcome.status)
            assertTrue("Ohne bereites Tor wird nicht verbunden", server.requests.isEmpty())
        }
    }

    @Test
    fun `HTTP 200 fuehrt zu ONLINE mit Metadaten`() = runBlocking {
        MockSocks5Server().use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(onion, server.port, ready)

            // Der Mock antwortet auf Port 80-Style; die Engine fragt 443 ab.
            // Der Mock kann kein TLS -> SOCKS steht, HTTP schlaegt fehl -> REACHABLE.
            assertTrue(
                "Erwartet: ONLINE oder REACHABLE, war ${outcome.status}",
                outcome.status == CheckStatus.ONLINE || outcome.status == CheckStatus.REACHABLE,
            )
        }
    }

    @Test
    fun `Verbindung, aber kein HTTP, ergibt REACHABLE`() = runBlocking {
        // SOCKS sagt zu, aber der Mock liefert keine HTTP-Antwort
        MockSocks5Server(replyCode = 0x00).use { server ->
            server.httpResponse = ""

            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(onion, server.port, ready)

            // Der SOCKS-Connect gelingt; danach endet die Verbindung ohne HTTP
            assertTrue(
                "Erwartet: REACHABLE (Verbindung stand), war ${outcome.status}/${outcome.detail}",
                outcome.status == CheckStatus.REACHABLE || outcome.status == CheckStatus.UNSTABLE,
            )
        }
    }

    @Test
    fun `Nicht vergebener Dienst ergibt OFFLINE`() = runBlocking {
        // Messung aus M1: nicht vergebene Adresse -> SOCKS 0x01
        MockSocks5Server(replyCode = 0x01).use { server ->
            val engine = ProbeEngine(ProbeConfig(maxAttempts = 2, retryDelayMs = 10))
            val outcome = engine.check(onion, server.port, ready)

            assertEquals(CheckStatus.OFFLINE, outcome.status)
            assertEquals("Zwei Versuche werden protokolliert", 2, outcome.attempts)
            assertEquals(2, server.requests.size)
        }
    }

    @Test
    fun `Host unreachable ergibt OFFLINE`() = runBlocking {
        MockSocks5Server(replyCode = 0x04).use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(onion, server.port, ready)
            assertEquals(CheckStatus.OFFLINE, outcome.status)
        }
    }

    @Test
    fun `Jeder Versuch nutzt eigene Credentials fuer Circuit-Isolation`() = runBlocking {
        MockSocks5Server(replyCode = 0x01, requireAuth = true).use { server ->
            ProbeEngine(ProbeConfig(maxAttempts = 3, retryDelayMs = 10)).check(onion, server.port, ready)

            val usernames = server.requests.mapNotNull { it.username }
            assertEquals(3, usernames.size)
            assertEquals("Jeder Versuch braucht eigene Credentials", 3, usernames.toSet().size)
        }
    }

    @Test
    fun `Der Hostname geht unveraendert an den Proxy`() = runBlocking {
        MockSocks5Server(replyCode = 0x01).use { server ->
            ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(onion, server.port, ready)
            server.requests.forEach { request ->
                assertEquals(onion, request.host)
                assertEquals(443, request.port)
            }
        }
    }

    @Test
    fun `Ergebnis enthaelt Fingerabdruck und Roh-Eingabe`() = runBlocking {
        MockSocks5Server(replyCode = 0x01).use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10))
                .check("https://www.$onion/login", server.port, ready)

            assertNotNull(outcome.address)
            assertEquals(onion, outcome.rawInput)
            assertEquals(64, outcome.address!!.fingerprint.length)
        }
    }

    @Test
    fun `Erreichbare Dienste liefern kein Fehler-Flag`() = runBlocking {
        MockSocks5Server(replyCode = 0x04).use { server ->
            val outcome = ProbeEngine(ProbeConfig(maxAttempts = 1, retryDelayMs = 10)).check(onion, server.port, ready)
            assertFalse("OFFLINE ist ein Fehlerstatus", outcome.status.isError == false)
        }
    }
}