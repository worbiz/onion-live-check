package app.onionlive.checker.probe

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.domain.OnionAddress
// Alias, weil in diesem Paket weitere `Result`-Typen liegen (Socks5Client, HttpProbe)
import app.onionlive.checker.domain.OnionAddress.Companion.Result as AddressResult
import app.onionlive.checker.tor.TorConnectionState
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Ergebnis einer vollstaendigen Pruefung - alles, was die UI anzeigt.
 */
data class ProbeOutcome(
    /** Die eingegebene Adresse in kanonischer Form; `null`, wenn sie ungueltig war. */
    val address: OnionAddress?,
    /** Was der Nutzer getippt hat - fuer die Fehlermeldung. */
    val rawInput: String,
    val status: CheckStatus,
    val httpStatus: Int? = null,
    val title: String? = null,
    val serverHeader: String? = null,
    val contentType: String? = null,
    val location: String? = null,
    val tlsProtocol: String? = null,
    val tlsCipher: String? = null,
    val tlsSubject: String? = null,
    val tlsIssuer: String? = null,
    val tlsNotAfter: String? = null,
    val elapsedMs: Long = 0,
    val attempts: Int = 1,
    val detail: String? = null,
    val externalRedirect: Boolean = false,
)

/**
 * Verbindet Adresspruefung, Tor, SOCKS und HTTP zu einem Ablauf.
 *
 * Reihenfolge:
 * 1. Adresse **lokal** validieren - ungueltige Adressen verlassen das Geraet nie
 * 2. Tor bereit? sonst sofort `TOR_UNAVAILABLE`
 * 3. SOCKS-Verbindung (mit eigener Circuit-Isolation je Versuch)
 * 4. HTTP/TLS auf derselben Verbindung
 * 5. Bei mehrdeutigem Ergebnis: erneut versuchen und ggf. `UNSTABLE` melden
 */
class ProbeEngine(
    /** Verhalten laut Nutzereinstellung. */
    private val config: ProbeConfig = ProbeConfig(),
) {

    private val maxAttempts: Int get() = config.maxAttempts
    private val retryDelayMs: Long get() = config.retryDelayMs
    private val socks: Socks5Client by lazy {
        Socks5Client(
            connectTimeoutMs = config.connectTimeoutMs,
            readTimeoutMs = config.readTimeoutMs,
        )
    }
    private val http: HttpProbe by lazy {
        HttpProbe(readTimeoutMs = config.readTimeoutMs.toInt())
    }

    /**
     * @param socksPort Port des lokalen Tor-SOCKS-Servers
     * @param torState  aktueller Tor-Zustand (wird bei jedem Versuch neu gelesen)
     * @param torStateProvider liefert bei jedem Versuch den aktuellen Zustand
     */
    suspend fun check(
        input: String,
        socksPort: Int,
        torStateProvider: () -> TorConnectionState,
    ): ProbeOutcome {
        // --- 1. lokal pruefen: hier geht nichts ins Netz ---
        // Qualifiziert, weil in diesem Paket weitere `Result`-Klassen liegen.
        val trimmed = input.trim()
        val parsed = OnionAddress.parse(trimmed)
        if (parsed is AddressResult.Invalid) {
            return ProbeOutcome(
                address = null,
                rawInput = trimmed,
                status = CheckStatus.INVALID,
                detail = parsed.reason.name,
            )
        }
        val address = (parsed as AddressResult.Valid).address

        val ports = targetPorts(trimmed)

        // --- 2. bis zu maxAttempts versuchen ---
        val results = mutableListOf<CheckStatus>()
        var last: ProbeOutcome? = null

        for (port in ports) {
            val outcome = probeOnPort(address, socksPort, torStateProvider, port)
            results += outcome.status
            last = outcome

            if (outcome.status == CheckStatus.ONLINE) return outcome

            // Nur auf Port 80 ausweichen, wenn 443 explizit verweigert wurde
            // (typisch: Dienst laeuft nur als HTTP). Bei anderen Fehlern nicht
            // blind auf anderen Port wechseln.
            val refused = outcome.detail?.contains("SOCKS_CONNECTION_REFUSED") == true
            val isFallback = port == 443 && ports.contains(80) && refused
            if (!isFallback) {
                break
            }
        }

        val combined = ErrorTaxonomy.combine(results)
        val base = last ?: return ProbeOutcome(address, address.host, combined)

        return if (combined != base.status) {
            base.copy(status = combined, detail = "Widerspruechliche Ergebnisse (${results.joinToString()})")
        } else {
            base
        }
    }

    /**
     * Ports, die fuer die Eingabe sinnvoll sind.
     * - explizites http://  -> nur 80
     * - explizites https:// -> nur 443
     * - kein Schema         -> 443, dann Fallback auf 80
     */
    private fun targetPorts(input: String): List<Int> {
        val lower = input.trim().lowercase()
        return when {
            lower.startsWith("http://") -> listOf(80)
            lower.startsWith("https://") -> listOf(443)
            else -> listOf(443, 80)
        }
    }

    private suspend fun probeOnPort(
        address: OnionAddress,
        socksPort: Int,
        torStateProvider: () -> TorConnectionState,
        targetPort: Int,
    ): ProbeOutcome {
        val results = mutableListOf<CheckStatus>()
        var last: ProbeOutcome? = null
        var lastSuccessful: ProbeOutcome? = null

        repeat(maxAttempts.coerceAtLeast(1)) { versuch ->
            val torState = torStateProvider()

            // Tor ist die Voraussetzung fuer jede Aussage ueber den Dienst.
            // Ohne bereites Tor wird **nicht** verbunden: das wuerde nur Traffic
            // erzeugen, den niemand auswerten kann.
            if (torState != TorConnectionState.Ready) {
                results += CheckStatus.TOR_UNAVAILABLE
                last = ProbeOutcome(address, address.host, CheckStatus.TOR_UNAVAILABLE, attempts = versuch + 1)
                // Retries bringen hier nichts - Tor braucht Sekunden, nicht Millisekunden
                return@repeat
            }

            val socksResult = socks.connect(
                proxyPort = socksPort,
                host = address.host,
                port = targetPort,
                // Eigene Credentials je Versuch -> eigener Circuit
                username = "check-$versuch-${address.publicKeyBase32.take(8)}",
                password = "isolated",
            )

            val timedOut = socksResult is Socks5Client.Result.NoConnection &&
                socksResult.detail.contains("timed out", ignoreCase = true)

            val status = ErrorTaxonomy.classify(
                ErrorTaxonomy.Input(
                    socks = socksResult,
                    torState = torState,
                    timedOut = timedOut,
                ),
            )

            if (status != CheckStatus.REACHABLE) {
                results += status
                val detail = when (socksResult) {
                    is Socks5Client.Result.Failed -> "SOCKS_${socksResult.reply.name}"
                    is Socks5Client.Result.NoConnection -> socksResult.detail
                    else -> null
                }
                last = ProbeOutcome(address, address.host, status, attempts = versuch + 1, elapsedMs = ms(socksResult), detail = detail)
                if (versuch < maxAttempts - 1) delay(retryDelayMs)
                return@repeat
            }

            // Verbindung steht -> HTTP/TLS auf derselben Verbindung pruefen
            val httpResult = probeHttp(socksPort, address, targetPort)
            val finalStatus = httpResult.toStatus()
            results += finalStatus

            last = ProbeOutcome(
                address = address,
                rawInput = address.host,
                status = finalStatus,
                httpStatus = httpResult.httpStatus,
                title = httpResult.title,
                serverHeader = httpResult.serverHeader,
                contentType = httpResult.contentType,
                location = httpResult.location,
                tlsProtocol = httpResult.tls?.protocol,
                tlsCipher = httpResult.tls?.cipherSuite,
                tlsSubject = httpResult.tls?.subject,
                tlsIssuer = httpResult.tls?.issuer,
                tlsNotAfter = httpResult.tls?.notAfter,
                elapsedMs = httpResult.elapsedMs,
                attempts = versuch + 1,
                detail = httpResult.error,
                externalRedirect = httpResult.externalRedirect,
            )
            if (finalStatus == CheckStatus.ONLINE) lastSuccessful = last

            if (finalStatus == CheckStatus.ONLINE) return@repeat
            if (versuch < maxAttempts - 1) delay(retryDelayMs)
        }

        val combined = ErrorTaxonomy.combine(results)
        val base = last ?: return ProbeOutcome(address, address.host, combined)

        return if (combined != base.status) {
            // Bei widerspruechlichen Ergebnissen die letzten brauchbaren
            // Metadaten behalten (z. B. HTTP 200/Latenz), damit die Anzeige
            // nicht "0 ms / kein HTTP" zeigt, obwohl erfolgreiche Versuche dabei waren.
            val meta = lastSuccessful ?: base
            meta.copy(
                status = combined,
                attempts = base.attempts,
                detail = "Widerspruechliche Ergebnisse (${results.joinToString()})",
            )
        } else {
            base
        }
    }

    private fun probeHttp(socksPort: Int, address: OnionAddress, targetPort: Int): HttpProbe.Result {
        return try {
            socks.openConnection(
                proxyPort = socksPort,
                host = address.host,
                port = targetPort,
                username = "http-${address.publicKeyBase32.take(8)}",
                password = "isolated",
            ).use { socket ->
                http.probe(socket, address.host, targetPort)
            }
        } catch (e: Socks5Client.SocksFailure) {
            HttpProbe.Result(error = "SOCKS_${e.reply.name}")
        } catch (_: IOException) {
            HttpProbe.Result(error = "IO_ERROR")
        }
    }

    private fun ms(result: Socks5Client.Result): Long = when (result) {
        is Socks5Client.Result.Connected -> result.elapsedMs
        is Socks5Client.Result.Failed -> result.elapsedMs
        is Socks5Client.Result.NoConnection -> result.elapsedMs
    }

    private companion object {
        const val TARGET_PORT = 443
    }
}

/** Ueberfuehrt das HTTP-Ergebnis in einen Status. */
private fun HttpProbe.Result.toStatus(): CheckStatus {
    if (httpStatus == null) {
        return when {
            error == "TIMEOUT" -> CheckStatus.TIMEOUT
            // Verbindung stand, aber TLS/HTTP ist defekt: erreichbar, aber kaputt
            error in setOf("TLS_HANDSHAKE", "TLS_CERTIFICATE", "IO_ERROR", "PROTOCOL_ERROR") ->
                CheckStatus.REACHABLE

            // Zweiter SOCKS-Verbindungsversuch scheiterte (z. B. Circuit-Wechsel
            // zwischen den beiden Verbindungen): Dienst als offline werten
            error?.startsWith("SOCKS_") == true -> CheckStatus.OFFLINE

            else -> CheckStatus.UNKNOWN
        }
    }

    return when {
        // 2xx und 3xx: der Dienst ist da und antwortet
        httpStatus in 200..399 -> CheckStatus.ONLINE
        // 4xx/5xx: der Dienst ist da, meint es aber nicht gut
        else -> CheckStatus.REACHABLE
    }
}