package app.onionlive.checker.probe

import app.onionlive.checker.BuildConfig
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Kleiner HTTPS-Client, der **ausschliesslich** ueber den lokalen Tor-SOCKS-Port
 * arbeitet.
 *
 * Bewusste Einschraenkungen:
 * - nur `https` (kein Klartext, keine lokale DNS-Aufloesung)
 * - Hostname-Pruefung ist eingeschaltet (`endpointIdentificationAlgorithm = HTTPS`)
 * - kein Cookie-Speicher, keine Weiterleitung auf andere Schemata
 * - harte Obergrenzen fuer Header- und Antwortgroesse
 *
 * Gedacht fuer Metadaten (Tor-Version, Release-Informationen) und den
 * APK-Download des Selbst-Updates - nicht fuer das Anzeigen von Webseiten.
 */
class TorHttpClient(
    private val socks: Socks5Client = Socks5Client(
        connectTimeoutMs = 30_000,
        readTimeoutMs = 60_000,
    ),
    private val readTimeoutMs: Int = 60_000,
) {

    class HttpException(message: String) : IOException(message)

    data class Response(
        val status: Int,
        val headers: Map<String, String>,
        val body: ByteArray,
        /** Adresse nach allen Weiterleitungen (z. B. der Release-Tag). */
        val finalUrl: String,
    )

    val userAgent: String = "OnionLiveCheck/${BuildConfig.VERSION_NAME} (Tor; update check)"

    /** Liest eine URL vollstaendig in den Speicher (mit [maxBodyBytes]-Grenze). */
    fun get(
        proxyPort: Int,
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxRedirects: Int = 5,
        maxBodyBytes: Int = MAX_METADATA_BYTES,
        allowedHosts: Set<String>? = null,
    ): Response {
        var current = validate(url, allowedHosts)
        var hops = 0

        while (true) {
            val response = request(proxyPort, current, headers, readBody = true, maxBodyBytes = maxBodyBytes)

            if (response.status in REDIRECTS) {
                val location = response.headers["location"]
                    ?: throw HttpException("Weiterleitung ohne Ziel")
                if (hops++ >= maxRedirects) throw HttpException("Zu viele Weiterleitungen")
                current = validate(current.resolve(location).toString(), allowedHosts)
                continue
            }

            return response.copy(finalUrl = current.toString())
        }
    }

    /**
     * Laedt eine URL in eine Datei. Nur [allowedHosts] sind zulaessig - auch nach
     * Weiterleitungen. Wird nach [maxBytes] nicht fertig, bricht der Download ab.
     */
    fun download(
        proxyPort: Int,
        url: String,
        destination: File,
        allowedHosts: Set<String>,
        maxBytes: Long = MAX_DOWNLOAD_BYTES,
        maxRedirects: Int = 6,
        onProgress: (bytesRead: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): Long {
        var current = validate(url, allowedHosts)
        var hops = 0

        while (true) {
            val host = current.host.lowercase(Locale.ROOT)
            val port = if (current.port != -1) current.port else HTTPS_PORT
            val socket = socks.openConnection(
                proxyPort = proxyPort,
                host = host,
                port = port,
                username = "update-${System.nanoTime()}",
                password = "isolated",
            )

            try {
                val tls = startTls(socket, host, port)
                val out = tls.getOutputStream()
                sendRequest(out, current, emptyMap())

                val input = BufferedInputStream(tls.getInputStream())
                val status = readStatus(input)
                val headers = readHeaders(input)

                if (status in REDIRECTS) {
                    val location = headers["location"]
                        ?: throw HttpException("Weiterleitung ohne Ziel")
                    if (hops++ >= maxRedirects) throw HttpException("Zu viele Weiterleitungen")
                    current = validate(current.resolve(location).toString(), allowedHosts)
                    continue
                }

                if (status != 200) throw HttpException("HTTP $status")

                val total = headers["content-length"]?.toLongOrNull()?.takeIf { it > 0 }
                val written = streamToFile(
                    input = decodedBody(input, headers),
                    destination = destination,
                    totalBytes = total,
                    maxBytes = maxBytes,
                    onProgress = onProgress,
                )
                return written
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    private fun request(
        proxyPort: Int,
        uri: URI,
        extraHeaders: Map<String, String>,
        readBody: Boolean,
        maxBodyBytes: Int,
    ): Response {
        val host = uri.host.lowercase(Locale.ROOT)
        val port = if (uri.port != -1) uri.port else HTTPS_PORT

        val socket = socks.openConnection(
            proxyPort = proxyPort,
            host = host,
            port = port,
            username = "update-${System.nanoTime()}",
            password = "isolated",
        )

        return try {
            val tls = startTls(socket, host, port)
            sendRequest(tls.getOutputStream(), uri, extraHeaders)

            val input = BufferedInputStream(tls.getInputStream())
            val status = readStatus(input)
            val headers = readHeaders(input)
            val body = if (readBody && status !in REDIRECTS) {
                readAll(decodedBody(input, headers), maxBodyBytes)
            } else {
                ByteArray(0)
            }

            Response(status = status, headers = headers, body = body, finalUrl = uri.toString())
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun startTls(socket: java.net.Socket, host: String, port: Int): SSLSocket {
        socket.soTimeout = readTimeoutMs

        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val tls = factory.createSocket(socket, host, port, true) as SSLSocket
        tls.useClientMode = true
        tls.sslParameters = tls.sslParameters.apply {
            // Ohne diese Zeile wuerde ein Zertifikat fuer einen anderen Host
            // akzeptiert - bei einem Updater ein direkter Angriffsweg.
            endpointIdentificationAlgorithm = "HTTPS"
        }
        tls.startHandshake()
        tls.soTimeout = readTimeoutMs
        return tls
    }

    private fun sendRequest(out: OutputStream, uri: URI, extraHeaders: Map<String, String>) {
        val host = uri.host.lowercase(Locale.ROOT)
        val port = if (uri.port != -1) uri.port else HTTPS_PORT
        val hostHeader = if (port == HTTPS_PORT) host else "$host:$port"
        val path = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            uri.rawQuery?.let { append('?').append(it) }
        }

        // Zusatz-Header ersetzen die Standardwerte (z. B. Accept fuer die
        // GitHub-API), statt sie zu duplizieren.
        val headers = linkedMapOf(
            "Host" to hostHeader,
            "User-Agent" to userAgent,
            "Accept" to "*/*",
            "Accept-Language" to "en",
            "Connection" to "close",
        )
        extraHeaders.forEach { (name, value) -> headers[name] = value }

        val request = buildString {
            append("GET ").append(path).append(" HTTP/1.1\r\n")
            headers.forEach { (name, value) ->
                append(name).append(": ").append(value).append("\r\n")
            }
            append("\r\n")
        }

        out.write(request.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun readStatus(input: InputStream): Int {
        val line = readLine(input) ?: throw HttpException("Leere Antwort")
        val status = line.split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw HttpException("Ungueltige Statuszeile")
        return status
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        var total = 0

        while (headers.size < MAX_HEADERS) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break

            total += line.length
            if (total > MAX_HEADER_BYTES) throw HttpException("Antwortkopf zu gross")

            val colon = line.indexOf(':')
            if (colon <= 0) continue

            val name = line.substring(0, colon).trim().lowercase(Locale.ROOT)
            val value = line.substring(colon + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty()) headers[name] = value
        }

        return headers
    }

    /**
     * Liefert den dekodierten Antwort-Body. Ohne diese Behandlung landen bei
     * `Transfer-Encoding: chunked` die Chunk-Groessen mit im JSON/HTML - beide
     * Quellen (GitHub-API und dist.torproject.org) antworten so.
     */
    private fun decodedBody(input: InputStream, headers: Map<String, String>): InputStream {
        val encoding = headers["transfer-encoding"]?.lowercase(Locale.ROOT)
        return if (encoding?.contains("chunked") == true) ChunkedInputStream(input) else input
    }

    private fun readAll(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(16 * 1024)
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        var total = 0

        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw HttpException("Antwort zu gross")
            out.write(buffer, 0, read)
        }

        return out.toByteArray()
    }

    private fun streamToFile(
        input: InputStream,
        destination: File,
        totalBytes: Long?,
        maxBytes: Long,
        onProgress: (Long, Long?) -> Unit,
    ): Long {
        destination.parentFile?.mkdirs()

        val buffer = ByteArray(32 * 1024)
        var written = 0L
        var lastReport = 0L

        FileOutputStream(destination).use { out ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break

                written += read
                if (written > maxBytes) throw HttpException("Datei zu gross")

                out.write(buffer, 0, read)

                if (written - lastReport >= PROGRESS_STEP_BYTES) {
                    lastReport = written
                    onProgress(written, totalBytes)
                }
            }
            out.flush()
        }

        onProgress(written, totalBytes)
        return written
    }

    internal fun validate(url: String, allowedHosts: Set<String>? = null): URI {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw HttpException("Ungueltige URL")
        }

        if (!uri.scheme.equals("https", ignoreCase = true)) {
            throw HttpException("Nur HTTPS erlaubt")
        }
        if (uri.host.isNullOrBlank()) throw HttpException("URL ohne Host")
        if (uri.userInfo != null) throw HttpException("URL mit Zugangsdaten")
        if (uri.fragment != null) {
            // Fragmente werden nie gesendet; entfernen statt abzulehnen.
            return URI(uri.scheme, uri.userInfo, uri.host, uri.port, uri.path, uri.query, null)
        }

        if (allowedHosts != null) {
            val host = uri.host.lowercase(Locale.ROOT)
            if (allowedHosts.none { host == it || host.endsWith(".$it") }) {
                throw HttpException("Nicht erlaubter Host")
            }
        }

        return uri
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (builder.isEmpty()) null else builder.toString()
            if (c == '\n'.code) return builder.toString().removeSuffix("\r")
            builder.append(c.toChar())
            if (builder.length > MAX_LINE_LENGTH) throw HttpException("Zeile zu lang")
        }
    }

    /** Minimaler Decoder fuer HTTP/1.1 chunked transfer encoding. */
    private class ChunkedInputStream(private val source: InputStream) : InputStream() {

        private var remaining = 0L
        private var finished = false

        override fun read(): Int {
            val single = ByteArray(1)
            val read = read(single, 0, 1)
            return if (read < 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (finished) return -1

            if (remaining == 0L) {
                val line = readAsciiLine() ?: throw HttpException("Chunked-Antwort unvollstaendig")
                val size = line.substringBefore(';').trim().toLongOrNull(16)
                    ?: throw HttpException("Ungueltige Chunk-Groesse")
                if (size < 0L) throw HttpException("Ungueltige Chunk-Groesse")

                if (size == 0L) {
                    // Trailer lesen, bis die Leerzeile kommt.
                    while (true) {
                        val trailer = readAsciiLine() ?: break
                        if (trailer.isEmpty()) break
                    }
                    finished = true
                    return -1
                }
                remaining = size
            }

            val read = source.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (read < 0) throw HttpException("Verbindung vorzeitig beendet")

            remaining -= read
            if (remaining == 0L) {
                // Auf jeden Chunk folgt ein CRLF.
                readAsciiLine()
            }
            return read
        }

        private fun readAsciiLine(): String? {
            val builder = StringBuilder()
            while (true) {
                val value = source.read()
                if (value < 0) return if (builder.isEmpty()) null else builder.toString()
                if (value == '\n'.code) return builder.toString().removeSuffix("\r")
                builder.append(value.toChar())
                if (builder.length > MAX_CHUNK_LINE) throw HttpException("Chunk-Zeile zu lang")
            }
        }

        companion object {
            private const val MAX_CHUNK_LINE = 1024
        }
    }

    companion object {
        const val HTTPS_PORT = 443

        private const val MAX_METADATA_BYTES = 2 * 1024 * 1024
        private const val MAX_DOWNLOAD_BYTES = 128L * 1024 * 1024
        private const val MAX_HEADERS = 100
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val MAX_LINE_LENGTH = 8 * 1024
        private const val PROGRESS_STEP_BYTES = 128L * 1024

        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
