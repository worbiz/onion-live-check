package app.onionlive.checker.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.onionlive.checker.OnionLiveCheckApp
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.ui.library.LibraryDetailScreen
import app.onionlive.checker.ui.library.LibraryScreen
import app.onionlive.checker.ui.library.LibraryViewModel
import app.onionlive.checker.ui.result.ResultScreen
import app.onionlive.checker.ui.search.SearchScreen
import app.onionlive.checker.ui.search.SearchViewModel
import app.onionlive.checker.ui.theme.OnionLiveCheckTheme
import app.onionlive.checker.ui.theme.ThemeMode

/**
 * Wurzel der Oberflaeche.
 *
 * Es gibt bewusst **keine** Navigationsbibliothek: drei Zustaende (Suche,
 * Bibliothek, Details) rechtfertigen keine zusaetzliche Abhaengigkeit, und der
 * Zustandswechsel ist damit nachvollziehbar.
 */
private enum class Destination { SEARCH, LIBRARY, LIBRARY_DETAIL, DETAILS }

@ExperimentalMaterial3Api
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // S1/S5: keine Screenshots, keine Bildschirmaufnahme, keine Vorschau
        // im Task-Switcher.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        enableEdgeToEdge()

        val container = (application as OnionLiveCheckApp).container

        setContent {
            // M0-Ansatz, Persistenz via DataStore folgt in M5.
            var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
            var destination by remember { mutableStateOf(Destination.SEARCH) }
            var details by remember { mutableStateOf<ProbeOutcome?>(null) }
            var libraryEntry by remember {
                mutableStateOf<app.onionlive.checker.data.library.LibraryEntry?>(null)
            }

            val torState by container.tor.state.collectAsStateWithLifecycle()

            OnionLiveCheckTheme(themeMode = themeMode) {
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

                when (destination) {
                    Destination.SEARCH -> SearchScreen(
                        viewModel = searchViewModel,
                        themeMode = themeMode,
                        onThemeModeChange = { themeMode = it },
                        onOpenDetails = {
                            details = it
                            destination = Destination.DETAILS
                        },
                        onOpenLibrary = { destination = Destination.LIBRARY },
                        onSave = { outcome ->
                            libraryViewModel.save(outcome)
                        },
                    )

                    Destination.LIBRARY -> LibraryScreen(
                        viewModel = libraryViewModel,
                        torState = torState,
                        onBack = { destination = Destination.SEARCH },
                        onOpenDetail = { eintrag ->
                            libraryEntry = eintrag
                            destination = Destination.LIBRARY_DETAIL
                        },
                    )

                    Destination.LIBRARY_DETAIL -> {
                        val eintrag = libraryEntry
                        val aktueller = libraryViewModel.uiState.collectAsStateWithLifecycle().value
                            .visibleEntries
                            .firstOrNull { it.address == eintrag?.address }

                        if (eintrag == null || aktueller == null) {
                            // Eintrag wurde geloescht: zurueck zur Bibliothek
                            destination = Destination.LIBRARY
                        } else {
                            LibraryDetailScreen(
                                entry = aktueller,
                                isChecking = libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    .value.recheckProgress?.isRunning == true,
                                onBack = { destination = Destination.LIBRARY },
                                onRecheck = {
                                    libraryViewModel.recheckOne(aktueller.address)
                                },
                                onDelete = {
                                    libraryViewModel.remove(aktueller.address)
                                    destination = Destination.LIBRARY
                                },
                            )
                        }
                    }

                    Destination.DETAILS -> ResultScreen(
                        outcome = details ?: return@OnionLiveCheckTheme,
                        onBack = { destination = Destination.SEARCH },
                    )
                }
            }
        }
    }
}
