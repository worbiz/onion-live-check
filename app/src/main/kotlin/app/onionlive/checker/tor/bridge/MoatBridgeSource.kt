package app.onionlive.checker.tor.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Quelle fuer automatisch bezogene Bridges (z. B. Moat). */
interface BridgeSource {
    /**
     * Holt bis zu [limit] gueltige Bridge-Zeilen fuer [transport].
     * @throws BridgeSourceException bei Netzwerk-, Format- oder HTTP-Fehlern
     */
    suspend fun fetch(transport: BridgeTransport, limit: Int = 3): List<String>
}

class BridgeSourceException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Bezieht Built-in-Bridges ueber die Moat-Schnittstelle des Tor-Projekts.
 *
 * **Datenschutz:** Der Abruf erfolgt bewusst direkt ueber HTTPS, nicht ueber
 * Tor - schliesslich soll er helfen, wenn Tor noch nicht verbindet. Dabei
 * sieht das Tor-Projekt die eigene IP-Adresse. Es werden **keine** Bridge- oder
 * Nutzerdaten gesendet; die Anfrage ist ein einfaches GET.
 *
 * Es werden nur `obfs4` und `snowflake` unterstuetzt. Andere Schluessel der
 * Antwort (z. B. `meek`) werden ignoriert.
 */
class MoatBridgeSource(
    private val endpoint: String = DEFAULT_ENDPOINT,
    /** Fuer Tests injizierbar; liefert den JSON-Body. */
    private val fetchBody: suspend (url: String) -> String = ::fetchDirect,
    private val limitPerFetch: Int = 3,
) : BridgeSource {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetch(transport: BridgeTransport, limit: Int): List<String> {
        validateEndpoint(endpoint)

        val body = try {
            fetchBody(endpoint)
        } catch (e: BridgeSourceException) {
            throw e
        } catch (t: Throwable) {
            throw BridgeSourceException("Moat nicht erreichbar", t)
        }

        return try {
            parse(body, transport).take(limit.coerceIn(1, limitPerFetch))
        } catch (e: BridgeSourceException) {
            throw e
        } catch (t: Throwable) {
            throw BridgeSourceException("Moat-Antwort ungueltig", t)
        }
    }

    private fun parse(body: String, transport: BridgeTransport): List<String> {
        val root = json.parseToJsonElement(body).jsonObject

        // Moat liefert ein Objekt: { "obfs4": ["..."], "snowflake": ["..."], ... }
        val raw = root[transport.torName]?.jsonArray
            ?: throw BridgeSourceException("Moat-Antwort ohne ${transport.torName}")

        return raw.mapNotNull { element ->
            (element as? JsonPrimitive)?.contentOrNull
        }
            .map { it.trim().removePrefix("Bridge ").trim() }
            .filter { line ->
                // Nur Zeilen des gewuenschten Transports und nur gueltige Zeilen.
                line.startsWith(transport.torName + " ") &&
                    BridgeLineParser.isValidSingle(line)
            }
            .distinct()
    }

    private fun validateEndpoint(url: String) {
        val parsed = try {
            URL(url)
        } catch (t: Throwable) {
            throw BridgeSourceException("Moat-Adresse ungueltig", t)
        }
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw BridgeSourceException("Moat nur ueber HTTPS")
        }
        val host = parsed.host.lowercase()
        if (host != ALLOWED_HOST) {
            throw BridgeSourceException("Moat-Host nicht erlaubt")
        }
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://bridges.torproject.org/moat/circumvention/builtin"
        private const val ALLOWED_HOST = "bridges.torproject.org"
        private const val MAX_BODY_BYTES = 64 * 1024

        /**
         * Direkter HTTPS-Abruf mit festen Grenzen.
         *
         * Keine Weiterleitungen (sonst koennte die Anfrage an einen anderen
         * Host gehen), kein Cache, harte Obergrenze fuer die Antwortgroesse.
         */
        private suspend fun fetchDirect(url: String): String = withContext(Dispatchers.IO) {
            val connection = (URL(url).openConnection() as? HttpsURLConnection)
                ?: throw BridgeSourceException("Keine HTTPS-Verbindung")

            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty(
                    "User-Agent",
                    "OnionLiveCheck/${app.onionlive.checker.BuildConfig.VERSION_NAME} (moat)",
                )
                connection.setRequestProperty("Connection", "close")

                val status = connection.responseCode
                if (status != 200) {
                    throw BridgeSourceException("Moat HTTP $status")
                }

                connection.inputStream.use { input ->
                    val buffer = ByteArray(8 * 1024)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BODY_BYTES) {
                            throw BridgeSourceException("Moat-Antwort zu gross")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray().toString(Charsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}
