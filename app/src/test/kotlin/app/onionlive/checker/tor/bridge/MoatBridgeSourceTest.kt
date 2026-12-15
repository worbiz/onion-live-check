package app.onionlive.checker.tor.bridge

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoatBridgeSourceTest {

    @Test
    fun `parst obfs4-Bridges aus Moat-Antwort`() = runTest {
        val source = MoatBridgeSource(
            fetchBody = { SAMPLE_JSON },
        )

        val lines = source.fetch(BridgeTransport.OBFS4)

        assertEquals(3, lines.size)
        assertTrue(lines.all { it.startsWith("obfs4 ") })
        assertTrue(lines.none { it.contains("meek") })
    }

    @Test
    fun `parst snowflake-Bridges aus Moat-Antwort und dedupliziert`() = runTest {
        val source = MoatBridgeSource(
            fetchBody = { SAMPLE_JSON },
        )

        val lines = source.fetch(BridgeTransport.SNOWFLAKE)

        // Moat liefert Duplikate; wir behalten nur gueltige, eindeutige Zeilen.
        assertEquals(1, lines.size)
        assertTrue(lines.single().startsWith("snowflake "))
    }

    @Test
    fun `ungueltige Zeilen werden gefiltert`() = runTest {
        val source = MoatBridgeSource(
            fetchBody = {
                """{"obfs4":["not a bridge","obfs4 1.2.3.4:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc"]}"""
            },
        )

        val lines = source.fetch(BridgeTransport.OBFS4)

        assertEquals(1, lines.size)
    }

    @Test
    fun `fehlender Transport schlaegt fehl`() = runTest {
        val source = MoatBridgeSource(fetchBody = { """{"meek":[]}""" })

        val error = runCatching { source.fetch(BridgeTransport.OBFS4) }.exceptionOrNull()

        assertTrue(error is BridgeSourceException)
    }

    @Test
    fun `nicht-https Endpoint wird abgelehnt`() = runTest {
        val source = MoatBridgeSource(endpoint = "http://bridges.torproject.org/moat/circumvention/builtin")

        val error = runCatching { source.fetch(BridgeTransport.OBFS4) }.exceptionOrNull()

        assertTrue(error is BridgeSourceException)
    }

    private companion object {
        const val SAMPLE_JSON = """{
          "meek": ["meek_lite 192.0.2.20:80 url=https://example"],
          "obfs4": [
            "obfs4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08 cert=2uplIpLQ0q9+0qMFrK5pkaYRDOe460LL9WHBvatgkuRr/SL31wBOEupaMMJ6koRE6Ld0ew iat-mode=0",
            "Bridge obfs4 45.145.95.6:27015 C5B7CD6946FF10C5B3E89691A7D3F2C122D2117C cert=TD7PbUO0/0k6xYHMPW3vJxICfkMZNdkRrb63Zhl5j9dW3iRGiCx0A7mPhe5T2EDzQ35+Zw iat-mode=0",
            "obfs4 broken",
            "obfs4 212.83.43.74:443 39562501228A4D5E27FCA4C0C81A01EE23AE3EE4 cert=PBwr+S8JTVZo6MPdHnkTwXJPILWADLqfMGoVvhZClMq/Urndyd42BwX9YFJHZnBB3H0XCw iat-mode=1"
          ],
          "snowflake": [
            "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA url=https://1098762253.rsc.cdn77.org/ fronts=app.datapacket.com,www.datapacket.com utls-imitate=hellorandomizedalpn",
            "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA url=https://1098762253.rsc.cdn77.org/ fronts=app.datapacket.com,www.datapacket.com utls-imitate=hellorandomizedalpn"
          ]
        }"""
    }
}
