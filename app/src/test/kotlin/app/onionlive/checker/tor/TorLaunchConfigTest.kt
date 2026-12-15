package app.onionlive.checker.tor

import app.onionlive.checker.tor.bridge.BridgeConfig
import app.onionlive.checker.tor.guard.EntryGuard
import app.onionlive.checker.tor.guard.EntryGuardMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reine Entscheidung "Config geaendert -> Tor neu starten".
 *
 * Die Regel ist bewusst ohne Android und ohne laufenden Daemon testbar; der
 * RuntimeManager wendet sie nur noch an.
 */
class TorLaunchConfigTest {

    private val bridgeLine = "obfs4 192.0.2.10:443 0123456789ABCDEF0123456789ABCDEF01234567 " +
        "cert=abcdefghijklmnopqrstuvwxyz0123456789ABCDEF iat-mode=0"

    @Test
    fun `Unveraenderte Konfiguration startet Tor nicht neu`() {
        val config = TorLaunchConfig()

        assertFalse(restartRequired(config, config.copy()))
    }

    @Test
    fun `Geaenderte Bridges starten Tor neu`() {
        val applied = TorLaunchConfig()
        val next = TorLaunchConfig(
            bridges = BridgeConfig(enabled = true, lines = listOf(bridgeLine)),
        )

        assertTrue(restartRequired(applied, next))
    }

    @Test
    fun `Geaenderter Guard startet Tor neu`() {
        val applied = TorLaunchConfig(guard = EntryGuard())
        val next = TorLaunchConfig(
            guard = EntryGuard(mode = EntryGuardMode.COUNTRY, countryCode = "DE"),
        )

        assertTrue(restartRequired(applied, next))
    }

    @Test
    fun `Unbekannter Stand gilt als Neustart`() {
        assertTrue(restartRequired(null, TorLaunchConfig()))
    }

    @Test
    fun `Gleiche Bridges in anderer Reihenfolge starten Tor neu`() {
        // Die Reihenfolge bestimmt, welche Bridge Tor zuerst versucht - sie ist
        // Teil der Konfiguration und kein bedeutungsloses Detail.
        val secondLine = bridgeLine.replace("0123456789ABCDEF", "FEDCBA9876543210")
        val first = TorLaunchConfig(
            bridges = BridgeConfig(enabled = true, lines = listOf(bridgeLine, secondLine)),
        )
        val second = TorLaunchConfig(
            bridges = BridgeConfig(enabled = true, lines = listOf(secondLine, bridgeLine)),
        )

        assertTrue(restartRequired(first, second))
    }
}
