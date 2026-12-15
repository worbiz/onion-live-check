package app.onionlive.checker.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.onionlive.checker.OnionLiveCheckApp
import app.onionlive.checker.R
import app.onionlive.checker.data.export.LibraryExporter
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.ui.library.LibraryDetailScreen
import app.onionlive.checker.ui.library.LibraryScreen
import app.onionlive.checker.ui.library.LibraryViewModel
import app.onionlive.checker.ui.lock.AppLock
import app.onionlive.checker.ui.lock.LockResult
import app.onionlive.checker.ui.privacy.PrivacyScreen
import app.onionlive.checker.ui.result.ResultScreen
import app.onionlive.checker.ui.search.SearchScreen
import app.onionlive.checker.ui.search.SearchViewModel
import app.onionlive.checker.ui.settings.SettingsScreen
import app.onionlive.checker.ui.settings.TorConnectionSettingsScreen
import app.onionlive.checker.ui.theme.OnionLiveCheckTheme
import app.onionlive.checker.ui.theme.ThemeMode
import app.onionlive.checker.ui.update.InstallRequest
import app.onionlive.checker.ui.update.TorUpdateScreen
import app.onionlive.checker.ui.update.UpdateViewModel
import app.onionlive.checker.update.UpdateConstants
import kotlinx.coroutines.launch
import java.io.File

private enum class Destination { SEARCH, LIBRARY, LIBRARY_DETAIL, DETAILS, SETTINGS, PRIVACY, TOR_CONNECTION, UPDATE }

/**
 * Wurzel der Oberflaeche.
 *
 * Es gibt bewusst **keine** Navigationsbibliothek: eine kleine Anzahl klarer
 * Zustaende ist nachvollziehbarer als ein Framework darueber.
 */
@ExperimentalMaterial3Api
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // S1/S5: keine Screenshots, keine Bildschirmaufnahme, keine Vorschau
        // im Task-Switcher.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        val container = (application as OnionLiveCheckApp).container
        val appLock = AppLock(this)

        setContent {
            AppRoot(
                container = container,
                appLock = appLock,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(
    container: app.onionlive.checker.di.AppContainer,
    appLock: AppLock,
) {
    val settings by container.settings.settings
        .collectAsStateWithLifecycle(initialValue = app.onionlive.checker.data.settings.AppSettings())
    val torState by container.tor.state.collectAsStateWithLifecycle()
    val torSource by container.tor.activeSource.collectAsStateWithLifecycle()
    val bridgeState by container.bridges.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    var destination by remember { mutableStateOf(Destination.SEARCH) }
    var details by remember { mutableStateOf<ProbeOutcome?>(null) }
    var libraryEntryAddress by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = destination != Destination.SEARCH) {
        destination = when (destination) {
            Destination.LIBRARY_DETAIL -> Destination.LIBRARY
            Destination.DETAILS -> Destination.SEARCH
            Destination.SETTINGS -> Destination.SEARCH
            Destination.PRIVACY -> Destination.SETTINGS
            Destination.TOR_CONNECTION -> Destination.SETTINGS
            Destination.UPDATE -> Destination.SEARCH
            Destination.LIBRARY -> Destination.SEARCH
            Destination.SEARCH -> Destination.SEARCH
        }
    }

    // --- Einstellungen auf den Tor-Lebenszyklus anwenden -----------------------
    LaunchedEffect(settings.torKeepAlive) {
        container.tor.setKeepAlive(settings.torKeepAlive)
    }

    // --- App-Sperre -------------------------------------------------------------
    var unlocked by remember { mutableStateOf(!settings.appLockEnabled || !appLock.isAvailable()) }
    var lockRequested by remember { mutableStateOf(false) }

    // Ressourcen einmalig ueber die Composition lesen - LocalContext.current
    // ist nur zum Erzeugen des Locks zulaessig, nicht fuer jeden Zugriff.
    val lockTitle = stringResource(R.string.lock_title)
    val lockSubtitle = stringResource(R.string.lock_subtitle)
    val exportChooserTitle = stringResource(R.string.settings_export)

    LaunchedEffect(settings.appLockEnabled) {
        if (settings.appLockEnabled && appLock.isAvailable() && !unlocked && !lockRequested) {
            lockRequested = true
            appLock.request(title = lockTitle, subtitle = lockSubtitle) { ergebnis ->
                unlocked = ergebnis == LockResult.Unlocked || ergebnis == LockResult.NotAvailable
                lockRequested = false
            }
        }
    }

    // --- Export/Import ----------------------------------------------------------
    var importUri by remember { mutableStateOf<Uri?>(null) }

    val dateiWaehlen = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> importUri = uri }

    if (!unlocked) {
        LockedView(
            title = lockTitle,
            onUnlock = {
                lockRequested = true
                appLock.request(title = lockTitle, subtitle = lockSubtitle) { ergebnis ->
                    unlocked = ergebnis == LockResult.Unlocked || ergebnis == LockResult.NotAvailable
                    lockRequested = false
                }
            },
        )
        return
    }

    OnionLiveCheckTheme(themeMode = settings.themeMode) {
        val searchViewModel: SearchViewModel = viewModel(
            factory = viewModelFactory {
                initializer { SearchViewModel(container.tor, container.checker) }
            },
        )
        val libraryViewModel: LibraryViewModel = viewModel(
            factory = viewModelFactory {
                initializer { LibraryViewModel(container.library, container.checker) }
            },
        )
        val updateViewModel: UpdateViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    UpdateViewModel(
                        checker = container.updateChecker,
                        downloader = container.apkDownloader,
                        selfUpdateSupported = container.selfUpdateSupported,
                    )
                }
            },
        )
        val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()

        when (destination) {
            Destination.SEARCH -> SearchScreen(
                viewModel = searchViewModel,
                themeMode = settings.themeMode,
                onThemeModeChange = { scope.launch { container.settings.setThemeMode(it) } },
                onOpenDetails = {
                    details = it
                    destination = Destination.DETAILS
                },
                onOpenLibrary = { destination = Destination.LIBRARY },
                onSave = libraryViewModel::save,
                onOpenSettings = { destination = Destination.SETTINGS },
                onOpenUpdate = { destination = Destination.UPDATE },
            )

            Destination.LIBRARY -> LibraryScreen(
                viewModel = libraryViewModel,
                torState = torState,
                torSource = torSource,
                onBack = { destination = Destination.SEARCH },
                onOpenDetail = { eintrag ->
                    libraryEntryAddress = eintrag.address
                    destination = Destination.LIBRARY_DETAIL
                },
                onOpenSettings = { destination = Destination.SETTINGS },
            )

            Destination.LIBRARY_DETAIL -> {
                val eintrag = libraryState.visibleEntries
                    .firstOrNull { it.address == libraryEntryAddress }

                if (eintrag == null) {
                    LaunchedEffect(libraryEntryAddress, libraryState.visibleEntries) {
                        destination = Destination.LIBRARY
                    }
                } else {
                    LibraryDetailScreen(
                        entry = eintrag,
                        isChecking = libraryState.recheckProgress?.isRunning == true,
                        onBack = { destination = Destination.LIBRARY },
                        onRecheck = { libraryViewModel.recheckOne(eintrag.address) },
                        onDelete = {
                            libraryViewModel.remove(eintrag.address)
                            destination = Destination.LIBRARY
                        },
                    )
                }
            }

            Destination.DETAILS -> {
                val outcome = details
                if (outcome == null) {
                    LaunchedEffect(Unit) { destination = Destination.SEARCH }
                } else {
                    ResultScreen(
                        outcome = outcome,
                        onBack = { destination = Destination.SEARCH },
                    )
                }
            }

            Destination.SETTINGS -> SettingsScreen(
                settings = settings,
                settingsRepository = container.settings,
                libraryRepository = container.library,
                bridgeState = bridgeState,
                lockAvailable = appLock.isAvailable(),
                orbotInstalled = container.orbotInstalled,
                onBack = { destination = Destination.SEARCH },
                onOpenPrivacy = { destination = Destination.PRIVACY },
                onOpenTorConnection = { destination = Destination.TOR_CONNECTION },
                onExport = { passphrase ->
                    val ziel = exportFile(context.cacheDir)
                    when (val ergebnis = container.exporter.export(ziel, container.library.snapshot(), passphrase)) {
                        is LibraryExporter.ExportResult.Success -> shareFile(context, ergebnis.file, exportChooserTitle)
                        is LibraryExporter.ExportResult.Failed -> Unit
                    }
                },
                onImportFile = { dateiWaehlen.launch(arrayOf("*/*")) },
                onImport = { passphrase ->
                    val uri = importUri ?: return@SettingsScreen
                    val quelle = File(context.cacheDir, "import.olcexp")
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            quelle.outputStream().use { input.copyTo(it) }
                        }
                    }.onSuccess {
                        when (val ergebnis = container.exporter.import(quelle, passphrase)) {
                            is LibraryExporter.ImportResult.Success ->
                                scope.launch { container.replaceLibrary(ergebnis.document) }

                            is LibraryExporter.ImportResult.Failed -> Unit
                        }
                    }
                    importUri = null
                },
                onClearLibrary = { container.library.clear() },
            )

            Destination.PRIVACY -> PrivacyScreen(onBack = { destination = Destination.SETTINGS })

            Destination.TOR_CONNECTION -> TorConnectionSettingsScreen(
                settings = settings,
                bridgeState = bridgeState,
                bridgeRepository = container.bridges,
                settingsRepository = container.settings,
                bridgeSource = container.bridgeSource,
                onBack = { destination = Destination.SETTINGS },
                onConfigChanged = { container.tor.stop() },
            )

            Destination.UPDATE -> TorUpdateScreen(
                viewModel = updateViewModel,
                onBack = { destination = Destination.SEARCH },
                onInstall = { datei -> installApk(context, datei) },
                onOpenReleasePage = { openUrl(context, UpdateConstants.RELEASE_PAGE) },
            )
        }
    }
}

@Composable
private fun LockedView(title: String, onUnlock: () -> Unit) {
    OnionLiveCheckTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onUnlock) { Text(stringResource(R.string.lock_title)) }
            }
        }
    }
}

/** Erzeugt einen sprechenden Dateinamen fuer den Export. */
private fun exportFile(cacheDir: File): File {
    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
        .format(java.util.Date())
    val dir = File(cacheDir, "exports").apply { mkdirs() }
    return File(dir, "onion-live-check-$stamp.olcexp")
}

/** Teilt die Exportdatei ueber den System-Dialog. */
private fun shareFile(context: android.content.Context, file: File, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}

/**
 * Uebergibt eine geprüfte APK dem System-Installer.
 *
 * Die App prueft Paketname, Versionscode und Signatur bereits selbst
 * ([app.onionlive.checker.update.ApkVerifier]). Android prueft die Signatur
 * anschliessend noch einmal - die Installation bestaetigt immer der Nutzer.
 */
private fun installApk(context: Context, file: File): InstallRequest {
    if (context.packageName != UpdateConstants.RELEASE_PACKAGE) {
        return InstallRequest.Failed(context.getString(R.string.update_install_debug))
    }
    if (!file.isFile) {
        return InstallRequest.Failed(context.getString(R.string.update_check_failed_generic))
    }

    val manager = context.packageManager
    if (!manager.canRequestPackageInstalls()) {
        // Android 8+: Der Nutzer muss die Installation aus dieser App einmalig
        // erlauben. Wir oeffnen direkt die passende Systemeinstellung.
        val settings = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
        return try {
            context.startActivity(settings)
            InstallRequest.PermissionRequired
        } catch (t: Throwable) {
            InstallRequest.Failed(t.javaClass.simpleName)
        }
    }

    return try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        InstallRequest.Launched
    } catch (t: Throwable) {
        InstallRequest.Failed(t.javaClass.simpleName)
    }
}

/** Oeffnet eine Adresse im Browser - nur fuer die Release-Seite gedacht. */
private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
