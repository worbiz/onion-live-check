package app.onionlive.checker.di

import android.content.Context
import app.onionlive.checker.data.crypto.AesGcm
import app.onionlive.checker.data.crypto.KeystoreSecretKeyProvider
import app.onionlive.checker.data.library.EncryptedLibraryStore
import app.onionlive.checker.data.export.LibraryExporter
import app.onionlive.checker.data.library.LibraryDocument
import app.onionlive.checker.data.library.LibraryRepository
import app.onionlive.checker.data.settings.SettingsRepository
import app.onionlive.checker.probe.DefaultLiveChecker
import app.onionlive.checker.probe.LiveChecker
import app.onionlive.checker.probe.TorHttpClient
import app.onionlive.checker.tor.FallbackTorController
import app.onionlive.checker.tor.OrbotSocksClient
import app.onionlive.checker.tor.TorController
import app.onionlive.checker.tor.TorLaunchConfig
import app.onionlive.checker.tor.TorRuntimeManager
import app.onionlive.checker.tor.TorSession
import app.onionlive.checker.tor.bridge.BridgeRepository
import app.onionlive.checker.tor.bridge.BridgeSource
import app.onionlive.checker.tor.bridge.EncryptedBridgeStore
import app.onionlive.checker.tor.bridge.MoatBridgeSource
import app.onionlive.checker.update.AndroidTorReleaseSource
import app.onionlive.checker.update.ApkDownloader
import app.onionlive.checker.update.ApkVerifier
import app.onionlive.checker.update.AppReleaseSource
import app.onionlive.checker.update.OfficialTorReleaseSource
import app.onionlive.checker.update.TorUpdateChecker
import app.onionlive.checker.update.UpdateConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first

/**
 * Schlanker Service-Locator statt eines DI-Frameworks.
 *
 * Bewusste Entscheidung fuer M3: die Abhaengigkeiten sind zahlreich, aber
 * ueberschaubar. Der Umstieg auf Hilt erfolgt mit der Datenbank (M4), wo ohnehin
 * ein Annotationsprozessor eingefuehrt wird - bis dahin bleibt der Build
 * frei von Kompilierungsaufwand ohne Nutzen.
 */
interface AppContainer {
    val checker: LiveChecker
    val tor: TorController
    val library: LibraryRepository
    val settings: SettingsRepository

    /** Bridges (verschluesselt gespeichert) und ihre Bezugsquelle (Moat). */
    val bridges: BridgeRepository
    val bridgeSource: BridgeSource

    val exporter: LibraryExporter
    /** Orbot installiert und startbar? */
    val orbotInstalled: Boolean

    /** Prueft, ob es ein neueres Tor in einer neueren App-Version gibt. */
    val updateChecker: TorUpdateChecker

    /** Laedt die Release-APK ueber Tor und prueft ihre Signatur. */
    val apkDownloader: ApkDownloader

    /** Nur der Release-Build kann sich selbst ersetzen (gleiche Signatur). */
    val selfUpdateSupported: Boolean

    /** Ersetzt den Inhalt der Bibliothek (Import). */
    suspend fun replaceLibrary(document: LibraryDocument)

    fun shutdown()
}

class DefaultAppContainer(
    private val applicationContext: Context,
) : AppContainer {

    /** Lebenszyklus-Scope fuer Tor-Aufgaben. */
    private val scope = CoroutineScope(SupervisorJob())

    private val torManager = TorRuntimeManager(applicationContext)

    /** Muss vor `tor` initialisiert sein - die Ausweichlogik liest daraus. */
    override val settings: SettingsRepository = SettingsRepository(applicationContext)

    /**
     * Bridges liegen in einer eigenen verschluesselten Datei mit eigenem
     * Keystore-Alias. Sie werden erst beim Tor-Start gelesen.
     */
    private val bridgeKeyProvider = KeystoreSecretKeyProvider(
        alias = "app.onionlive.checker.bridges.v1",
    )

    override val bridges: BridgeRepository = BridgeRepository(
        store = EncryptedBridgeStore(
            file = java.io.File(applicationContext.filesDir, EncryptedBridgeStore.FILE_NAME),
            crypto = AesGcm(bridgeKeyProvider),
            keyDeleter = bridgeKeyProvider::deleteKey,
        ),
        scope = scope,
    )

    override val bridgeSource: BridgeSource = MoatBridgeSource()

    private val embeddedTor: TorSession = TorSession(
        manager = torManager,
        scope = scope,
        launchConfig = {
            TorLaunchConfig(
                bridges = bridges.awaitConfig(),
                guard = settings.settings.first().entryGuard,
            )
        },
    )

    private val orbotClient: OrbotSocksClient = OrbotSocksClient()

    /**
     * Die Tor-Quelle mit Ausweichweg: zuerst das eigene Tor, bei
     * Netzwerkfehlern Orbot (das Bridges mitbringt).
     */
    override val tor: FallbackTorController = FallbackTorController(
        embedded = embeddedTor,
        orbot = orbotClient,
        settings = settings.settings,
        scope = scope,
    )

    override val orbotInstalled: Boolean get() = orbotAvailable


    /**
     * Bibliothek: AES-256-GCM mit Schluessel aus dem Android Keystore.
     * Die Datei liegt im app-privaten Verzeichnis (`filesDir`), das von der
     * Cloud-Sicherung ausgenommen ist.
     */
    override val library: LibraryRepository = LibraryRepository(
        store = EncryptedLibraryStore(
            file = java.io.File(applicationContext.filesDir, EncryptedLibraryStore.FILE_NAME),
            crypto = AesGcm(KeystoreSecretKeyProvider()),
        ),
        scope = scope,
    )

    /**
     * Der Checker liest die Einstellungen bei jeder Pruefung neu - eine
     * Aenderung wirkt dadurch sofort und nicht erst nach einem Neustart.
     */
    override val checker: LiveChecker = DefaultLiveChecker(
        tor = tor,
        settings = settings.settings,
    )

    override val exporter: LibraryExporter = LibraryExporter()

    // --- Tor-Update ------------------------------------------------------------
    // Ein gemeinsamer HTTP-Client: alle Anfragen laufen ueber den lokalen
    // Tor-SOCKS-Port, nie direkt.
    private val updateHttpClient = TorHttpClient()

    override val updateChecker: TorUpdateChecker = TorUpdateChecker(
        tor = tor,
        androidTor = AndroidTorReleaseSource(updateHttpClient),
        officialTor = OfficialTorReleaseSource(updateHttpClient),
        appReleases = AppReleaseSource(updateHttpClient),
    )

    override val apkDownloader: ApkDownloader = ApkDownloader(
        client = updateHttpClient,
        verifier = ApkVerifier(applicationContext),
        tor = tor,
        cacheDir = applicationContext.cacheDir,
    )

    override val selfUpdateSupported: Boolean
        get() = applicationContext.packageName == UpdateConstants.RELEASE_PACKAGE

    override suspend fun replaceLibrary(document: LibraryDocument) {
        library.replaceAll(document)
    }

    override fun shutdown() {
        scope.cancel()
        torManager.stop()
    }

    private val orbotAvailable: Boolean = runCatching {
        applicationContext.packageManager.getPackageInfo(OrbotSocksClient.ORBOT_PACKAGE, 0)
        true
    }.getOrDefault(false)
}
