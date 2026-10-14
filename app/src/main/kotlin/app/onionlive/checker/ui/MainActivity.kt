package app.onionlive.checker.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.onionlive.checker.OnionLiveCheckApp
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.ui.result.ResultScreen
import app.onionlive.checker.ui.search.SearchScreen
import app.onionlive.checker.ui.search.SearchViewModel
import app.onionlive.checker.ui.theme.OnionLiveCheckTheme
import app.onionlive.checker.ui.theme.ThemeMode

@androidx.compose.material3.ExperimentalMaterial3Api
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
            var details by remember { mutableStateOf<ProbeOutcome?>(null) }

            OnionLiveCheckTheme(themeMode = themeMode) {
                val outcome = details

                if (outcome != null) {
                    ResultScreen(
                        outcome = outcome,
                        onBack = { details = null },
                    )
                } else {
                    val viewModel: SearchViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                SearchViewModel(
                                    tor = container.tor,
                                    checker = container.checker,
                                )
                            }
                        },
                    )

                    SearchScreen(
                        viewModel = viewModel,
                        themeMode = themeMode,
                        onThemeModeChange = { themeMode = it },
                        onOpenDetails = { details = it },
                    )
                }
            }
        }
    }
}
