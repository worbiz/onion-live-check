package app.onionlive.checker.probe

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.TorConnectionState

/**
 * Zentrale Zuordnung von Messwerten zu einem [CheckStatus].
 *
 * Bewusst eine reine Funktion ohne Seiteneffekte: sie ist damit vollstaendig
 * durch Unit-Tests abgedeckt und kann spaeter nicht unbemerkt auseinanderlaufen.
 *
 * Die Regeln beruhen auf **gemessenen** SOCK5-Antworten (siehe `M1-RESULT.md`):
 * eine nicht vergebene Onion-Adresse liefert `GENERAL_FAILURE` (0x01) und
 * **nicht** `HOST_UNREACHABLE` (0x04). Deshalb wird immer zusaetzlich der
 * Tor-Zustand ausgewertet - sonst wuerde ein noch nicht geboostrapptes Tor
 * faelschlich als "Dienst offline" gemeldet.
 */
object ErrorTaxonomy {

    /** Eingangsdaten einer Auswertung. */
    data class Input(
        /** Ergebnis des SOCKS-Versuchs; `null`, wenn gar kein Versuch zustande kam. */
        val socks: Socks5Client.Result?,
        /** Zustand von Tor zum Zeitpunkt der Auswertung. */
        val torState: TorConnectionState,
        /** Wurde das Zeitlimit ueberschritten? */
        val timedOut: Boolean = false,
        /** Anzahl durchgefuehrter Versuche. */
        val attempts: Int = 1,
        /** Lieferten die Versuche unterschiedliche Ergebnisse? */
        val resultsDisagree: Boolean = false,
    )

    fun classify(input: Input): CheckStatus {
        val torReady = input.torState == TorConnectionState.Ready

        // 1. Tor ist die Voraussetzung fuer jede Aussage ueber den Dienst.
        if (!torReady) {
            return when (input.torState) {
                is TorConnectionState.Failed -> CheckStatus.TOR_UNAVAILABLE
                TorConnectionState.Idle,
                TorConnectionState.Starting,
                is TorConnectionState.Bootstrapping,
                TorConnectionState.Ready,
                -> CheckStatus.TOR_UNAVAILABLE
            }
        }

        // 2. Tor ist bereit, der Dienst aber nicht erreichbar.
        when (val socks = input.socks) {
            null -> return if (input.timedOut) CheckStatus.TIMEOUT else CheckStatus.UNKNOWN

            is Socks5Client.Result.Connected -> return CheckStatus.REACHABLE

            is Socks5Client.Result.Failed -> return when (socks.reply) {
                // Messung: nicht vergebene Adresse -> GENERAL_FAILURE.
                Socks5Client.Reply.GENERAL_FAILURE,
                Socks5Client.Reply.HOST_UNREACHABLE,
                Socks5Client.Reply.NETWORK_UNREACHABLE,
                Socks5Client.Reply.TTL_EXPIRED,
                -> CheckStatus.OFFLINE

                // Verbindung steht, aber der Dienst nimmt sie nicht an.
                Socks5Client.Reply.CONNECTION_REFUSED -> CheckStatus.REACHABLE

                // Unerwartet: Proxy oder Tor verhalten sich nicht spezifikationskonform
                Socks5Client.Reply.NOT_ALLOWED,
                Socks5Client.Reply.COMMAND_NOT_SUPPORTED,
                Socks5Client.Reply.ADDRESS_TYPE_NOT_SUPPORTED,
                Socks5Client.Reply.UNKNOWN,
                // SUCCEEDED ist hier nicht moeglich: der Connected-Fall ist oben
                // bereits abgefangen. Die Exhaustivitaet ist Absicht.
                Socks5Client.Reply.SUCCEEDED,
                -> CheckStatus.UNKNOWN
            }

            is Socks5Client.Result.NoConnection -> return when {
                input.timedOut -> CheckStatus.TIMEOUT
                // Verbindung zum lokalen Proxy hinbekommen, aber Tor haengt:
                // das ist ein Tor-Problem, kein Dienst-Problem.
                else -> CheckStatus.TOR_UNAVAILABLE
            }
        }
    }

    /**
     * Fasst mehrere Versuche zusammen.
     *
     * Onion-Dienste sind launisch: Bandbreite, HSDir-Caches und Guards schwanken.
     * Deshalb wird bewusst mehrfach versucht, und widerspruechliche Ergebnisse
     * werden als [CheckStatus.UNSTABLE] ausgewiesen statt geraten zu werden.
     */
    fun combine(results: List<CheckStatus>, timedOut: Boolean = false): CheckStatus {
        if (results.isEmpty()) return if (timedOut) CheckStatus.TIMEOUT else CheckStatus.UNKNOWN

        val distinct = results.toSet()

        return when {
            distinct.size == 1 -> distinct.first()
            distinct.all { it == CheckStatus.TOR_UNAVAILABLE } -> CheckStatus.TOR_UNAVAILABLE
            distinct.all { it.isError } -> CheckStatus.UNSTABLE
            else -> CheckStatus.UNSTABLE
        }
    }

    /** Anzahl der noetigen Retries, wenn das Ergebnis nicht eindeutig war. */
    fun recommendedAttempts(status: CheckStatus): Int = when (status) {
        CheckStatus.REACHABLE -> 1      // Verbindung stand - weiteres bringt nichts
        CheckStatus.UNKNOWN -> 1
        else -> 3                      // OFFLINE, TIMEOUT, UNSTABLE: erneut versuchen
    }
}