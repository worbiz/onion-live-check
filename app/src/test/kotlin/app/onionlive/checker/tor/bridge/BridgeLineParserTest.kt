package app.onionlive.checker.tor.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeLineParserTest {

    private val obfs4 =
        "obfs4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08 cert=abc iat-mode=0"
    private val snowflake =
        "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA " +
            "fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA url=https://example.invalid/ fronts=a.example"

    @Test
    fun `obfs4 und snowflake werden akzeptiert`() {
        val result = BridgeLineParser.parse("$obfs4\n$snowflake") as BridgeLineParser.Result.Success

        assertEquals(listOf(obfs4, snowflake), result.lines)
        assertEquals(setOf(BridgeTransport.OBFS4, BridgeTransport.SNOWFLAKE), result.transports)
    }

    @Test
    fun `Bridge-Praefix und Grossschreibung des Transports werden normalisiert`() {
        val result = BridgeLineParser.parse(
            "Bridge OBFS4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08 cert=abc",
        ) as BridgeLineParser.Result.Success

        assertTrue(result.lines.single().startsWith("obfs4 "))
    }

    @Test
    fun `Kommentare und Leerzeilen werden ignoriert`() {
        val result = BridgeLineParser.parse(
            "# meine Bridges\n\n   \n$obfs4\n",
        ) as BridgeLineParser.Result.Success

        assertEquals(listOf(obfs4), result.lines)
    }

    @Test
    fun `Duplikate werden entfernt`() {
        val result = BridgeLineParser.parse("$obfs4\n$obfs4") as BridgeLineParser.Result.Success

        assertEquals(1, result.lines.size)
    }

    @Test
    fun `mehr als acht Bridges werden abgelehnt`() {
        val lines = (1..9).joinToString("\n") {
            "obfs4 192.0.2.$it:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=x"
        }

        val failure = BridgeLineParser.parse(lines) as BridgeLineParser.Result.Failure
        assertEquals(BridgeLineParser.Error.TOO_MANY, failure.error)
    }

    @Test
    fun `Tor-Option statt Bridge wird abgelehnt`() {
        val failure = BridgeLineParser.parse("UseBridges 1") as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.INVALID_OPTION, failure.error)
        assertEquals(1, failure.lineNumber)
    }

    @Test
    fun `nicht unterstuetzter Transport wird abgelehnt`() {
        val failure = BridgeLineParser.parse(
            "meek_lite 192.0.2.20:80 url=https://example.invalid",
        ) as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.INVALID_TRANSPORT, failure.error)
    }

    @Test
    fun `obfs4 ohne cert wird abgelehnt`() {
        val failure = BridgeLineParser.parse(
            "obfs4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08",
        ) as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.MISSING_CERT, failure.error)
    }

    @Test
    fun `ungueltiger Fingerabdruck wird abgelehnt`() {
        val failure = BridgeLineParser.parse(
            "obfs4 51.222.13.177:80 XYZ cert=abc",
        ) as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.INVALID_FINGERPRINT, failure.error)
    }

    @Test
    fun `ungueltige Adresse wird abgelehnt`() {
        val failure = BridgeLineParser.parse(
            "snowflake 192.0.2.4 8838024498816A039FCBBAB14E6F40A0843051FA",
        ) as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.INVALID_ADDRESS, failure.error)
    }

    @Test
    fun `Steuerzeichen werden abgelehnt`() {
        val failure = BridgeLineParser.parse("$obfs4\u0001") as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.INVALID_CHARACTERS, failure.error)
    }

    @Test
    fun `leere Eingabe wird abgelehnt`() {
        val failure = BridgeLineParser.parse(" \n# nur Kommentar") as BridgeLineParser.Result.Failure

        assertEquals(BridgeLineParser.Error.EMPTY, failure.error)
    }

    @Test
    fun `Fehlermeldung enthaelt die Zeilennummer`() {
        val failure = BridgeLineParser.parse(
            "$obfs4\nmeek_lite 192.0.2.20:80 url=https://example.invalid",
        ) as BridgeLineParser.Result.Failure

        assertEquals(2, failure.lineNumber)
    }

    @Test
    fun `appendUnique dedupliziert und respektiert das Limit`() {
        val existing = listOf(obfs4)
        val added = listOf(obfs4, snowflake)

        val merged = BridgeLineParser.appendUnique(existing, added)

        assertEquals(listOf(obfs4, snowflake), merged)
        assertEquals(
            BridgeLineParser.MAX_LINES,
            BridgeLineParser.appendUnique(emptyList(), (1..12).map { "$obfs4$it" }).size,
        )
    }

    @Test
    fun `isValidSingle erkennt gueltige und ungueltige Zeilen`() {
        assertTrue(BridgeLineParser.isValidSingle(obfs4))
        assertTrue(BridgeLineParser.isValidSingle(snowflake))
        assertFalse(BridgeLineParser.isValidSingle("UseBridges 1"))
        assertFalse(BridgeLineParser.isValidSingle("obfs4 1.2.3.4:443 FINGER cert=abc"))
    }
}
