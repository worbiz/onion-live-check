package app.onionlive.checker.tor

import app.onionlive.checker.probe.Socks5Client

/** Woher die Tor-Verbindung stammt. */
enum class TorSource {
    /** Eingebettetes Tor im eigenen Prozess (Standard, datensparsamste Variante). */
    EMBEDDED,

    /** Externes Tor aus Orbot - braucht Bridges, funktioniert daher auch in zensierten Netzen. */
    ORBOT,
}

/**
 * Erkennt Orbot und dessen lokalen SOCKS-Port.
 *
 * Das eingebettete Tor enthaelt **keine** Pluggable Transports. In stark
 * zensierten Netzen kann es deshalb keine Verbindung aufbauen. Orbot bringt
 * Snowflake und obfs4 mit - als zweite Quelle schliesst sich diese Luecke.
 *
 * Erkennung passiert **ausschliesslich** ueber Loopback: Es wird nichts
 * abgefragt, nichts gestartet und nichts installiert.
 */
class OrbotSocksClient(
    private val candidatePorts: List<Int> = DEFAULT_PORTS,
    private val probeTimeoutMs: Int = 1_500,
) {

    @Volatile
    private var cachedPort: Int? = null

    /**
     * Sucht einen SOCKS5-Proxy auf Loopback.
     * @return Port oder null, wenn keiner antwortet
     */
    fun findPort(): Int? {
        cachedPort?.let { port ->
            if (isSocks5(port)) return port
            cachedPort = null
        }

        candidatePorts.forEach { port ->
            if (isSocks5(port)) {
                cachedPort = port
                return port
            }
        }
        return null
    }

    /** Antwortet auf dem Port ein SOCKS5-Server mit "keine Authentifizierung"? */
    private fun isSocks5(port: Int): Boolean = runCatching {
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(Socks5Client.LOOPBACK, port), probeTimeoutMs)
            socket.soTimeout = probeTimeoutMs
            socket.getOutputStream().apply {
                write(byteArrayOf(0x05, 0x01, 0x00))
                flush()
            }
            val input = socket.getInputStream()
            input.read() == 0x05 && input.read() == 0x00
        }
    }.getOrDefault(false)

    /** Läuft Orbot gerade? */
    fun isRunning(): Boolean = findPort() != null

    companion object {
        /** Orbot-Standard: 9050; Tor Browser fuer Android nutzt 9150. */
        val DEFAULT_PORTS = listOf(9050, 9150)

        const val ORBOT_PACKAGE = "org.torproject.android"
    }
}
