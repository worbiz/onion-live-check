package app.onionlive.checker.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.onionlive.checker.tor.guard.EntryGuard
import app.onionlive.checker.tor.guard.EntryGuardMode
import app.onionlive.checker.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Auswahl der Tor-Quelle. */
enum class TorSourcePreference {
    /** Eigenes Tor, bei Bedarf Orbot als Ausweichweg. */
    AUTO,

    /** Ausschliesslich das eingebettete Tor. */
    EMBEDDED,

    /** Ausschliesslich Orbot. */
    ORBOT,
}

/**
 * Alle Einstellungen der App.
 *
 * Bewusst unverschluesselt gespeichert: Es sind reine UI-Optionen ohne
 * Personenbezug. Der Sensible Teil - die Bibliothek - liegt verschluesselt in
 * [app.onionlive.checker.data.library.EncryptedLibraryStore].
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val maxAttempts: Int = 3,
    val connectTimeoutSeconds: Int = 10,
    val readTimeoutSeconds: Int = 60,
    val torKeepAlive: Boolean = false,
    val torSource: TorSourcePreference = TorSourcePreference.AUTO,
    val appLockEnabled: Boolean = false,
    val clipboardAutoClear: Boolean = true,
    /** Entry-Guard-Auswahl fuer das eingebettete Tor. */
    val entryGuard: EntryGuard = EntryGuard(),
) {
    val connectTimeoutMs: Long get() = connectTimeoutSeconds * 1000L
    val readTimeoutMs: Long get() = readTimeoutSeconds * 1000L
}

/**
 * Liest und schreibt die Einstellungen.
 *
 * Robust gegen fehlende oder beschaedigte Dateien: Lesefehler fuehren zu den
 * Standardwerten, nicht zu einem Absturz. Ein defekter DataStore darf die App
 * nicht unbenutzbar machen.
 */
class SettingsRepository(context: Context) {

    private val store = context.applicationContext.dataStore

    val settings: Flow<AppSettings> = store.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e
        }
        .map { prefs -> prefs.toSettings() }

    suspend fun setThemeMode(mode: ThemeMode) = store.edit { it[KEY_THEME] = mode.name }

    suspend fun setMaxAttempts(value: Int) =
        store.edit { it[KEY_ATTEMPTS] = value.coerceIn(ATTEMPTS_MIN, ATTEMPTS_MAX) }

    suspend fun setConnectTimeoutSeconds(value: Int) =
        store.edit { it[KEY_CONNECT_TIMEOUT] = value.coerceIn(TIMEOUT_MIN, TIMEOUT_MAX) }

    suspend fun setReadTimeoutSeconds(value: Int) =
        store.edit { it[KEY_READ_TIMEOUT] = value.coerceIn(TIMEOUT_MIN, TIMEOUT_MAX) }

    suspend fun setTorKeepAlive(enabled: Boolean) = store.edit { it[KEY_KEEP_ALIVE] = enabled }

    suspend fun setTorSource(value: TorSourcePreference) = store.edit { it[KEY_TOR_SOURCE] = value.name }

    suspend fun setAppLockEnabled(enabled: Boolean) = store.edit { it[KEY_APP_LOCK] = enabled }

    suspend fun setClipboardAutoClear(enabled: Boolean) = store.edit { it[KEY_CLIPBOARD] = enabled }

    /**
     * Speichert die Entry-Guard-Auswahl. Die Werte werden vorher validiert;
     * bei ungueltiger Eingabe bleibt der alte Stand unveraendert.
     */
    suspend fun setEntryGuard(guard: EntryGuard) {
        val normalized = when (val result = guard.validate()) {
            is EntryGuard.Result.Valid -> result.guard
            is EntryGuard.Result.Invalid -> return
        }
        store.edit { prefs ->
            prefs[KEY_GUARD_MODE] = normalized.mode.name
            prefs[KEY_GUARD_COUNTRY] = normalized.countryCode
            prefs[KEY_GUARD_FINGERPRINT] = normalized.fingerprint
            prefs[KEY_GUARD_STRICT] = normalized.strict
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val stored = this[KEY_THEME]
        return AppSettings(
            themeMode = stored?.let {
                runCatching { ThemeMode.valueOf(it) }.getOrNull()
            } ?: ThemeMode.SYSTEM,
            maxAttempts = (this[KEY_ATTEMPTS] ?: 3).coerceIn(ATTEMPTS_MIN, ATTEMPTS_MAX),
            connectTimeoutSeconds = (this[KEY_CONNECT_TIMEOUT] ?: 10).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX),
            readTimeoutSeconds = (this[KEY_READ_TIMEOUT] ?: 60).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX),
            torKeepAlive = this[KEY_KEEP_ALIVE] ?: false,
            torSource = this[KEY_TOR_SOURCE]?.let {
                runCatching { TorSourcePreference.valueOf(it) }.getOrNull()
            } ?: TorSourcePreference.AUTO,
            appLockEnabled = this[KEY_APP_LOCK] ?: false,
            clipboardAutoClear = this[KEY_CLIPBOARD] ?: true,
            entryGuard = readEntryGuard(),
        )
    }

    private fun Preferences.readEntryGuard(): EntryGuard {
        val raw = EntryGuard(
            mode = this[KEY_GUARD_MODE]?.let {
                runCatching { EntryGuardMode.valueOf(it) }.getOrNull()
            } ?: EntryGuardMode.AUTO,
            countryCode = this[KEY_GUARD_COUNTRY] ?: "",
            fingerprint = this[KEY_GUARD_FINGERPRINT] ?: "",
            strict = this[KEY_GUARD_STRICT] ?: true,
        )
        // Defekte Werte fallen auf "automatisch" zurueck, statt Tor mit einer
        // ungueltigen Guard-Option zu starten.
        return when (val result = raw.validate()) {
            is EntryGuard.Result.Valid -> result.guard
            is EntryGuard.Result.Invalid -> EntryGuard()
        }
    }

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_ATTEMPTS = intPreferencesKey("max_attempts")
        private val KEY_CONNECT_TIMEOUT = intPreferencesKey("connect_timeout_s")
        private val KEY_READ_TIMEOUT = intPreferencesKey("read_timeout_s")
        private val KEY_KEEP_ALIVE = booleanPreferencesKey("tor_keep_alive")
        private val KEY_APP_LOCK = booleanPreferencesKey("app_lock_enabled")
        private val KEY_CLIPBOARD = booleanPreferencesKey("clipboard_auto_clear")
        private val KEY_TOR_SOURCE = stringPreferencesKey("tor_source")
        private val KEY_GUARD_MODE = stringPreferencesKey("entry_guard_mode")
        private val KEY_GUARD_COUNTRY = stringPreferencesKey("entry_guard_country")
        private val KEY_GUARD_FINGERPRINT = stringPreferencesKey("entry_guard_fingerprint")
        private val KEY_GUARD_STRICT = booleanPreferencesKey("entry_guard_strict")

        const val ATTEMPTS_MIN = 1
        const val ATTEMPTS_MAX = 5
        const val TIMEOUT_MIN = 5
        const val TIMEOUT_MAX = 180
    }
}