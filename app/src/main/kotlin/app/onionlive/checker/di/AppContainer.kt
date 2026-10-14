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
import app.onionlive.checker.tor.TorRuntimeManager
import app.onionlive.checker.tor.TorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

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
    val tor: TorSession
    val library: LibraryRepository
    val settings: SettingsRepository
    val exporter: LibraryExporter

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

    override val tor: TorSession = TorSession(torManager, scope)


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

    override val settings: SettingsRepository = SettingsRepository(applicationContext)

    /**
     * Der Checker liest die Einstellungen bei jeder Pruefung neu - eine
     * Aenderung wirkt dadurch sofort und nicht erst nach einem Neustart.
     */
    override val checker: LiveChecker = DefaultLiveChecker(
        tor = tor,
        settings = settings.settings,
    )

    override val exporter: LibraryExporter = LibraryExporter()

    override suspend fun replaceLibrary(document: LibraryDocument) {
        library.replaceAll(document)
    }

    override fun shutdown() {
        scope.cancel()
        torManager.stop()
    }
}
