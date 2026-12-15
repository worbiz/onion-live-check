package app.onionlive.checker.tor

import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.data.settings.TorSourcePreference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

@OptIn(ExperimentalCoroutinesApi::class)
class FallbackTorControllerTest {

    private val onion = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

    @Test
    fun `Eingebettetes Tor wird bevorzugt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Ready)
        val orbot = OrbotSocksClient(candidatePorts = emptyList())

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = orbot,
            settings = flowOf(AppSettings(torSource = TorSourcePreference.AUTO)),
            scope = scope,
        )

        assertTrue(controller.ensureReady())
        assertEquals(TorSource.EMBEDDED, controller.activeSource.value)
        assertTrue(embedded.ensureReadyCalls > 0)
    }

    @Test
    fun `Bei Netzwerkfehler wird auf Orbot ausgewichen`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)

        val embedded = RecordingTorController(TorConnectionState.Failed(FailureReason.NETWORK_UNREACHABLE))

        val port = startFakeSocks5()

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = listOf(port)),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.AUTO)),
            scope = scope,
        )

        assertTrue("Es muss auf Orbot ausgewichen werden", controller.ensureReady())
        assertEquals(TorSource.ORBOT, controller.activeSource.value)
        assertEquals(port, controller.socksPort.value)
    }

    @Test
    fun `Ausdrueckliche Wahl von Orbot ueberspringt das eigene Tor`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Ready)
        val port = startFakeSocks5()

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = listOf(port)),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.ORBOT)),
            scope = scope,
        )

        assertTrue(controller.ensureReady())
        assertEquals(TorSource.ORBOT, controller.activeSource.value)
        assertEquals("Das eigene Tor darf nicht gestartet werden", 0, embedded.ensureReadyCalls)
    }

    @Test
    fun `Ausdrueckliche Wahl des eingebetteten Tors nutzt kein Orbot`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Ready)
        val port = startFakeSocks5()

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = listOf(port)),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.EMBEDDED)),
            scope = scope,
        )

        assertTrue(controller.ensureReady())
        assertEquals(TorSource.EMBEDDED, controller.activeSource.value)
    }

    @Test
    fun `Ohne jede Quelle bleibt der Zustand unveraendert`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Idle)
        embedded.setState(TorConnectionState.Idle)

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = emptyList()),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.AUTO)),
            scope = scope,
        )

        assertFalse(controller.ensureReady())
        assertNull(controller.activeSource.value)
        assertEquals(0, controller.socksPort.value)
    }

    @Test
    fun `Fehlgeschlagenes eingebettetes Tor meldet den echten Fehlerzustand`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Failed(FailureReason.BOOTSTRAP_TIMEOUT))

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = emptyList()),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.EMBEDDED)),
            scope = scope,
        )

        assertFalse(controller.ensureReady())
        assertEquals(
            TorConnectionState.Failed(FailureReason.BOOTSTRAP_TIMEOUT),
            controller.state.value,
        )
        assertNull(controller.activeSource.value)
    }

    @Test
    fun `Bootstrap-Fortschritt wird schon waehrend des Starts gespiegelt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Bootstrapping(42))
        val gate = CompletableDeferred<Unit>()
        embedded.ensureGate = gate

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = emptyList()),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.AUTO)),
            scope = scope,
        )

        val job = launch { controller.ensureReady() }
        runCurrent()

        assertEquals(
            "Waehrend des Bootstraps muss der Fortschritt sichtbar sein, nicht Idle",
            TorConnectionState.Bootstrapping(42),
            controller.state.value,
        )

        embedded.setState(TorConnectionState.Ready)
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(job.isCompleted)
        assertEquals(TorSource.EMBEDDED, controller.activeSource.value)
        assertEquals(TorConnectionState.Ready, controller.state.value)
    }

    @Test
    fun `Aktive Quelle wird nach aufs Stoppen zurueckgesetzt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Ready)

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = emptyList()),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.EMBEDDED)),
            scope = scope,
        )

        controller.ensureReady()
        assertEquals(TorSource.EMBEDDED, controller.activeSource.value)

        controller.stop()
        assertNull(controller.activeSource.value)
        assertTrue(embedded.stopCalls > 0)
    }

    @Test
    fun `Eine bereite Quelle wird nicht erneut gewechselt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val embedded = RecordingTorController(TorConnectionState.Ready)

        val controller = FallbackTorController(
            embedded = embedded,
            orbot = OrbotSocksClient(candidatePorts = emptyList()),
            settings = flowOf(AppSettings(torSource = TorSourcePreference.AUTO)),
            scope = scope,
        )

        controller.ensureReady()
        val aufrufeNachErstem = embedded.ensureReadyCalls
        controller.ensureReady()

        assertEquals(
            "Eine laufende Sitzung darf nicht neu gestartet werden",
            aufrufeNachErstem,
            embedded.ensureReadyCalls,
        )
    }

    /** Startet einen echten SOCKS5-Handshake-Server auf einem freien Port. */
    private fun startFakeSocks5(): Int {
        val server = ServerSocket(0)
        Thread {
            runCatching {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    input.read()
                    val methodCount = input.read()
                    repeat(methodCount) { input.read() }
                    socket.getOutputStream().apply {
                        write(byteArrayOf(0x05, 0x00))
                        flush()
                    }
                    // CONNECT-Request lesen und ablehnen
                    val header = ByteArray(4)
                    input.read(header)
                    val port = input.read() and 0xFF
                    repeat(port) { input.read() }
                    val hostLen = input.read() and 0xFF
                    repeat(hostLen) { input.read() }
                    input.read()
                    input.read()
                    socket.getOutputStream().apply {
                        write(byteArrayOf(0x05, 0x01, 0x00))
                        flush()
                    }
                }
            }
        }.apply { isDaemon = true }.start()

        // Port merken, damit der Server nicht früh beendet wird
        fakeSocksPorts += server
        return server.localPort
    }

    private val fakeSocksPorts = mutableListOf<ServerSocket>()
}

/**
 * Tests der Orbot-Erkennung.
 *
 * Wichtig: Es wird **nur** auf Loopback geprueft, nichts gestartet und nichts
 * installiert.
 */
class OrbotSocksClientTest {

    @Test
    fun `Ohne laufenden Proxy wird kein Port gemeldet`() {
        val client = OrbotSocksClient(candidatePorts = listOf(1, 2, 3))
        assertNull(client.findPort())
        assertFalse(client.isRunning())
    }

    @Test
    fun `Ein SOCKS5-Server wird erkannt`() {
        val server = java.net.ServerSocket(0)
        Thread {
            runCatching {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    input.read()
                    val count = input.read()
                    repeat(count) { input.read() }
                    socket.getOutputStream().apply {
                        write(byteArrayOf(0x05, 0x00))
                        flush()
                    }
                }
            }
        }.apply { isDaemon = true }.start()

        val client = OrbotSocksClient(candidatePorts = listOf(server.localPort))
        try {
            assertEquals(server.localPort, client.findPort())
        } finally {
            server.close()
        }
    }

    @Test
    fun `Ein beliebiger TCP-Dienst gilt nicht als SOCKS5`() {
        val server = java.net.ServerSocket(0)
        Thread {
            runCatching {
                server.accept().use { socket ->
                    // Antwortet mit Unsinn statt SOCKS5
                    socket.getOutputStream().apply {
                        write(byteArrayOf(0x48, 0x54, 0x54, 0x50))
                        flush()
                    }
                }
            }
        }.apply { isDaemon = true }.start()

        val client = OrbotSocksClient(candidatePorts = listOf(server.localPort))
        try {
            assertNull("Ein Webserver ist kein SOCKS-Proxy", client.findPort())
        } finally {
            server.close()
        }
    }
}
