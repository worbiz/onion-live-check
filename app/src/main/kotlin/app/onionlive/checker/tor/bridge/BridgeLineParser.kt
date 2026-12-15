package app.onionlive.checker.tor.bridge

import java.util.Locale

/**
 * Prueft und normalisiert Bridge-Zeilen, bevor sie an Tor gehen.
 *
 * Tor liest seine Konfiguration zeilenweise. Eine ungepruefte Zeile mit
 * Zeilenumbruch koennte weitere Optionen einschleusen; deshalb wird hier
 * strikt validiert. Fehlermeldungen nennen **nur Zeilennummer und Grund**,
 * niemals die Zeile selbst - Bridge-Zeilen sind sensibel.
 */
object BridgeLineParser {

    const val MAX_LINES = 8
    const val MAX_LINE_LENGTH = 1024

    /** Warum eine Eingabe abgelehnt wurde. */
    enum class Error {
        /** Keine einzige Bridge-Zeile vorhanden. */
        EMPTY,

        /** Mehr als [MAX_LINES] Zeilen. */
        TOO_MANY,

        /** Zeile ist laenger als [MAX_LINE_LENGTH]. */
        LINE_TOO_LONG,

        /** Enthaelt Steuerzeichen oder einen Zeilenumbruch. */
        INVALID_CHARACTERS,

        /** Sieht wie eine Tor-Option aus (z. B. `UseBridges 1`). */
        INVALID_OPTION,

        /** Transport wird nicht unterstuetzt (z. B. `meek`). */
        INVALID_TRANSPORT,

        /** Adresse ist nicht `host:port`. */
        INVALID_ADDRESS,

        /** Fingerabdruck ist nicht 40 Hex-Zeichen. */
        INVALID_FINGERPRINT,

        /** obfs4-Zeile ohne `cert=`. */
        MISSING_CERT,

        /** Zeile hat zu wenige Bestandteile. */
        INVALID_LINE,
    }

    sealed interface Result {
        data class Success(
            val lines: List<String>,
            val transports: Set<BridgeTransport>,
        ) : Result

        data class Failure(
            val error: Error,
            /** 1-basierte Zeilennummer in der Eingabe; null bei Gesamtfehlern. */
            val lineNumber: Int? = null,
        ) : Result
    }

    /** Parst die gesamte mehrzeilige Eingabe. Leere Zeilen und Kommentare werden uebersprungen. */
    fun parse(input: String): Result {
        val rawLines = input.split(Regex("\\r?\\n"))
        val normalized = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var lineNumber = 0

        for (raw in rawLines) {
            lineNumber++

            // Reine Leerzeilen und Kommentare sind erlaubt und werden ignoriert.
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            if (trimmed.length > MAX_LINE_LENGTH) {
                return Result.Failure(Error.LINE_TOO_LONG, lineNumber)
            }
            if (trimmed.any { it.isISOControl() }) {
                return Result.Failure(Error.INVALID_CHARACTERS, lineNumber)
            }

            val line = normalize(trimmed)

            validateSingle(line, lineNumber)?.let { return it }

            // Duplikate still entfernen: derselbe Transport zweimal bringt
            // keinen Vorteil und verbraucht nur einen der acht Plaetze.
            if (seen.add(line)) normalized += line
        }

        if (normalized.isEmpty()) return Result.Failure(Error.EMPTY)
        if (normalized.size > MAX_LINES) return Result.Failure(Error.TOO_MANY)

        val transports = normalized.mapNotNullTo(linkedSetOf()) { line ->
            BridgeTransport.entries.firstOrNull { line.startsWith(it.torName + " ") }
        }

        return Result.Success(lines = normalized, transports = transports)
    }

    /**
     * Prueft eine einzelne, bereits normalisierte Zeile.
     * @return null, wenn die Zeile gueltig ist
     */
    private fun validateSingle(line: String, lineNumber: Int): Result.Failure? {
        val tokens = line.split(' ')
        if (tokens.size < 3) {
            val first = tokens.firstOrNull()?.lowercase(Locale.ROOT)
            if (first in TOR_OPTION_NAMES) return failure(Error.INVALID_OPTION, lineNumber)
            return failure(Error.INVALID_LINE, lineNumber)
        }

        val transportName = tokens[0].lowercase(Locale.ROOT)
        if (transportName in TOR_OPTION_NAMES) return failure(Error.INVALID_OPTION, lineNumber)

        val transport = BridgeTransport.entries.firstOrNull { it.torName == transportName }
            ?: return failure(Error.INVALID_TRANSPORT, lineNumber)

        // Transportnamen sind bei Tor kleingeschrieben; normalisieren.
        val parts = tokens.toMutableList()
        parts[0] = transport.torName

        if (!isAddress(parts[1])) return failure(Error.INVALID_ADDRESS, lineNumber)
        if (!FINGERPRINT.matches(parts[2])) return failure(Error.INVALID_FINGERPRINT, lineNumber)

        if (transport == BridgeTransport.OBFS4) {
            val cert = parts.drop(3).firstOrNull { it.startsWith("cert=") }
            if (cert == null || cert.length <= "cert=".length) {
                return failure(Error.MISSING_CERT, lineNumber)
            }
        }

        return null
    }

    /** Fuegt neue Zeilen hinzu, ohne Duplikate und ohne [MAX_LINES] zu ueberschreiten. */
    fun appendUnique(existing: List<String>, added: List<String>): List<String> {
        val result = existing.toMutableList()
        for (line in added) {
            val normalized = normalize(line)
            if (normalized.isEmpty() || normalized in result) continue
            if (result.size >= MAX_LINES) break
            result += normalized
        }
        return result
    }

    /** Grobe Vorpruefung einer einzelnen Zeile (fuer Quellen wie Moat). */
    fun isValidSingle(line: String): Boolean {
        val normalized = normalize(line)
        return normalized.isNotEmpty() &&
            normalized.length <= MAX_LINE_LENGTH &&
            normalized.none { it.isISOControl() } &&
            validateSingle(normalized, 1) == null
    }

    /**
     * Normalisiert eine Zeile: Whitespace zusammenfassen, optionales
     * `Bridge `-Praefix (Gross-/Kleinschreibung egal) entfernen und den
     * Transportnamen auf die Tor-Schreibweise bringen (`OBFS4` -> `obfs4`).
     */
    private fun normalize(line: String): String {
        val withoutPrefix = line.trim().replace(WHITESPACE, " ")
            .replaceFirst(BRIDGE_PREFIX, "")
            .trim()
        val separator = withoutPrefix.indexOf(' ')
        if (separator < 0) return withoutPrefix
        val transport = BridgeTransport.entries.firstOrNull {
            it.torName.equals(withoutPrefix.substring(0, separator), ignoreCase = true)
        } ?: return withoutPrefix
        return transport.torName + withoutPrefix.substring(separator)
    }

    private fun isAddress(token: String): Boolean {
        val port = when {
            token.startsWith("[") -> token.substringAfterLast(':', "")
            else -> token.substringAfterLast(':', "")
        }.toIntOrNull() ?: return false
        if (port !in 1..65535) return false

        return IPV4_HOST_PORT.matches(token) || IPV6_HOST_PORT.matches(token)
    }

    private fun failure(error: Error, line: Int) = Result.Failure(error, line)

    private val WHITESPACE = Regex("\\s+")
    private val BRIDGE_PREFIX = Regex("^bridge\\s+", RegexOption.IGNORE_CASE)
    private val FINGERPRINT = Regex("^[0-9A-Fa-f]{40}$")
    private val IPV4_HOST_PORT = Regex("^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?:[0-9]{1,5}$")
    private val IPV6_HOST_PORT = Regex("^\\[[0-9A-Fa-f:.]+]:[0-9]{1,5}$")

    /** Tor-Optionen, die in diesem Feld nichts zu suchen haben. */
    private val TOR_OPTION_NAMES = setOf(
        "usebridges",
        "clienttransportplugin",
        "entrynodes",
        "strictnodes",
        "bridgerelay",
        "bridge",
    )
}
