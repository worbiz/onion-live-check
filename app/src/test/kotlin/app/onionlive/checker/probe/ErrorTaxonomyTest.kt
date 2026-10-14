package app.onionlive.checker.probe

import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.probe.ErrorTaxonomy.Input
import app.onionlive.checker.tor.FailureReason
import app.onionlive.checker.tor.TorConnectionState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests der Fehlertaxonomie.
 *
 * Kern dieser Tests: die Verwechslung, die in M1 gemessen wurde - ein **nicht
 * geboostrapptes Tor** darf niemals als "Dienst offline" gemeldet werden.
 */
class ErrorTaxonomyTest {

    private fun input(
        socks: Socks5Client.Result?,
        torState: TorConnectionState = TorConnectionState.Ready,
        timedOut: Boolean = false,
        resultsDisagree: Boolean = false,
    ) = Input(socks, torState, timedOut, attempts = 1, resultsDisagree = resultsDisagree)

    private fun failed(reply: Socks5Client.Reply) = Socks5Client.Result.Failed(reply, elapsedMs = 1)

    // --- Tor-Zustand hat Vorrang -------------------------------------------------

    @Test
    fun `Nicht geboostrapptes Tor heisst TOR_UNAVAILABLE, nicht OFFLINE`() {
        listOf(
            TorConnectionState.Idle,
            TorConnectionState.Starting,
            TorConnectionState.Bootstrapping(45),
            TorConnectionState.Failed(FailureReason.NETWORK_UNREACHABLE),
            TorConnectionState.Failed(FailureReason.BOOTSTRAP_TIMEOUT),
            TorConnectionState.Failed(FailureReason.DAEMON_CRASHED),
            TorConnectionState.Failed(FailureReason.START_FAILED),
        ).forEach { zustand ->
            // Sogar bei einer "kaputten" Verbindung darf daraus kein OFFLINE werden
            assertEquals(
                "Zustand $zustand",
                CheckStatus.TOR_UNAVAILABLE,
                ErrorTaxonomy.classify(input(failed(Socks5Client.Reply.GENERAL_FAILURE), zustand)),
            )
        }
    }

    // --- Gemessene SOCK5-Antworten (siehe M1-RESULT.md) ---------------------------

    @Test
    fun `Nicht vergebene Onion-Adresse (0x01) ergibt OFFLINE wenn Tor bereit ist`() {
        assertEquals(
            CheckStatus.OFFLINE,
            ErrorTaxonomy.classify(input(failed(Socks5Client.Reply.GENERAL_FAILURE))),
        )
    }

    @Test
    fun `Host unreachable ergibt OFFLINE`() {
        assertEquals(
            CheckStatus.OFFLINE,
            ErrorTaxonomy.classify(input(failed(Socks5Client.Reply.HOST_UNREACHABLE))),
        )
    }

    @Test
    fun `Verbindung vom Dienst abgelehnt ergibt REACHABLE`() {
        // Der Dienst existiert, nimmt aber keine Verbindung an - ein Unterschied,
        // der fuer den Nutzer wichtig ist.
        assertEquals(
            CheckStatus.REACHABLE,
            ErrorTaxonomy.classify(input(failed(Socks5Client.Reply.CONNECTION_REFUSED))),
        )
    }

    @Test
    fun `Erfolgreiche SOCKS-Verbindung ergibt REACHABLE`() {
        assertEquals(
            CheckStatus.REACHABLE,
            ErrorTaxonomy.classify(input(Socks5Client.Result.Connected("0.0.0.0", 443, 120))),
        )
    }

    @Test
    fun `SOCKS-Protokollfehler ergeben UNKNOWN`() {
        listOf(
            Socks5Client.Reply.NOT_ALLOWED,
            Socks5Client.Reply.COMMAND_NOT_SUPPORTED,
            Socks5Client.Reply.ADDRESS_TYPE_NOT_SUPPORTED,
            Socks5Client.Reply.UNKNOWN,
        ).forEach { reply ->
            assertEquals(
                "Reply $reply",
                CheckStatus.UNKNOWN,
                ErrorTaxonomy.classify(input(failed(reply))),
            )
        }
    }

    @Test
    fun `Keine Verbindung UND Zeitueberschreitung ergibt TIMEOUT`() {
        assertEquals(
            CheckStatus.TIMEOUT,
            ErrorTaxonomy.classify(
                input(Socks5Client.Result.NoConnection(60_000, "IOException"), timedOut = true),
            ),
        )
    }

    @Test
    fun `Keine Verbindung ohne Timeout wird als Tor-Problem gewertet`() {
        // Der lokale Proxy war nicht erreichbar - das ist kein Dienstproblem.
        assertEquals(
            CheckStatus.TOR_UNAVAILABLE,
            ErrorTaxonomy.classify(input(Socks5Client.Result.NoConnection(5, "IOException"))),
        )
    }

    @Test
    fun `Fehlender Versuch ergibt TIMEOUT oder UNKNOWN`() {
        assertEquals(CheckStatus.TIMEOUT, ErrorTaxonomy.classify(input(null, timedOut = true)))
        assertEquals(CheckStatus.UNKNOWN, ErrorTaxonomy.classify(input(null)))
    }

    // --- Zusammenfassung mehrerer Versuche ---------------------------------------

    @Test
    fun `Uebereinstimmende Ergebnisse werden uebernommen`() {
        assertEquals(CheckStatus.OFFLINE, ErrorTaxonomy.combine(listOf(CheckStatus.OFFLINE, CheckStatus.OFFLINE)))
        assertEquals(CheckStatus.ONLINE, ErrorTaxonomy.combine(listOf(CheckStatus.ONLINE, CheckStatus.ONLINE)))
    }

    @Test
    fun `Widerspruechliche Ergebnisse ergeben UNSTABLE statt Raten`() {
        assertEquals(
            CheckStatus.UNSTABLE,
            ErrorTaxonomy.combine(listOf(CheckStatus.OFFLINE, CheckStatus.REACHABLE)),
        )
        assertEquals(
            CheckStatus.UNSTABLE,
            ErrorTaxonomy.combine(listOf(CheckStatus.TIMEOUT, CheckStatus.OFFLINE)),
        )
    }

    @Test
    fun `Mehrfaches Tor-Versagen wird nicht als UNSTABLE verbucht`() {
        assertEquals(
            CheckStatus.TOR_UNAVAILABLE,
            ErrorTaxonomy.combine(listOf(CheckStatus.TOR_UNAVAILABLE, CheckStatus.TOR_UNAVAILABLE)),
        )
    }

    @Test
    fun `Leere Ergebnisliste ist kein Erfolg`() {
        assertEquals(CheckStatus.UNKNOWN, ErrorTaxonomy.combine(emptyList()))
        assertEquals(CheckStatus.TIMEOUT, ErrorTaxonomy.combine(emptyList(), timedOut = true))
    }

    // --- Empfehlung zur Anzahl der Versuche -------------------------------------

    @Test
    fun `Eindeutige Ergebnisse werden nicht wiederholt`() {
        assertEquals(1, ErrorTaxonomy.recommendedAttempts(CheckStatus.REACHABLE))
        assertEquals(1, ErrorTaxonomy.recommendedAttempts(CheckStatus.UNKNOWN))
    }

    @Test
    fun `Mehrdeutige Situationen werden erneut versucht`() {
        assertEquals(3, ErrorTaxonomy.recommendedAttempts(CheckStatus.OFFLINE))
        assertEquals(3, ErrorTaxonomy.recommendedAttempts(CheckStatus.TIMEOUT))
        assertEquals(3, ErrorTaxonomy.recommendedAttempts(CheckStatus.UNSTABLE))
    }

    // --- Status-Eigenschaften ----------------------------------------------------

    @Test
    fun `Status-Hilfseigenschaften sind konsistent`() {
        assertEquals(true, CheckStatus.ONLINE.isReachable)
        assertEquals(true, CheckStatus.REACHABLE.isReachable)
        assertEquals(false, CheckStatus.OFFLINE.isReachable)

        assertEquals(true, CheckStatus.OFFLINE.isError)
        assertEquals(true, CheckStatus.TOR_UNAVAILABLE.isError)
        assertEquals(true, CheckStatus.INVALID.isError)
        assertEquals(false, CheckStatus.UNSTABLE.isError)
        assertEquals(false, CheckStatus.ONLINE.isError)
    }
}