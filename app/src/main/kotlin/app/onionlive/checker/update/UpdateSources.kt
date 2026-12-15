package app.onionlive.checker.update

import android.os.Build
import app.onionlive.checker.probe.TorHttpClient
import java.io.IOException

/**
 * Eine von GitHub veroeffentlichte App-Version inklusive passender APK.
 */
data class AppRelease(
    val versionName: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long?,
)

/**
 * Neueste Android-Tor-Version laut kmp-tor.
 *
 * Das ist die **entscheidende** Quelle: Sie bestimmt, welche Tor-Version in
 * einem Android-Build ueberhaupt verfuegbar ist. Die offizielle Tor-Version kann
 * weiter sein, ist aber ohne kmp-tor-Release nicht nutzbar.
 */
class AndroidTorReleaseSource(
    private val client: TorHttpClient,
) {
    fun latest(proxyPort: Int): TorVersion? {
        val response = client.get(
            proxyPort = proxyPort,
            url = UpdateConstants.ANDROID_TOR_METADATA,
            maxBodyBytes = 512 * 1024,
            allowedHosts = UpdateConstants.MAVEN_HOSTS,
        )
        if (response.status != 200) throw IOException("Maven-Metadaten: HTTP ${response.status}")

        return TorVersion.latestInMavenMetadata(String(response.body, Charsets.UTF_8))
    }
}

/**
 * Neueste stabile Tor-Version laut Tor Project. Nur zur Einordnung - die App
 * kann ihren eingebetteten Daemon nicht unabhaengig von kmp-tor aktualisieren.
 */
class OfficialTorReleaseSource(
    private val client: TorHttpClient,
) {
    fun latest(proxyPort: Int): TorVersion? {
        val response = client.get(
            proxyPort = proxyPort,
            url = UpdateConstants.TOR_DIST,
            maxBodyBytes = 2 * 1024 * 1024,
            allowedHosts = UpdateConstants.TOR_DIST_HOSTS,
        )
        if (response.status != 200) throw IOException("Tor-Dist: HTTP ${response.status}")

        return TorVersion.latestInTarballListing(String(response.body, Charsets.UTF_8))
    }
}

/**
 * Neueste App-Version aus der GitHub-Release-Seite.
 *
 * Bewusst **nicht** die GitHub-API: Deren anonymes Limit (60 Anfragen/Stunde)
 * gilt pro Exit-IP und ist bei Tor-Exits oft schon ausgeschoepft. Die
 * Release-Seite leitet auf den Tag der neuesten Version weiter; aus der
 * endgueltigen Adresse wird der Tag gelesen. Die Asset-Adresse folgt dem
 * stabilen GitHub-Muster `releases/download/<tag>/<datei>`.
 */
class AppReleaseSource(
    private val client: TorHttpClient,
    private val supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList(),
) {
    fun latest(proxyPort: Int): AppRelease? {
        val response = client.get(
            proxyPort = proxyPort,
            url = UpdateConstants.GITHUB_LATEST_RELEASE,
            maxBodyBytes = 2 * 1024 * 1024,
            allowedHosts = UpdateConstants.GITHUB_RELEASE_HOSTS,
        )
        if (response.status != 200) throw IOException("GitHub-Release: HTTP ${response.status}")

        val tag = tagFromUrl(response.finalUrl)
            ?: tagFromHtml(String(response.body, Charsets.UTF_8))
            ?: return null

        val asset = assetName()
        return AppRelease(
            versionName = tag,
            assetName = asset,
            downloadUrl = "${UpdateConstants.GITHUB_RELEASES_DOWNLOAD}/$tag/$asset",
            sizeBytes = null,
        )
    }

    /** Liest `v0.2.0` aus `.../releases/tag/v0.2.0`. */
    internal fun tagFromUrl(url: String): String? =
        TAG_IN_URL.find(url)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { AppVersion.parse(it) != null }

    /** Rueckfall, falls GitHub die Weiterleitung nicht mehr verwendet. */
    internal fun tagFromHtml(html: String): String? =
        TAG_IN_HTML.findAll(html)
            .map { it.groupValues[1].trim() }
            .firstOrNull { AppVersion.parse(it) != null }

    /** Waehlt die zur CPU passende APK; Universal ist der sichere Rueckfall. */
    internal fun assetName(): String = when {
        supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) } -> UpdateConstants.APK_ARM64
        supportedAbis.any { it.equals("armeabi-v7a", ignoreCase = true) } -> UpdateConstants.APK_ARMV7
        else -> UpdateConstants.APK_UNIVERSAL
    }

    private companion object {
        val TAG_IN_URL = Regex("""/releases/tag/([^/?#]+)""")
        val TAG_IN_HTML = Regex("""/worbiz/onion-live-check/releases/tag/([^"'/?#]+)""")
    }
}
