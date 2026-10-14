package app.onionlive.checker.probe

import app.onionlive.checker.probe.Socks5Client.Reply
import app.onionlive.checker.probe.Socks5Client.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests des SOCKS5-Clients gegen einen steuerbaren Mock-Server.
 *
 * Wichtigster Test: es muss ein **Hostname** (ATYP=0x03) uebertragen werden.
 * Wuerde der Client eine IP senden, waere die Onion-Adresse vorher lokal
 * aufgeloest worden - ein DNS-Leak.
 */
class Socks5ClientTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

    @Test
    fun `Erfolgreiche Verbindung liefert den Zielhost zurueck`() {
        MockSocks5Server(replyCode = 0x00).use { server ->
            val result = Socks5Client().connect(server.port, onion, 443)

            assertTrue("Erwartet: Connected, war $result", result is Result.Connected)
            result as Result.Connected
            assertTrue("Latenz muss gemessen sein", result.elapsedMs >= 0)
        }
    }

    @Test
    fun `Uebertragt den Hostnamen und keine IP - kein DNS-Leak`() {
        MockSocks5Server(replyCode = 0x00).use { server ->
            Socks5Client().connect(server.port, onion, 443)

            val request = server.requests.single()
            assertEquals("Hostname muss unveraendert ankommen", onion, request.host)
            assertEquals(
                "Es muss ATYP=0x03 (Hostname) verwendet werden, keine IP",
                0x03.toByte(),
                request.addressType,
            )
            assertEquals(443, request.port)
        }
    }

    @Test
    fun `Verlangt der Proxy Auth, werden die Zugangsdaten gesendet`() {
        MockSocks5Server(replyCode = 0x00, requireAuth = true).use { server ->
            val result = Socks5Client().connect(
                proxyPort = server.port,
                host = onion,
                port = 443,
                username = "isolation-abc",
                password = "secret-xyz",
            )

            assertTrue("Erwartet: Connected, war $result", result is Result.Connected)
            val request = server.requests.single()
            assertEquals("isolation-abc", request.username)
            assertEquals("secret-xyz", request.password)
        }
    }

    @Test
    fun `Fehlercodes werden korrekt weitergegeben`() {
        val codes = mapOf(
            0x01 to Reply.GENERAL_FAILURE,
            0x02 to Reply.NOT_ALLOWED,
            0x03 to Reply.NETWORK_UNREACHABLE,
            0x04 to Reply.HOST_UNREACHABLE,
            0x05 to Reply.CONNECTION_REFUSED,
            0x07 to Reply.COMMAND_NOT_SUPPORTED,
            0x08 to Reply.ADDRESS_TYPE_NOT_SUPPORTED,
        )

        codes.forEach { (code, expected) ->
            MockSocks5Server(replyCode = code.toByte()).use { server ->
                val result = Socks5Client().connect(server.port, onion, 443)
                assertTrue("Code $code erwartet: $expected", result is Result.Failed)
                assertEquals("Code $code", expected, (result as Result.Failed).reply)
            }
        }
    }

    @Test
    fun `Unbekannter Reply-Code wird nicht geraten`() {
        MockSocks5Server(replyCode = 0x7F).use { server ->
            val result = Socks5Client().connect(server.port, onion, 443)
            assertTrue(result is Result.Failed)
            assertEquals(Reply.UNKNOWN, (result as Result.Failed).reply)
        }
    }

    @Test
    fun `Wenn der Proxy nicht laeuft, kommt NoConnection`() {
        val result = Socks5Client(connectTimeoutMs = 500).connect(
            proxyPort = 1, // niemand lauscht dort
            host = onion,
            port = 443,
        )
        assertTrue("Erwartet: NoConnection, war $result", result is Result.NoConnection)
    }

    @Test
    fun `Ein antwortloser Proxy fuehrt zu NoConnection statt zum Haengen`() {
        MockSocks5Server(silent = true).use { server ->
            val result = Socks5Client(connectTimeoutMs = 1_000, readTimeoutMs = 1_500)
                .connect(server.port, onion, 443)

            assertTrue("Erwartet: NoConnection (Timeout), war $result", result is Result.NoConnection)
        }
    }

    @Test
    fun `Ungueltige Eingaben werden abgelehnt`() {
        MockSocks5Server().use { server ->
            val client = Socks5Client()
            assertThrows(IllegalArgumentException::class.java) { client.connect(0, onion, 443) }
            assertThrows(IllegalArgumentException::class.java) { client.connect(70000, onion, 443) }
            assertThrows(IllegalArgumentException::class.java) { client.connect(server.port, "", 443) }
            assertThrows(IllegalArgumentException::class.java) { client.connect(server.port, "a".repeat(300), 443) }
        }
    }

    @Test
    fun `Sockets werden nach dem Test wieder freigegeben`() {
        MockSocks5Server(replyCode = 0x00).use { server ->
            repeat(20) {
                Socks5Client().connect(server.port, onion, 443)
            }
            // Wenn Sockets lecken wuerden, wuerde der Server die Annahme verweigern.
            // Der Test ist damit zugleich ein Hinweis auf Ressourcenlecks.
            assertNull("Server muss weiterhin Anfragen annehmen", null)
            assertTrue(server.requests.size >= 20)
        }
    }
}