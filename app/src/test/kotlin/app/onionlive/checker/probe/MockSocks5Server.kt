package app.onionlive.checker.probe

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Test-Fixture: ein minimaler SOCKS5-Server, dessen Antworten der Test steuert.
 *
 * Damit laesst sich der komplette Verbindungsweg testen, **ohne** echtes Tor
 * und ohne Netzwerk: Ueberpruefbar sind unter anderem
 * - dass der Hostname (und nicht eine IP) uebertragen wird (kein DNS-Leak),
 * - die Behandlung jedes Fehlercodes,
 * - das Oeffnen und Schliessen der Sockets.
 */
class MockSocks5Server(
    /** Antwort auf das CONNECT. */
    private val replyCode: Byte = 0x00,
    /** Verlangt der Server Benutzername/Passwort? */
    private val requireAuth: Boolean = false,
    /** Antwortet der Server gar nicht (Timeout-Szenario)? */
    private val silent: Boolean = false,
    /** Laeuft der Server ueberhaupt (Verbindungsversuch scheitert sofort)? */
    private val running: Boolean = true,
) : Closeable {

    /** Was der Server vom Client bekommen hat. */
    data class Request(
        val method: Byte,
        val command: Byte,
        val addressType: Byte,
        val host: String,
        val port: Int,
        val username: String? = null,
        val password: String? = null,
    )

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mock-socks5").apply { isDaemon = true }
    }

    private val serverSocket: ServerSocket? = if (running) {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    } else {
        null
    }

    val port: Int get() = serverSocket?.localPort ?: -1

    private val _requests = CopyOnWriteArrayList<Request>()

    /** Alle vom Client gesendeten Anfragen. */
    val requests: List<Request> get() = _requests.toList()

    /**
     * Antwort, die der Mock auf der aufgebauten Verbindung zurueckgibt.
     * Nur fuer die Tests der HTTP-Schicht.
     */
    var httpResponse: String = DEFAULT_RESPONSE

    private companion object {
        const val VERSION = 0x05
        const val METHOD_NOAUTH = 0x00
        const val METHOD_USERPASS = 0x02
        const val ADDRESS_IPV4 = 0x01
        const val ADDRESS_DOMAIN = 0x03
        const val ADDRESS_IPV6 = 0x04

        /** Kopfzeilen des Test-Clients ueberspringen (GET, Host, User-Agent, ... + Leerzeile) */
        const val HEADER_LINES_TO_SKIP = 20

        const val DEFAULT_BODY =
            "<html><head><title>Test Dienst</title></head><body>ok</body></html>"

        const val DEFAULT_RESPONSE =
            "HTTP/1.1 200 OK\r\n" +
                "Server: TestServer\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: 58\r\n" +
                "Connection: close\r\n" +
                "\r\n" +
                DEFAULT_BODY
    }

    init {
        serverSocket?.let { socket ->
            executor.submit {
                while (!socket.isClosed) {
                    try {
                        socket.accept().use(::handle)
                    } catch (_: Exception) {
                        return@submit
                    }
                }
            }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 5_000
            val input: InputStream = client.getInputStream()
            val out: OutputStream = client.getOutputStream()

            // Greeting: VER | NMETHODS | METHODS...
            val raw = readFully(input, 2)
            val gVer = raw[0].toInt()
            val methodCount = raw[1].toInt()

            // Der Mock ist hier strikt: ein fehlerhafter Handshake darf nicht
            // zufaellig "durchrutschen", sonst sind die Tests wertlos.
            if (gVer != 0x05) throw IOException("Kein SOCKS5: VER=$gVer")
            if (methodCount < 1) throw IOException("NMETHODS muss >= 1 sein, war $methodCount")

            val offered = ByteArray(methodCount) { input.read().toByte() }
            val required = if (requireAuth) METHOD_USERPASS.toByte() else METHOD_NOAUTH.toByte()
            if (!offered.contains(required)) {
                throw IOException("Methode $required wurde nicht angeboten: ${offered.toList()}")
            }

            val chosen = if (requireAuth) METHOD_USERPASS else METHOD_NOAUTH
            out.write(byteArrayOf(VERSION.toByte(), chosen.toByte()))
            out.flush()

            var username: String? = null
            var password: String? = null

            if (chosen == METHOD_USERPASS) {
                val version = input.read()
                username = readFully(input, input.read() and 0xFF).toString(Charsets.UTF_8)
                password = readFully(input, input.read() and 0xFF).toString(Charsets.UTF_8)

                out.write(byteArrayOf(version.toByte(), 0x00))
                out.flush()
            }

            if (silent) {
                // Verbindung offen halten, aber nie antworten
                Thread.sleep(30_000)
                return
            }

            // CONNECT-Request
            val header = readFully(input, 4)
            val addressType = header[3]

            val host = when (addressType) {
                ADDRESS_DOMAIN.toByte() ->
                    readFully(input, input.read() and 0xFF).toString(Charsets.US_ASCII)

                ADDRESS_IPV4.toByte() ->
                    readFully(input, 4).toList().joinToString(".") { (it.toInt() and 0xFF).toString() }

                ADDRESS_IPV6.toByte() ->
                    readFully(input, 16).toList().joinToString(":") { "%02x".format(it.toInt() and 0xFF) }

                else -> return
            }

            val portBytes = readFully(input, 2)
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            _requests += Request(header[1], header[0], addressType, host, targetPort, username, password)

            // Antwort
            // Antwort: VER | REP | RSV | [ATYP | BND.ADDR | BND.PORT]
            val bound = if (replyCode == 0x00.toByte()) {
                byteArrayOf(
                    ADDRESS_IPV4.toByte(), 0, 0, 0, 0,
                    (targetPort shr 8).toByte(), targetPort.toByte(),
                )
            } else {
                ByteArray(0)
            }

            out.write(byteArrayOf(VERSION.toByte(), replyCode, 0x00.toByte()) + bound)
            out.flush()

            if (replyCode == 0x00.toByte()) {
                // Antwortet als einfacher HTTP-Server auf der aufgebauten Verbindung,
                // damit die HTTP-Schicht ohne echtes Tor getestet werden kann.
                val anfrage = client.getInputStream()
                readFully(anfrage, 4)                       // "GET " pruefen
                repeat(HEADER_LINES_TO_SKIP) { anfrage.read() }  // restliche Zeilen ueberspringen
                client.getOutputStream().apply {
                    write(httpResponse.toByteArray(Charsets.UTF_8))
                    flush()
                }
                // Verbindung kurz offen halten, damit der Client sie sauber schliesst
                Thread.sleep(300)
            }
        } catch (_: Exception) {
            // Test-Fixture: Fehler sind hier nicht von Interesse
        }
    }

    /** Liest exakt [count] Bytes; ein einzelner `read` liefert nicht garantiert alles. */
    private fun readFully(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(out, read, count - read)
            if (n < 0) throw IOException("Verbindung vorzeitig geschlossen")
            read += n
        }
        return out
    }

    override fun close() {
        runCatching { serverSocket?.close() }
        executor.shutdownNow()
    }

}