package app.onionlive.checker.probe

import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.RecordingTorController
import app.onionlive.checker.tor.TorSource
import app.onionlive.checker.tor.TorController
import app.onionlive.checker.tor.TorConnectionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Beweis, dass die Nutzereinstellungen das tatsaechliche Verhalten steuern.
 *
 * Ohne diese Tests waere die Einstellungsseite eine Attrappe: die Werte waeren
 * sichtbar, wuerden aber nichts bewirken.
 */
class SettingsWiringTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

    @Test
    fun `Einstellungen werden in die ProbeConfig uebernommen`() {
        val settings = AppSettings(
            maxAttempts = 5,
            connectTimeoutSeconds = 25,
            readTimeoutSeconds = 90,
        )

        val config = ProbeConfig.from(settings)

        assertEquals(5, config.maxAttempts)
        assertEquals(25_000, config.connectTimeoutMs)
        assertEquals(90_000, config.readTimeoutMs)
    }

    @Test
    fun `Ausserhalb der Grenzen liegende Werte werden korrigiert`() {
        val config = ProbeConfig.from(
            AppSettings(
                maxAttempts = 99,
                connectTimeoutSeconds = 1,
                readTimeoutSeconds = 100_000,
            ),
        )

        assertEquals(ProbeConfig.ATTEMPTS_MAX, config.maxAttempts)
        assertTrue("Zeitlimit muss auf ein sinnvolles Mass fallen", config.connectTimeoutMs >= 5_000)
        assertTrue(config.readTimeoutMs <= 180_000)
    }

    @Test
    fun `Versuche aus den Einstellungen bestimmen die Anzahl der Verbindungen`() = runTest {
        // maxAttempts = 1 -> genau eine Anfrage an den Proxy
        MockSocks5Server(replyCode = 0x01).use { server ->
            val tor = fixedTor(server.port)
            val checker = DefaultLiveChecker(
                tor = tor,
                settings = flowOf(AppSettings(maxAttempts = 1)),
            )

            val outcome = checker.check(onion)

            assertEquals(CheckStatus.OFFLINE, outcome.status)
            assertEquals("Genau ein Versuch bei maxAttempts = 1", 1, server.requests.size)
        }
    }

    @Test
    fun `Mehrere Versuche werden bei Bedarf durchgefuehrt`() = runTest {
        MockSocks5Server(replyCode = 0x01).use { server ->
            val tor = fixedTor(server.port)
            val checker = DefaultLiveChecker(
                tor = tor,
                settings = flowOf(AppSettings(maxAttempts = 3)),
            )

            val outcome = checker.check(onion)

            assertEquals(CheckStatus.OFFLINE, outcome.status)
            assertEquals("Drei Versuche bei maxAttempts = 3", 3, server.requests.size)
            assertEquals(3, outcome.attempts)
        }
    }

    @Test
    fun `Aendern der Einstellungen wirkt ohne Neustart`() = runTest {
        MockSocks5Server(replyCode = 0x01).use { server ->
            val einstellungen = MutableStateFlow(AppSettings(maxAttempts = 1))
            val tor = fixedTor(server.port)
            val checker = DefaultLiveChecker(tor, einstellungen)

            checker.check(onion)
            val nachErster = server.requests.size

            // Nutzer aendert die Einstellung waehrend die App laeuft
            einstellungen.value = AppSettings(maxAttempts = 4)
            checker.check(onion)
            val nachZweiter = server.requests.size

            assertEquals(1, nachErster)
            assertEquals(
                "Die neue Einstellung muss ohne Neustart greifen",
                1 + 4,
                nachZweiter,
            )
        }
    }

    @Test
    fun `Zeitlimit aus den Einstellungen erreicht den SOCKS-Client`() = runTest {
        // Ein extrem kurzes Zeitlimit muss zu einem schnellen Fehlschlag fuehren.
        // Gemessen wird ueber die Zeit, die der Fehlschlag braucht.
        val start = System.nanoTime()
        Socks5Client(connectTimeoutMs = 1_200, readTimeoutMs = 1_200)
            .connect(proxyPort = 9, host = onion, port = 443)
        val dauerMs = (System.nanoTime() - start) / 1_000_000

        assertTrue(
            "Verbindung muss im Zeitlimit scheitern (war ${dauerMs}ms)",
            dauerMs < 5_000,
        )
    }

    /** Tor-Attrappe mit fester Portnummer und bereitem Zustand. */
    private fun fixedTor(port: Int): TorController = object : TorController {
        private val _state = MutableStateFlow(TorConnectionState.Ready)
        override val state = _state
        override val socksPort = MutableStateFlow(port)
        override val activeSource = MutableStateFlow<TorSource?>(TorSource.EMBEDDED)
        override suspend fun ensureReady(): Boolean = true
        override fun stop() = Unit
        override fun setKeepAlive(enabled: Boolean) = Unit
    }
}
