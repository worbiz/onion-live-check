package app.onionlive.checker.probe

import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.RecordingTorController
import app.onionlive.checker.tor.TorConnectionState
import app.onionlive.checker.tor.TorSource
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests der Verbindung zwischen Tor-Sitzung und Prueflogik.
 */
class DefaultLiveCheckerTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

    @Test
    fun `Tor wird vor jeder Pruefung gestartet`() = runTest {
        val tor = RecordingTorController(TorConnectionState.Idle)
        tor.setState(TorConnectionState.Idle)

        val outcome = DefaultLiveChecker(tor, flowOf(AppSettings())).check(onion)

        assertEquals("Tor muss genau einmal gestartet werden", 1, tor.ensureReadyCalls)
    }

    @Test
    fun `Nicht bereites Tor fuehrt zu TOR_UNAVAILABLE, nicht zu OFFLINE`() = runTest {
        val tor = RecordingTorController(TorConnectionState.Idle)
        tor.setState(TorConnectionState.Idle)

        val outcome = DefaultLiveChecker(tor, flowOf(AppSettings())).check(onion)

        assertEquals(CheckStatus.TOR_UNAVAILABLE, outcome.status)
        assertEquals("IDLE", outcome.detail)
        assertEquals(null, outcome.address)
    }

    @Test
    fun `Fehlgeschlagenes Tor meldet den konkreten Grund`() = runTest {
        val tor = RecordingTorController(TorConnectionState.Idle)
        tor.setState(
            app.onionlive.checker.tor.TorConnectionState.Failed(
                app.onionlive.checker.tor.FailureReason.NETWORK_UNREACHABLE,
            ),
        )

        val outcome = DefaultLiveChecker(tor, flowOf(AppSettings())).check(onion)

        assertEquals(CheckStatus.TOR_UNAVAILABLE, outcome.status)
        assertEquals("NETWORK_UNREACHABLE", outcome.detail)
    }

    @Test
    fun `Bereites Tor fuehrt zur eigentlichen Pruefung`() = runTest {
        val tor = RecordingTorController(TorConnectionState.Ready)

        // Der Mock antwortet mit 0x01 -> OFFLINE (nicht vergebene Adresse)
        MockSocks5Server(replyCode = 0x01).use { server ->
            val torWithPort = object : app.onionlive.checker.tor.TorController {
                override val state = tor.state
                override val socksPort = kotlinx.coroutines.flow.MutableStateFlow(server.port)
                override val activeSource = kotlinx.coroutines.flow.MutableStateFlow<TorSource?>(TorSource.EMBEDDED)
                override suspend fun ensureReady() = true
                override fun stop() = Unit
                override fun setKeepAlive(enabled: Boolean) = Unit
            }

            val outcome = DefaultLiveChecker(
                tor = torWithPort,
                settings = flowOf(AppSettings(maxAttempts = 1)),
            ).check(onion)

            assertEquals(CheckStatus.OFFLINE, outcome.status)
            assertEquals(onion, outcome.rawInput)
        }
    }
}
