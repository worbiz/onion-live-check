package app.onionlive.checker.update

/**
 * Feste Adressen und Sicherheitsparameter fuer das Tor-Update.
 *
 * Die Signatur-Pruefung ist der eigentliche Schutz: Eine APK aus dem Netz wird
 * nur installiert, wenn sie mit **genau diesem** Zertifikat signiert ist. Der
 * Wert ist der SHA-256-Fingerabdruck des Release-Keystores und damit gleichzeitig
 * eine Vertrauenswurzel, die nicht von einer Server-Antwort abhaengt.
 */
object UpdateConstants {

    /** Paketname des Release-Builds (auch aus dem Debug-Build heraus). */
    const val RELEASE_PACKAGE = "app.onionlive.checker"

    const val RELEASE_PAGE = "https://github.com/worbiz/onion-live-check/releases/latest"

    /** Neueste von kmp-tor veroeffentlichte Android-Tor-Version. */
    const val ANDROID_TOR_METADATA =
        "https://repo1.maven.org/maven2/io/matthewnelson/kmp-tor/resource-exec-tor-gpl/maven-metadata.xml"

    /** Offizielle stabilen Tor-Releases (nur zur Information). */
    const val TOR_DIST = "https://dist.torproject.org/"

    /** Neueste App-Version: Die Seite leitet auf den Tag der neuesten Version weiter. */
    const val GITHUB_LATEST_RELEASE =
        "https://github.com/worbiz/onion-live-check/releases/latest"

    /** Stabiles Muster fuer Release-Assets (kein API-Ratelimit). */
    const val GITHUB_RELEASES_DOWNLOAD =
        "https://github.com/worbiz/onion-live-check/releases/download"

    /** Meta-Data-Schluessel, den jeder Build mit seiner Tor-Version traegt. */
    const val TOR_VERSION_META = "app.onionlive.checker.TOR_VERSION"

    /** Unterordner in `cacheDir` fuer heruntergeladene APKs. */
    const val APK_CACHE_DIR = "updates"

    /** Zulaessige Hosts fuer Metadaten-Abfragen (auch nach Weiterleitungen). */
    val MAVEN_HOSTS = setOf("repo1.maven.org")
    val TOR_DIST_HOSTS = setOf("dist.torproject.org")
    val GITHUB_RELEASE_HOSTS = setOf("github.com")

    /**
     * Zulaessige Hosts fuer den APK-Download (auch nach Weiterleitungen).
     * GitHub liefert Release-Assets ueber diese Hosts aus.
     */
    val DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    /** SHA-256 des Release-Signaturzertifikats, Doppelpunkte werden ignoriert. */
    const val RELEASE_CERT_SHA256 =
        "6A:2D:EB:D6:6A:52:6F:8A:25:DF:AF:41:C1:C0:EA:57:B6:3B:EE:8A:33:07:D9:12:E6:9C:4F:BB:18:13:97:63"

    /** Von der GitHub-API gelieferte APK-Dateinamen je ABI. */
    const val APK_ARM64 = "app-arm64-v8a-release.apk"
    const val APK_ARMV7 = "app-armeabi-v7a-release.apk"
    const val APK_UNIVERSAL = "app-universal-release.apk"
}
