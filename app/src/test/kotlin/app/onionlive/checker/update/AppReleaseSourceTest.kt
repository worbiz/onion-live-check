package app.onionlive.checker.update

import app.onionlive.checker.probe.TorHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reine Parsing-Tests der Release-Quelle. Der Netzwerkzugriff selbst laeuft
 * ausschliesslich auf dem Geraet ueber Tor.
 */
class AppReleaseSourceTest {

    private fun source(abis: List<String>) = AppReleaseSource(
        client = TorHttpClient(),
        supportedAbis = abis,
    )

    @Test
    fun `Tag wird aus der endgueltigen Release-Adresse gelesen`() {
        val source = source(listOf("arm64-v8a"))

        assertEquals(
            "v0.2.0",
            source.tagFromUrl("https://github.com/worbiz/onion-live-check/releases/tag/v0.2.0"),
        )
        assertEquals(
            "v0.2.0",
            source.tagFromUrl("https://github.com/worbiz/onion-live-check/releases/tag/v0.2.0?foo=bar"),
        )
    }

    @Test
    fun `Weiterleitungsziel ohne Tag ergibt nichts`() {
        val source = source(listOf("arm64-v8a"))

        assertNull(source.tagFromUrl("https://github.com/worbiz/onion-live-check/releases/latest"))
        assertNull(source.tagFromUrl("https://github.com/worbiz/onion-live-check/releases/tag/latest"))
    }

    @Test
    fun `Tag wird als Rueckfall aus dem HTML gelesen`() {
        val html = """
            <a href="/worbiz/onion-live-check/releases/tag/v0.2.0">v0.2.0</a>
            <a href="/worbiz/onion-live-check/releases/tag/v0.1.2">v0.1.2</a>
        """.trimIndent()

        assertEquals("v0.2.0", source(listOf("arm64-v8a")).tagFromHtml(html))
    }

    @Test
    fun `APK wird nach CPU-Architektur gewaehlt`() {
        assertEquals(
            UpdateConstants.APK_ARM64,
            source(listOf("arm64-v8a", "armeabi-v7a")).assetName(),
        )
        assertEquals(
            UpdateConstants.APK_ARMV7,
            source(listOf("armeabi-v7a", "armeabi")).assetName(),
        )
        assertEquals(
            UpdateConstants.APK_UNIVERSAL,
            source(listOf("x86_64")).assetName(),
        )
    }
}
