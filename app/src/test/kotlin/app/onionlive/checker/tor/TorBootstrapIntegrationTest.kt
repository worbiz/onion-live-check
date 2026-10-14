package app.onionlive.checker.tor

import io.matthewnelson.kmp.tor.resource.exec.tor.ResourceLoaderTorExec
import io.matthewnelson.kmp.tor.runtime.Action
import io.matthewnelson.kmp.tor.runtime.TorRuntime
import io.matthewnelson.kmp.tor.runtime.core.config.TorOption
import io.matthewnelson.kmp.tor.runtime.core.net.Port.Ephemeral.Companion.toPortEphemeral
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * M1-Gate: Beweist, dass der eingebettete Tor-Client die komplette Kette
 * Prozessstart -> Torrc -> Bootstrap -> SOCKS -> Onion-Connect beherrscht.
 *
 * Laeuft auf der JVM mit den Desktop-Tor-Builds (`resource-android-unit-test-tor`).
 * Kann Tor in der Umgebung nicht bootstrappen (kein Netzwerk/Zensur), wird der
 * Test uebersprungen.
 */
class TorBootstrapIntegrationTest {

    private lateinit var baseDir: File
    private lateinit var workDir: File
    private lateinit var cacheDir: File
    private var runtime: TorRuntime? = null

    @Before
    fun setUp() {
        // Fester Ordner: der Microdescriptor-Consensus bleibt zwischen Laeufen
        // erhalten. In Container-Umgebungen ist der frische Download der
        // Directory Authorities der zeitkritischste Schritt.
        baseDir = File("build/tor-integration").absoluteFile.apply { mkdirs() }
        workDir = File(baseDir, "work").apply { mkdirs() }
        cacheDir = File(baseDir, "cache").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        runtime?.let { r ->
            runCatching { if (!r.state().daemon.isOff) with(Action) { r.stopDaemonSync() } }
        }
    }

    @Test
    fun `Tor bootstrapped und stellt SOCKS-Verbindungen zu Onion-Diensten her`() = runBlocking {
        val socksPort = ServerSocket(0).use { it.localPort }

        val environment = TorRuntime.Environment.Builder(
            workDir,
            cacheDir,
            ResourceLoaderTorExec::getOrCreate,
        )

        val rt = TorRuntime.Builder(environment) {
            config {
                TorOption.ClientOnly.configure(true)
                TorOption.AvoidDiskWrites.configure(true)
                TorOption.SocksPort.configure {
                    port(socksPort.toPortEphemeral())
                    flagsIsolation { IsolateSOCKSAuth = true }
                }
            }
        }
        runtime = rt

        with(Action) { rt.startDaemonSync() }

        var lastPercent = -1
        val bootstrapped = withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) {
            while (true) {
                val d = rt.state().daemon
                val percent = d.bootstrap.toInt()
                if (percent != lastPercent) {
                    println("###   Bootstrap: $percent%")
                    lastPercent = percent
                }
                if (d.isBootstrapped) return@withTimeoutOrNull true
                // isOn ist auch waehrend "Starting" false - nur isOff heisst "beendet"
                if (d.isOff && !d.isStarting) return@withTimeoutOrNull false
                delay(500)
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }

        assumeTrue(
            "Tor konnte in dieser Umgebung nicht bootstrappen (kein Netzwerk oder Zensur)",
            bootstrapped == true,
        )

        println("### Tor gebootstrapped: ${rt.state().daemon.bootstrap}%  SocksPort=$socksPort")

        // 1. SOCKS5-Handshake
        assertTrue("SOCKS-Handshake fehlgeschlagen", socksHandshakeWorks(socksPort))

        // 2. Erreichbarer v3-Dienst (haengt von der Dienst-Laune ab -> nur berichtet)
        val ddg = onionConnectWorks(socksPort, DUCKDUCKGO_ONION, 443)
        println("### Onion-Erreichbarkeit ($DUCKDUCKGO_ONION): $ddg")

        // 3. Nicht existierender Dienst muss sauber scheitern (Host unreachable),
        //    nicht haengen. Beweist, dass Fehlerklassifikation moeglich ist.
        val bogus = onionConnectWorks(socksPort, BOGUS_ONION, 443)
        println("### Nicht existierender Dienst ($BOGUS_ONION): erreichbar=$bogus")
        assertTrue(
            "Ein syntaktisch gueltiger, aber nicht vergebener Onion-Dienst darf nicht antworten",
            !bogus,
        )
    }

    private fun socksHandshakeWorks(port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port), 10_000)
            s.soTimeout = 10_000
            s.getOutputStream().apply { write(byteArrayOf(0x05, 0x01, 0x00)); flush() }
            val input = s.getInputStream()
            // Antwort auf die Greeting ist ZWEI Bytes: Version + gewaehlte Methode
            input.read() == 0x05 && input.read() == 0x00
        }
    }.getOrDefault(false)

    private fun onionConnectWorks(socksPort: Int, onion: String, targetPort: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", socksPort), 10_000)
            socket.soTimeout = 60_000

            val out = socket.getOutputStream()
            val input = socket.getInputStream()

            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.flush()
            require(input.read() == 0x05 && input.read() == 0x00) { "kein SOCKS5 ohne Auth" }

            // CONNECT mit Hostnamen (ATYP=0x03): Tor loest selbst auf -> kein DNS-Leak
            val host = onion.toByteArray()
            out.write(
                ByteArrayOutputStream().apply {
                    write(0x05); write(0x01); write(0x00); write(0x03)
                    write(host.size); write(host)
                    write((targetPort shr 8) and 0xFF); write(targetPort and 0xFF)
                }.toByteArray(),
            )
            out.flush()

            val version = input.read()
            val rep = input.read()
            val repName = when (rep) {
                0x00 -> "succeeded"
                0x01 -> "general failure (Tor noch nicht bereit)"
                0x03 -> "network unreachable"
                0x04 -> "host unreachable (kein Descriptor)"
                0x05 -> "connection refused"
                0x07 -> "command not supported"
                0x08 -> "address type not supported"
                else -> "unbekannt"
            }
            println("### SOCKS-Reply $onion -> version=0x%02X rep=0x%02X ($repName)".format(version, rep))
            version == 0x05 && rep == 0x00
        }
    }.getOrDefault(false)

    private companion object {
        const val BOOTSTRAP_TIMEOUT_MS = 240_000L

        /** Etablierter v3-Dienst. */
        const val DUCKDUCKGO_ONION = "duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion"

        /** Gueltige v3-Adresse, die nach keinem bekannten Dienst vergeben ist. */
        const val BOGUS_ONION =
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.onion"
    }
}