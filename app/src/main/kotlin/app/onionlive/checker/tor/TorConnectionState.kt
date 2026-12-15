package app.onionlive.checker.tor

/**
 * Zustand der Tor-Verbindung fuer die Statusleiste und die Fehlerauswertung.
 */
sealed interface TorConnectionState {

    /** Tor wurde noch nicht gestartet. */
    data object Idle : TorConnectionState

    /** Der Daemon wird gestartet, Bootstrap noch nicht begonnen. */
    data object Starting : TorConnectionState

    /** Tor bootstrappt, [percent] ist der Fortschritt aus dem Consensus. */
    data class Bootstrapping(val percent: Int) : TorConnectionState

    /** Tor ist bereit, SOCKS-Verbindungen werden angenommen. */
    data object Ready : TorConnectionState

    /**
     * Tor konnte nicht gestartet werden oder ist nicht erreichbar.
     * [reason] ist bereits fuer die Anzeige aufbereitet.
     * [detail] enthaelt eine kurze technische Ursache (Klassenname/Nachricht)
     * fuer die Diagnose auf dem Geraet; keine Onion-Adressen.
     */
    data class Failed(val reason: FailureReason, val detail: String? = null) : TorConnectionState
}

/**
 * Fehlergruende, die fuer den Nutzer unterscheidbar sind - aber keine
 * Details des Tor-Netzwerks preisgeben.
 */
enum class FailureReason {
    /** Tor konnte in dieser Umgebung nicht gestartet werden. */
    START_FAILED,

    /** Tor laeuft, erreicht aber das Netzwerk nicht (z. B. Zensur ohne Bridge). */
    NETWORK_UNREACHABLE,

    /** Tor war nach [app.onionlive.checker.tor.TorRuntimeManager.BOOTSTRAP_TIMEOUT_MS] nicht fertig. */
    BOOTSTRAP_TIMEOUT,

    /** Tor-Prozess ist unerwartet beendet. */
    DAEMON_CRASHED,

    /** Bridges sind aktiv, aber die Konfiguration ist ungueltig. */
    BRIDGE_CONFIG,

    /** Die Entry-Guard-Auswahl ist ungueltig. */
    GUARD_CONFIG,

    /** Das PT-Binary fehlt fuer diese Geraete-ABI (z. B. x86-Emulator). */
    PT_MISSING,
}