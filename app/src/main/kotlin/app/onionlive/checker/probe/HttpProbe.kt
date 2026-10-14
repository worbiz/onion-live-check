package app.onionlive.checker.probe

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * HTTP- und TLS-Pruefung auf einer bereits ueber Tor aufgebauten Verbindung.
 *
 * Der HTTP-Anfrage wird bewusst **selbst** geschrieben statt ueber
 * `HttpURLConnection`: nur so bleibt `usesCleartextTraffic=false` scharf und
 * die App kann strukturell keinen Klartext-Request absetzen, der nicht durch
 * den Tor-Tunnel laeuft.
 *
 * Es wird kein `Referer` gesetzt und keine externe Ressource nachgeladen - der
 * Inhalt einer Onion-Seite hat nichts auf diesem Geraet zu suchen.
 */
class HttpProbe(
    private val readTimeoutMs: Int = 30_000,
    private val maxBodyBytes: Int = 64 * 1024,
) {

    /** Informationen zum TLS-Zertifikat, soweit ermittelbar. */
    data class TlsInfo(
        val protocol: String?,
        val cipherSuite: String?,
        val subject: String?,
        val issuer: String?,
        val notAfter: String?,
        val hostnameVerified: Boolean,
    )

    /**
     * Ergebnis der HTTP-Pruefung.
     *
     * [error] enthaelt ausschliesslich technische Fehlerklassen, nie Inhalte
     * oder Adressen - die Statusanzeige soll keine Daten preisgeben.
     */
    data class Result(
        val httpStatus: Int? = null,
        val title: String? = null,
        val serverHeader: String? = null,
        val contentType: String? = null,
        val location: String? = null,
        val tls: TlsInfo? = null,
        val elapsedMs: Long = 0,
        val bodyBytesRead: Int = 0,
        val truncated: Boolean = false,
        val error: String? = null,
        /** true, wenn die Antwort auf eine Nicht-.onion-Adresse verweist. */
        val externalRedirect: Boolean = false,
    )

    /** Prueft einen bereits verbundenen Socket. */
    fun probe(socket: Socket, host: String, port: Int, path: String = "/"): Result {
        val started = System.nanoTime()
        var stream: InputStream? = null
        var tlsInfo: TlsInfo? = null

        return try {
            // TLS nur, wenn es ein HTTPS-Port ist
            if (port == 443) {
                val (secureSocket, info) = startTls(socket, host)
                tlsInfo = info
                stream = BufferedInputStream(secureSocket.getInputStream())
                sendRequest(secureSocket.getOutputStream(), host, port, path)
                readResponse(stream, host).copy(elapsedMs = elapsedMs(started), tls = tlsInfo)
            } else {
                stream = BufferedInputStream(socket.getInputStream())
                sendRequest(socket.getOutputStream(), host, port, path)
                readResponse(stream, host).copy(elapsedMs = elapsedMs(started), tls = null)
            }
        } catch (e: SSLHandshakeException) {
            Result(elapsedMs = elapsedMs(started), error = "TLS_HANDSHAKE", tls = tlsInfo)
        } catch (e: CertificateException) {
            Result(elapsedMs = elapsedMs(started), error = "TLS_CERTIFICATE", tls = tlsInfo)
        } catch (e: IOException) {
            Result(
                elapsedMs = elapsedMs(started),
                error = if (isTimeout(e)) "TIMEOUT" else "IO_ERROR",
                tls = tlsInfo,
            )
        } finally {
            runCatching { stream?.close() }
            runCatching { socket.close() }
        }
    }

    private fun elapsedMs(startedNanos: Long): Long = (System.nanoTime() - startedNanos) / 1_000_000

    private fun startTls(socket: Socket, host: String): Pair<SSLSocket, TlsInfo> {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = factory.createSocket(socket, host, 443, true) as SSLSocket

        sslSocket.useClientMode = true
        // Hostname-Pruefung erzwingen: ein Onion-Service mit falschem Zertifikat
        // darf nicht stillschweigend akzeptiert werden.
        sslSocket.sslParameters = sslSocket.sslParameters.apply {
            endpointIdentificationAlgorithm = "HTTPS"
        }

        sslSocket.startHandshake()

        val session = sslSocket.session
        val certificates = try {
            session.peerCertificates
        } catch (_: SSLHandshakeException) {
            emptyArray()
        }

        val x509 = certificates.filterIsInstance<X509Certificate>().firstOrNull()

        val info = TlsInfo(
            protocol = session.protocol,
            cipherSuite = session.cipherSuite,
            subject = x509?.subjectDN?.name,
            issuer = x509?.issuerDN?.name,
            notAfter = x509?.notAfter?.toString(),
            hostnameVerified = true,
        )
        return sslSocket to info
    }

    private fun sendRequest(out: OutputStream, host: String, port: Int, path: String) {
        val authority = if (port == 443) host else "$host:$port"
        val request = buildString {
            append("GET ").append(path.ifEmpty { "/" }).append(" HTTP/1.1\r\n")
            append("Host: ").append(authority).append("\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Accept: text/html,application/xhtml+xml\r\n")
            append("Accept-Language: en\r\n")
            // Kein Referer: verrate nichts ueber den Kontext
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(request.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun readResponse(input: InputStream, host: String): Result {
        val head = readHead(input) ?: return Result(error = "PROTOCOL_ERROR")

        val statusLine = head.firstOrNull()?.trim().orEmpty()
        val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
            ?: return Result(error = "PROTOCOL_ERROR")

        val headers = head.drop(1)
            .mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) null
                else line.substring(0, idx).trim().lowercase(Locale.ROOT) to line.substring(idx + 1).trim()
            }
            .toMap()

        val body = readBody(input)

        val location = headers["location"]
        val externalRedirect = location != null && !isOnionLocation(location)

        return Result(
            httpStatus = status,
            title = extractTitle(body.text),
            serverHeader = headers["server"],
            contentType = headers["content-type"],
            location = location,
            bodyBytesRead = body.bytesRead,
            truncated = body.bytesRead >= maxBodyBytes,
            externalRedirect = externalRedirect,
        )
    }

    /** Liest den Header-Block zeilenweise, mit harter Obergrenze. */
    private fun readHead(input: InputStream): List<String>? {
        val lines = mutableListOf<String>()
        var total = 0

        while (lines.size < MAX_HEAD_LINES) {
            val line = readLine(input) ?: return if (lines.isEmpty()) null else lines
            if (line.isEmpty()) break
            total += line.length
            if (total > MAX_HEAD_BYTES) return null
            lines.add(line)
        }
        return lines
    }

    private fun readLine(input: InputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (buffer.isEmpty()) null else buffer.toString()
            if (c == NEWLINE) return buffer.toString().removeSuffix("\r")
            buffer.append(c.toChar())
            if (buffer.length > MAX_LINE_LENGTH) return null
        }
    }

    /** Gelesener Rumpf samt Bytezahl. */
    private data class Body(val text: String, val bytesRead: Int)

    /** Liest hoechstens [maxBodyBytes] - mehr wird nicht gebraucht und nicht gespeichert. */
    private fun readBody(input: InputStream): Body {
        val buffer = ByteArray(maxBodyBytes)
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) break
            read += n
        }
        return Body(String(buffer, 0, read, Charsets.UTF_8), read)
    }

    companion object {
        /** Erkennt den Titel ohne HTML-Parser - nur fuer die Anzeige. */
        private val TITLE = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val TAGS = Regex("""<[^>]*>""")
        private val WHITESPACE = Regex("""\s+""")
        private val ENTITIES = mapOf(
            "&amp;" to "&", "&lt;" to "<", "&gt;" to ">",
            "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&nbsp;" to " ",
        )

        private const val NEWLINE = '\n'.code
        private const val MAX_HEAD_LINES = 100
        private const val MAX_HEAD_BYTES = 16 * 1024
        private const val MAX_LINE_LENGTH = 8 * 1024

        /**
         * Onion-Dienste bekommen eine erkennbare Kennung, damit Betreiber die
         * App von anderen Tor-Nutzern unterscheiden koennen. Es werden **keine**
         * Geraete- oder Nutzerinformationen uebermittelt.
         */
        const val USER_AGENT = "OnionLiveCheck/0.1 (Tor; privacy-preserving liveness check)"

        internal fun extractTitle(body: String): String? {
            val match = TITLE.find(body) ?: return null
            val raw = TAGS.replace(match.groupValues[1], "").trim()
            if (raw.isEmpty()) return null

            var text = raw
            ENTITIES.forEach { (entity, decoded) -> text = text.replace(entity, decoded) }

            return WHITESPACE.replace(text, " ").trim()
                .take(MAX_TITLE_LENGTH)
                .ifEmpty { null }
        }

        internal fun isOnionLocation(location: String): Boolean =
            location.contains(".onion", ignoreCase = true)

        private const val MAX_TITLE_LENGTH = 120

        private fun isTimeout(e: IOException): Boolean =
            e.message?.contains("timed out", ignoreCase = true) == true ||
                e.message?.contains("timeout", ignoreCase = true) == true
    }
}