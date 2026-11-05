package app.onionlive.checker.probe

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Minimaler SOCKS5-Client (RFC 1928), der ausschliesslich `CONNECT` mit
 * **Hostnamen** (ATYP = 0x03) kann.
 *
 * Das ist entscheidend fuer die Privatsphaere: der Hostname wird als Zeichen-
 * kette an Tor uebergeben und **nie lokal aufgeloest**. Damit kann die gepruefte
 * Onion-Adresse weder ueber DNS noch ueber einen anderen Resolver nach aussen
 * dringen.
 *
 * Zusaetzlich gilt: Der Proxy muss auf Loopback liegen. Ein Fehlkonfigurations-
 * oder Manipulationsversuch, den Proxy auf einen entfernten Host zu setzen,
 * wird abgelehnt (Schutzziel S8 aus THREAT_MODEL.md).
 */
class Socks5Client(
    private val connectTimeoutMs: Long = 10_000,
    private val readTimeoutMs: Long = 60_000,
) {

    /**
     * Wird geworfen, wenn Tor eine konkrete Ablehnung zurueckgibt.
     *
     * Der Reply-Code ist fuer die Fehlertaxonomie entscheidend: `0x01` und
     * `0x04` fuehren zu unterschiedlichen Status. Eine reine IOException
     * wuerde diese Information verlieren.
     */
    class SocksFailure(val reply: Reply, message: String) : IOException(message)

    /** SOCKS5-Antwortcodes. */
    enum class Reply(val code: Int) {
        SUCCEEDED(0x00),
        GENERAL_FAILURE(0x01),
        NOT_ALLOWED(0x02),
        NETWORK_UNREACHABLE(0x03),
        HOST_UNREACHABLE(0x04),
        CONNECTION_REFUSED(0x05),
        TTL_EXPIRED(0x06),
        COMMAND_NOT_SUPPORTED(0x07),
        ADDRESS_TYPE_NOT_SUPPORTED(0x08),
        UNKNOWN(-1),
        ;

        companion object {
            fun of(code: Int): Reply = entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }

    sealed interface Result {
        /** Verbindung steht. [boundHost]/[boundPort] ist die Zieladresse laut Proxy. */
        data class Connected(val boundHost: String, val boundPort: Int, val elapsedMs: Long) : Result

        /** Verbindung fehlgeschlagen. */
        data class Failed(val reply: Reply, val elapsedMs: Long, val detail: String? = null) : Result

        /** Verbindung kam gar nicht zustande (Timeout, IO, Proxy nicht erreichbar). */
        data class NoConnection(val elapsedMs: Long, val detail: String) : Result
    }

    /**
     * Baut eine Verbindung ueber den Proxy auf und gibt den **offenen** Socket
     * zurueck. Der Aufrufer uebernimmt das Schliessen.
     *
     * Wird von [HttpProbe] genutzt, um TLS und HTTP auf derselben Verbindung
     * aufzubauen - genau so, wie es im echten Betrieb ablaeuft.
     *
     * @param proxyPort Port des lokalen Tor-SOCKS-Servers
     * @param host      Zielhostname, **ohne** Aufloesung
     * @param port      Zielport
     * @param username/password optional: erzwingt einen eigenen Circuit
     *        (`IsolateSOCKSAuth` in der torrc)
     * @throws IOException bei jedem Fehler - der Aufrufer entscheidet ueber die Klassifikation
     */
    fun openConnection(
        proxyPort: Int,
        host: String,
        port: Int,
        username: String? = null,
        password: String? = null,
    ): Socket {
        require(proxyPort in 1..65535) { "Ungueltiger Proxy-Port: $proxyPort" }
        require(host.isNotBlank()) { "Leerer Zielhost" }

        val socket = Socket()
        try {
            // Verbindung ausschliesslich zu Loopback
            socket.connect(InetSocketAddress(LOOPBACK, proxyPort), connectTimeoutMs.toInt())
            socket.soTimeout = readTimeoutMs.toInt()
            socket.tcpNoDelay = true
            socket.keepAlive = false

            val out = socket.getOutputStream()
            val input = socket.getInputStream()

            val authFailure = negotiateAuth(out, input, username, password)
            if (authFailure != null) throw SocksFailure(authFailure, "SOCKS-Authentifizierung abgelehnt")

            val reply = sendConnect(out, input, host, port)
            if (reply != Reply.SUCCEEDED) throw SocksFailure(reply, "SOCKS-Verbindung abgelehnt: $reply")
            return socket
        } catch (t: Throwable) {
            runCatching { socket.close() }
            throw t
        }
    }

    /**
     * Baut eine Verbindung ueber den Proxy auf und prueft nur die Erreichbarkeit.
     * Der Socket wird anschliessend sofort wieder geschlossen.
     */
    fun connect(
        proxyPort: Int,
        host: String,
        port: Int,
        username: String? = null,
        password: String? = null,
    ): Result {
        val started = System.nanoTime()
        var socket: Socket? = null

        return try {
            socket = openConnection(proxyPort, host, port, username, password)
            val bound = readBoundAddress(socket.getInputStream())
            Result.Connected(bound, port, elapsedMs(started))
        } catch (e: SocksFailure) {
            // Tor hat die Verbindung abgelehnt - der Reply-Code wird weitergegeben
            Result.Failed(e.reply, elapsedMs(started))
        } catch (e: IOException) {
            // Der Fehlertext enthaelt keine sensiblen Daten (nur Exception-Typen)
            Result.NoConnection(elapsedMs(started), e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { socket?.close() }
        }
    }

    /** @return null bei Erfolg, sonst den Ablehnungsgrund. */
    private fun negotiateAuth(
        out: OutputStream,
        input: InputStream,
        username: String?,
        password: String?,
    ): Reply? {
        val methods = if (username != null && password != null) {
            byteArrayOf(METHOD_NO_AUTH.toByte(), METHOD_USERNAME_PASSWORD.toByte())
        } else {
            byteArrayOf(METHOD_NO_AUTH.toByte())
        }

        // VER | NMETHODS | METHODS...   (RFC 1928 Abschnitt 3)
        out.write(byteArrayOf(VERSION.toByte(), methods.size.toByte()) + methods)
        out.flush()

        val version = input.readOrThrow()
        if (version != VERSION) throw IOException("Kein SOCKS5 (Version 0x%02X)".format(version))

        return when (val method = input.readOrThrow()) {
            METHOD_NO_AUTH -> null
            METHOD_USERNAME_PASSWORD -> {
                val u = username?.toByteArray() ?: ByteArray(0)
                val p = password?.toByteArray() ?: ByteArray(0)
                val request = ByteArray(3 + u.size + p.size)
                request[0] = METHOD_USERNAME_PASSWORD_VERSION.toByte()
                request[1] = u.size.toByte()
                u.copyInto(request, 2)
                request[2 + u.size] = p.size.toByte()
                p.copyInto(request, 3 + u.size)

                out.write(request)
                out.flush()

                // Antwort: VER | STATUS
                input.readOrThrow()                   // Version
                if (input.readOrThrow() != 0x00) Reply.NOT_ALLOWED else null
            }

            else -> Reply.NOT_ALLOWED
        }
    }

    private fun sendConnect(
        out: OutputStream,
        input: InputStream,
        host: String,
        port: Int,
    ): Reply {
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        require(hostBytes.size in 1..255) { "Hostname zu lang fuer SOCKS5" }

        // Layout: VER | CMD | RSV | ATYP | LEN | HOST(n) | PORT(2)  -> 7 + n Byte
        val request = ByteArray(7 + hostBytes.size)
        request[0] = VERSION.toByte()
        request[1] = COMMAND_CONNECT.toByte()
        request[2] = 0x00                                   // RSV
        request[3] = ADDRESS_TYPE_DOMAIN.toByte()           // Hostname, keine IP
        request[4] = hostBytes.size.toByte()
        hostBytes.copyInto(request, 5)
        request[5 + hostBytes.size] = ((port shr 8) and 0xFF).toByte()
        request[6 + hostBytes.size] = (port and 0xFF).toByte()

        out.write(request)
        out.flush()

        val version = input.readOrThrow()
        if (version != VERSION) throw IOException("Ungueltige SOCKS-Antwortversion 0x%02X".format(version))

        val reply = Reply.of(input.readOrThrow())
        input.readOrThrow()                                     // RSV

        // BND.ADDR + BND.PORT lesen und verwerfen, aber nur bei Erfolg:
        // Tor sendet sie auch bei Fehler, aber wir wollen keine Ausnahme,
        // falls ein Minimal-Server sie auslaesst.
        if (reply == Reply.SUCCEEDED) {
            when (val addressType = input.readOrThrow()) {
                ADDRESS_TYPE_IPV4 -> repeat(4) { input.readOrThrow() }
                ADDRESS_TYPE_IPV6 -> repeat(16) { input.readOrThrow() }
                ADDRESS_TYPE_DOMAIN -> {
                    val len = input.readOrThrow()
                    repeat(len) { input.readOrThrow() }
                }

                else -> throw IOException("Unbekannter Adresstyp 0x%02X".format(addressType))
            }
            repeat(2) { input.readOrThrow() }                   // BND.PORT
        }

        return reply
    }

    /** Liest die gebundene Adresse aus der Antwort (wird fuer die Anzeige nicht ausgewertet). */
    private fun readBoundAddress(input: InputStream): String {
        return try {
            when (val type = input.readOrThrow()) {
                ADDRESS_TYPE_IPV4 -> buildString {
                    repeat(4) { append(input.readOrThrow().toInt() and 0xFF).append('.') }
                }.dropLast(1)

                ADDRESS_TYPE_DOMAIN -> {
                    val len = input.readOrThrow() and 0xFF
                    buildString { repeat(len) { append(input.readOrThrow().toInt().toChar()) } }
                }

                ADDRESS_TYPE_IPV6 -> {
                    repeat(16) { input.readOrThrow() }
                    "::"
                }

                else -> {
                    // Unbekannter Typ: Port noch lesen, Adresse ignorieren
                    "?"
                }
            }.also { repeat(2) { input.readOrThrow() } } // BND.PORT
        } catch (_: IOException) {
            "?"
        }
    }

    private fun elapsedMs(started: Long): Long = (System.nanoTime() - started) / 1_000_000

    private fun InputStream.readOrThrow(): Int = read().also { if (it < 0) throw IOException("Verbindung vorzeitig geschlossen") }

    companion object {
        const val LOOPBACK = "127.0.0.1"

        private const val VERSION = 0x05
        private const val METHOD_NO_AUTH = 0x00
        private const val METHOD_USERNAME_PASSWORD = 0x02
        private const val METHOD_USERNAME_PASSWORD_VERSION = 0x01
        private const val COMMAND_CONNECT = 0x01

        private const val ADDRESS_TYPE_IPV4 = 0x01
        private const val ADDRESS_TYPE_DOMAIN = 0x03
        private const val ADDRESS_TYPE_IPV6 = 0x04
    }
}