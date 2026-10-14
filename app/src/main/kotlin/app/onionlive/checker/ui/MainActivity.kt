package app.onionlive.checker.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.onionlive.checker.ui.search.SearchScreen
import app.onionlive.checker.ui.theme.OnionLiveCheckTheme
import app.onionlive.checker.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // S1/S5: keine Screenshots, keine Bildschirmaufnahme, keine Vorschau im Task-Switcher.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        enableEdgeToEdge()

        setContent {
            // M0: Theme-Auswahl im Speicher. Persistenz via DataStore folgt in M5.
            var themeMode by rememberSaveable { mutableStateOf(ThemeMode.SYSTEM) }

            OnionLiveCheckTheme(themeMode = themeMode) {
                SearchScreen(
                    themeMode = themeMode,
                    onThemeModeChange = { themeMode = it },
                )
            }
        }
    }
}