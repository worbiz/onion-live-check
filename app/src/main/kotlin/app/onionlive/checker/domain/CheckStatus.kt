package app.onionlive.checker.domain

/**
 * Ergebnis einer Pruefung eines Hidden Service.
 *
 * Die Werte sind so gewaehlt, dass die UI nie raten muss: `OFFLINE` heisst
 * "Tor ist bereit und der Dienst ist nicht erreichbar" - nicht "irgendetwas
 * ist schiefgelaufen".
 */
enum class CheckStatus {

    /** Dienst erreichbar und HTTP antwortet mit 2xx/3xx. */
    ONLINE,

    /** Verbindung steht (SOCKS 0x00), aber HTTP/TLS ist defekt oder unerwartet. */
    REACHABLE,

    /** Tor ist bereit, der Dienst hat aber nicht geantwortet. */
    OFFLINE,

    /** Mehrere Versuche lieferten unterschiedliche Ergebnisse. */
    UNSTABLE,

    /** Zeitueberschreitung. */
    TIMEOUT,

    /** Tor laeuft nicht (nicht gestartet, Bootstrap fehlgeschlagen, abgestuerzt). */
    TOR_UNAVAILABLE,

    /** Adresse syntaktisch ungueltig - wurde nie ins Netzwerk geschickt. */
    INVALID,

    /** Keine belastbare Aussage (z. B. unerwarteter Fehler). */
    UNKNOWN,
    ;

    val isReachable: Boolean
        get() = this == ONLINE || this == REACHABLE

    /** Wird der Nutzer hierdurch auf eine Fehlermeldung gestoessen? */
    val isError: Boolean
        get() = this == OFFLINE || this == TOR_UNAVAILABLE || this == INVALID || this == UNKNOWN
}