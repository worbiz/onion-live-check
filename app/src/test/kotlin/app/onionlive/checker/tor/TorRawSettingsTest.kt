package app.onionlive.checker.tor

import app.onionlive.checker.tor.bridge.BridgeConfig
import app.onionlive.checker.tor.guard.EntryGuard
import app.onionlive.checker.tor.guard.EntryGuardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorRawSettingsTest {

    @Test
    fun `Bridges erzeugen ClientTransportPlugin UseBridges und Bridge-Zeilen`() {
        val settings = TorRawSettings.build(
            bridges = BridgeConfig(
                enabled = true,
                lines = listOf(
                    "obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc iat-mode=0",
                    "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA",
                ),
            ),
            guard = EntryGuard(),
            transportExecutable = "/data/app/lib/arm64/liblyrebird.so",
        )

        val lines = settings.flatMap { it.items }.map { item ->
            "${item.option.name} ${item.argument}"
        }

        assertTrue(lines.any { it == "ClientTransportPlugin obfs4,snowflake exec /data/app/lib/arm64/liblyrebird.so" })
        assertTrue(lines.any { it == "UseBridges 1" })
        assertEquals(2, lines.count { it.startsWith("Bridge ") })
    }

    @Test
    fun `Guard-Land erzeugt EntryNodes und StrictNodes`() {
        val settings = TorRawSettings.build(
            bridges = BridgeConfig.Disabled,
            guard = EntryGuard(mode = EntryGuardMode.COUNTRY, countryCode = "DE", strict = true),
            transportExecutable = null,
        )

        val lines = settings.flatMap { it.items }.map { item -> "${item.option.name} ${item.argument}" }

        assertEquals(listOf("EntryNodes {de}", "StrictNodes 1"), lines)
    }

    @Test
    fun `Guard-Fingerprint ohne strict erzeugt nur EntryNodes`() {
        val fp = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val settings = TorRawSettings.build(
            bridges = BridgeConfig.Disabled,
            guard = EntryGuard(mode = EntryGuardMode.FINGERPRINT, fingerprint = fp, strict = false),
            transportExecutable = null,
        )

        val lines = settings.flatMap { it.items }.map { item -> "${item.option.name} ${item.argument}" }

        assertEquals(listOf("EntryNodes $$fp"), lines)
    }

    @Test
    fun `Bridges ohne Executable schlagen mit PT_MISSING fehl`() {
        val error = runCatching {
            TorRawSettings.build(
                bridges = BridgeConfig(enabled = true, lines = listOf("obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc")),
                guard = EntryGuard(),
                transportExecutable = null,
            )
        }.exceptionOrNull() as TorConfigException

        assertEquals(TorConfigReason.PT_MISSING, error.reason)
    }

    @Test
    fun `ungueltiger Guard wird abgelehnt`() {
        val error = runCatching {
            TorRawSettings.build(
                bridges = BridgeConfig.Disabled,
                guard = EntryGuard(mode = EntryGuardMode.COUNTRY, countryCode = "ZZ"),
                transportExecutable = null,
            )
        }.exceptionOrNull() as TorConfigException

        assertEquals(TorConfigReason.GUARD_CONFIG, error.reason)
    }
}
