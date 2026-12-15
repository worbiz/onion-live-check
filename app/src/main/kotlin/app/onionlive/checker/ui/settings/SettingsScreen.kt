package app.onionlive.checker.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.onionlive.checker.R
import app.onionlive.checker.core.crypto.Pbkdf2
import app.onionlive.checker.data.library.LibraryRepository
import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.data.settings.SettingsRepository
import app.onionlive.checker.data.settings.TorSourcePreference
import app.onionlive.checker.ui.theme.ThemeMode

/**
 * Einstellungen: Theme, Zeitlimits, Tor-Verhalten, Schutz und Datensaetze.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepository: SettingsRepository,
    libraryRepository: LibraryRepository,
    bridgeState: app.onionlive.checker.tor.bridge.BridgeRepository.State,
    lockAvailable: Boolean,
    orbotInstalled: Boolean = false,
    onBack: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenTorConnection: () -> Unit,
    onExport: (String) -> Unit,
    onImportFile: () -> Unit,
    onImport: (String) -> Unit,
    onClearLibrary: () -> Unit,
) {
    var passphraseDialog by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingAction?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var meldung by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))

            SectionTitle(stringResource(R.string.settings_section_appearance))

            ThemeSelector(
                selected = settings.themeMode,
                onSelect = { mode -> scope.launch { settingsRepository.setThemeMode(mode) } },
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            SectionTitle(stringResource(R.string.settings_section_checks))

            SliderSetting(
                title = stringResource(R.string.settings_max_attempts),
                value = settings.maxAttempts,
                range = SettingsRepository.ATTEMPTS_MIN.toFloat()..SettingsRepository.ATTEMPTS_MAX.toFloat(),
                steps = SettingsRepository.ATTEMPTS_MAX - SettingsRepository.ATTEMPTS_MIN - 1,
                onValueChange = { scope.launch { settingsRepository.setMaxAttempts(it.toInt()) } },
                format = { it.toString() },
            )

            SliderSetting(
                title = stringResource(R.string.settings_connect_timeout),
                value = settings.connectTimeoutSeconds,
                range = SettingsRepository.TIMEOUT_MIN.toFloat()..30f,
                onValueChange = { scope.launch { settingsRepository.setConnectTimeoutSeconds(it.toInt()) } },
                format = { stringResource(R.string.value_seconds, it) },
            )

            SliderSetting(
                title = stringResource(R.string.settings_read_timeout),
                value = settings.readTimeoutSeconds,
                range = 15f..180f,
                onValueChange = { scope.launch { settingsRepository.setReadTimeoutSeconds(it.toInt()) } },
                format = { stringResource(R.string.value_seconds, it) },
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.settings_attempts_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            SectionTitle(stringResource(R.string.settings_section_tor))

            Text(
                text = stringResource(R.string.settings_tor_source),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TorSourcePreference.entries.forEach { preference ->
                    val verfuegbar = preference != TorSourcePreference.ORBOT || orbotInstalled
                    TextButton(
                        onClick = { scope.launch { settingsRepository.setTorSource(preference) } },
                        enabled = verfuegbar,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            containerColor = if (preference == settings.torSource) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                when (preference) {
                                    TorSourcePreference.AUTO -> R.string.settings_tor_source_auto
                                    TorSourcePreference.EMBEDDED -> R.string.settings_tor_source_embedded
                                    TorSourcePreference.ORBOT -> R.string.settings_tor_source_orbot
                                },
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (orbotInstalled) {
                        R.string.settings_tor_source_hint
                    } else {
                        R.string.settings_tor_source_orbot_missing
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(12.dp))

            SwitchSetting(
                title = stringResource(R.string.settings_keep_alive),
                subtitle = stringResource(R.string.settings_keep_alive_hint),
                checked = settings.torKeepAlive,
                onChange = { value -> scope.launch { settingsRepository.setTorKeepAlive(value) } },
            )

            Spacer(Modifier.height(12.dp))

            TorConnectionSummary(
                settings = settings,
                bridgeState = bridgeState,
                onClick = onOpenTorConnection,
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            SectionTitle(stringResource(R.string.settings_section_protection))

            SwitchSetting(
                title = stringResource(R.string.settings_app_lock),
                subtitle = if (lockAvailable) {
                    stringResource(R.string.settings_app_lock_hint)
                } else {
                    stringResource(R.string.settings_app_lock_unavailable)
                },
                checked = settings.appLockEnabled && lockAvailable,
                enabled = lockAvailable,
                onChange = { value -> scope.launch { settingsRepository.setAppLockEnabled(value) } },
            )

            SwitchSetting(
                title = stringResource(R.string.settings_clipboard_clear),
                subtitle = stringResource(R.string.settings_clipboard_clear_hint),
                checked = settings.clipboardAutoClear,
                onChange = { value -> scope.launch { settingsRepository.setClipboardAutoClear(value) } },
            )

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            SectionTitle(stringResource(R.string.settings_section_data))

            TextButton(onClick = onOpenPrivacy) {
                Text(stringResource(R.string.settings_privacy))
            }

            TextButton(onClick = { pendingAction = PendingAction.EXPORT }) {
                Text(stringResource(R.string.settings_export))
            }

            TextButton(onClick = onImportFile) {
                Text(stringResource(R.string.settings_import))
            }

            TextButton(
                onClick = { pendingAction = PendingAction.CLEAR },
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(R.string.settings_clear_library))
            }

            meldung?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    // Passwortabfrage fuer Export, Import und Datenloeschung
    val aktion = pendingAction
    if (aktion != null) {
        // Texte einmalig aufloesen: stringResource ist @Composable und darf
        // nicht im Klick-Callback aufgerufen werden.
        val dialogTitle = stringResource(aktion.titleRes())
        val dialogHint = stringResource(aktion.hintRes())
        val msgCleared = stringResource(R.string.settings_library_cleared)
        val msgWeak = stringResource(R.string.settings_passphrase_weak)
        val msgExported = stringResource(R.string.settings_export_done)
        val msgImported = stringResource(R.string.settings_import_done)

        PassphraseDialog(
            title = dialogTitle,
            hint = dialogHint,
            passphrase = passphrase,
            onPassphraseChange = { passphrase = it },
            onConfirm = {
                when (aktion) {
                    PendingAction.CLEAR -> {
                        onClearLibrary()
                        meldung = msgCleared
                    }

                    PendingAction.EXPORT -> {
                        if (isStrong(passphrase)) {
                            onExport(passphrase)
                            meldung = msgExported
                            passphrase = ""
                            pendingAction = null
                        } else {
                            meldung = msgWeak
                        }
                    }

                    PendingAction.IMPORT -> {
                        if (isStrong(passphrase)) {
                            onImport(passphrase)
                            meldung = msgImported
                            passphrase = ""
                            pendingAction = null
                        } else {
                            meldung = msgWeak
                        }
                    }
                }
            },
            onDismiss = {
                passphrase = ""
                pendingAction = null
            },
        )
    }
}

private fun PendingAction.titleRes(): Int = when (this) {
    PendingAction.EXPORT -> R.string.settings_export
    PendingAction.IMPORT -> R.string.settings_import
    PendingAction.CLEAR -> R.string.settings_clear_library
}

private fun PendingAction.hintRes(): Int = when (this) {
    PendingAction.EXPORT -> R.string.settings_export_hint
    PendingAction.IMPORT -> R.string.settings_import_hint
    PendingAction.CLEAR -> R.string.settings_clear_hint
}

private enum class PendingAction { EXPORT, IMPORT, CLEAR }

private fun isStrong(passphrase: String): Boolean =
    runCatching { Pbkdf2.requireStrongEnough(passphrase) }.isSuccess

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun TorConnectionSummary(
    settings: AppSettings,
    bridgeState: app.onionlive.checker.tor.bridge.BridgeRepository.State,
    onClick: () -> Unit,
) {
    val bridgesActive = bridgeState.config.isActive
    val bridgeText = if (!bridgeState.loaded) {
        "…"
    } else {
        stringResource(
            if (bridgesActive) {
                R.string.settings_tor_connection_bridges_active
            } else {
                R.string.settings_tor_connection_bridges_off
            },
        )
    }
    val guardText = when {
        !bridgeState.loaded && settings.entryGuard.mode == app.onionlive.checker.tor.guard.EntryGuardMode.AUTO ->
            stringResource(R.string.settings_tor_connection_guard_auto)
        bridgesActive -> stringResource(R.string.settings_tor_connection_guard_replaced)
        settings.entryGuard.mode == app.onionlive.checker.tor.guard.EntryGuardMode.AUTO ->
            stringResource(R.string.settings_tor_connection_guard_auto)
        settings.entryGuard.mode == app.onionlive.checker.tor.guard.EntryGuardMode.COUNTRY ->
            stringResource(R.string.settings_tor_connection_guard_country, settings.entryGuard.countryCode)
        else -> stringResource(
            R.string.settings_tor_connection_guard_fingerprint,
            settings.entryGuard.fingerprint.take(8),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.settings_tor_connection),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "$bridgeText · $guardText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeSelector(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Column {
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                TextButton(
                    onClick = { onSelect(mode) },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        containerColor = if (mode == selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                ) {
                    Text(
                        text = stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderSetting(
    title: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
    format: @Composable (Int) -> String,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = format(value),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
        )
    }
}

@Composable
private fun SwitchSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                },
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun PassphraseDialog(
    title: String,
    hint: String,
    passphrase: String,
    onPassphraseChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = onPassphraseChange,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text(stringResource(R.string.settings_passphrase_label)) },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = pluralStringResource(
                        R.plurals.settings_passphrase_hint,
                        Pbkdf2.MIN_PASSPHRASE_LENGTH,
                        Pbkdf2.MIN_PASSPHRASE_LENGTH,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun contextMessage(resId: Int): String = stringResource(resId)
