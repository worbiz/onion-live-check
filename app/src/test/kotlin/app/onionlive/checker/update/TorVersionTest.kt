package app.onionlive.checker.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorVersionTest {

    @Test
    fun `stabile Version wird gelesen`() {
        assertEquals(TorVersion(0, 4, 9, 5), TorVersion.parse("0.4.9.5"))
        assertEquals(TorVersion(0, 4, 8, 25), TorVersion.parse(" 0.4.8.25 "))
    }

    @Test
    fun `Vorabversionen werden nicht als Update erkannt`() {
        assertNull(TorVersion.parse("0.4.9.6-alpha"))
        assertNull(TorVersion.parse("0.4.9.6-rc"))
        assertNull(TorVersion.parse("0.4.9"))
        assertNull(TorVersion.parse("tor-0.4.9.5"))
    }

    @Test
    fun `Versionen werden numerisch verglichen`() {
        assertTrue(TorVersion(0, 4, 10, 0) > TorVersion(0, 4, 9, 9))
        assertTrue(TorVersion(0, 5, 0, 0) > TorVersion(0, 4, 99, 99))
        assertEquals(0, TorVersion(0, 4, 9, 5).compareTo(TorVersion(0, 4, 9, 5)))
    }

    @Test
    fun `kmp-tor Resource-Version wird umgerechnet`() {
        assertEquals(TorVersion(0, 4, 9, 5), TorVersion.fromKmpTorResource("409.5.0"))
        assertEquals(TorVersion(0, 4, 8, 25), TorVersion.fromKmpTorResource("408.25.0"))
    }

    @Test
    fun `ungueltige Resource-Version wird abgelehnt`() {
        assertNull(TorVersion.fromKmpTorResource("409"))
        assertNull(TorVersion.fromKmpTorResource("abc.def.0"))
        assertNull(TorVersion.fromKmpTorResource("99.1.0"))
        assertNull(TorVersion.fromKmpTorResource("409.6.0-alpha"))
        assertNull(TorVersion.fromKmpTorResource("409.6.1"))
        assertNull(TorVersion.fromKmpTorResource("409.6.0.0"))
    }

    @Test
    fun `hoechste Version aus Maven-Metadaten`() {
        val xml = """
            <metadata>
              <versioning>
                <latest>409.5.0</latest>
                <versions>
                  <version>408.21.0</version>
                  <version>409.5.0</version>
                  <version>409.4.0</version>
                </versions>
              </versioning>
            </metadata>
        """.trimIndent()

        assertEquals(TorVersion(0, 4, 9, 5), TorVersion.latestInMavenMetadata(xml))
    }

    @Test
    fun `hoechste stabile Version aus Tor-Verzeichnis`() {
        val html = """
            <a href="tor-0.4.8.24.tar.gz">tor-0.4.8.24.tar.gz</a>
            <a href="tor-0.4.9.5.tar.gz">tor-0.4.9.5.tar.gz</a>
            <a href="tor-0.4.10.1-alpha.tar.gz">tor-0.4.10.1-alpha.tar.gz</a>
        """.trimIndent()

        assertEquals(TorVersion(0, 4, 9, 5), TorVersion.latestInTarballListing(html))
    }

    @Test
    fun `App-Version wird gelesen`() {
        assertEquals(AppVersion(0, 2, 0), AppVersion.parse("0.2.0"))
        assertEquals(AppVersion(0, 2, 0), AppVersion.parse("v0.2.0"))
        assertEquals(AppVersion(1, 0, 3), AppVersion.parse("v1.0.3-debug"))
        assertNull(AppVersion.parse("latest"))
    }
}
