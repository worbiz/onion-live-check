package app.onionlive.checker.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.onionlive.checker.R
import app.onionlive.checker.data.settings.AppSettings
import app.onionlive.checker.data.settings.SettingsRepository
import app.onionlive.checker.tor.bridge.BridgeConfig
import app.onionlive.checker.tor.bridge.BridgeLineParser
import app.onionlive.checker.tor.bridge.BridgeRepository
import app.onionlive.checker.tor.bridge.BridgeSource
import app.onionlive.checker.tor.bridge.BridgeSourceException
import app.onionlive.checker.tor.bridge.BridgeTransport
import app.onionlive.checker.tor.guard.EntryGuard
import app.onionlive.checker.tor.guard.EntryGuardMode
import kotlinx.coroutines.launch

/**
 * Einstellungen fuer die Tor-Verbindung: Bridges (obfs4/Snowflake) und
 * Entry-Guard.
 *
 * Beides wird erst beim naechsten Tor-Start wirksam. Nach dem Speichern wird
 * das laufende Tor beendet ([onConfigChanged]) - der naechste Live Check baut
 * die Verbindung mit der neuen Konfiguration auf.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorConnectionSettingsScreen(
    settings: AppSettings,
    bridgeState: BridgeRepository.State,
    bridgeRepository: BridgeRepository,
    settingsRepository: SettingsRepository,
    bridgeSource: BridgeSource,
    onBack: () -> Unit,
    onConfigChanged: () -> Unit,
) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var bridgeFormInitialized by remember { mutableStateOf(false) }
    var bridgeEnabled by remember { mutableStateOf(BridgeConfig.Disabled.enabled) }
    var bridgeText by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var bridgeMessage by remember { mutableStateOf<UiMessage?>(null) }
    var guardMessage by remember { mutableStateOf<UiMessage?>(null) }

    var guardMode by remember(settings.entryGuard) { mutableStateOf(settings.entryGuard.mode) }
    var guardCountry by remember(settings.entryGuard) { mutableStateOf(settings.entryGuard.countryCode) }
    var guardFingerprint by remember(settings.entryGuard) { mutableStateOf(settings.entryGuard.fingerprint) }
    var guardStrict by remember(settings.entryGuard) { mutableStateOf(settings.entryGuard.strict) }

    // Repository-Aenderungen erst nach dem ersten Laden spiegeln, damit ein
    // spaet eintreffender Initial-Load keine Nutzereingaben ueberschreibt.
    LaunchedEffect(bridgeState.loaded, bridgeState.config) {
        if (!bridgeState.loaded) return@LaunchedEffect
        if (!bridgeFormInitialized) {
            bridgeEnabled = bridgeState.config.enabled
            bridgeText = bridgeState.config.lines.joinToString("\n")
            bridgeFormInitialized = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tor_connection_title)) },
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

            SectionTitle(stringResource(R.string.bridges_section))

            if (!bridgeState.loaded) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                return@Column
            }

            SwitchSetting(
                title = stringResource(R.string.bridges_enable),
                subtitle = stringResource(R.string.bridges_enable_hint),
                checked = bridgeEnabled,
                onChange = { bridgeEnabled = it },
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = bridgeText,
                onValueChange = { bridgeText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.bridges_field_label)) },
                supportingText = { Text(stringResource(R.string.bridges_field_support)) },
                minLines = 5,
                maxLines = 10,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        fetchBridges(
                            resources = resources,
                            scope = scope,
                            source = bridgeSource,
                            transport = BridgeTransport.OBFS4,
                            currentText = { bridgeText },
                            onText = { bridgeText = it },
                            onFetching = { fetching = it },
                            onMessage = { bridgeMessage = it },
                        )
                    },
                    enabled = !fetching,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.bridges_fetch_obfs4), style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = {
                        fetchBridges(
                            resources = resources,
                            scope = scope,
                            source = bridgeSource,
                            transport = BridgeTransport.SNOWFLAKE,
                            currentText = { bridgeText },
                            onText = { bridgeText = it },
                            onFetching = { fetching = it },
                            onMessage = { bridgeMessage = it },
                        )
                    },
                    enabled = !fetching,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.bridges_fetch_snowflake), style = MaterialTheme.typography.labelSmall)
                }
            }

            if (fetching) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.bridges_fetching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.bridges_moat_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            bridgeState.issue?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.bridges_unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val parse = if (bridgeText.isBlank()) {
                        null
                    } else {
                        BridgeLineParser.parse(bridgeText)
                    }

                    when {
                        bridgeEnabled && parse == null -> {
                            bridgeMessage = UiMessage(
                                resources.getString(R.string.bridge_error_empty),
                                isError = true,
                            )
                        }

                        bridgeEnabled && parse is BridgeLineParser.Result.Failure -> {
                            bridgeMessage = UiMessage(bridgeErrorMessage(resources, parse), isError = true)
                        }

                        parse is BridgeLineParser.Result.Failure && bridgeText.isNotBlank() -> {
                            bridgeMessage = UiMessage(bridgeErrorMessage(resources, parse), isError = true)
                        }

                        else -> {
                            val lines = (parse as? BridgeLineParser.Result.Success)?.lines
                                ?: emptyList()
                            scope.launch {
                                runCatching {
                                    bridgeRepository.save(
                                        BridgeConfig(enabled = bridgeEnabled, lines = lines),
                                    )
                                }.onSuccess {
                                    onConfigChanged()
                                    bridgeMessage = UiMessage(
                                        resources.getString(R.string.bridges_saved),
                                        isError = false,
                                    )
                                }.onFailure {
                                    bridgeMessage = UiMessage(
                                        resources.getString(R.string.bridges_fetch_failed, it.javaClass.simpleName),
                                        isError = true,
                                    )
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !fetching,
            ) {
                Text(stringResource(R.string.bridges_save))
            }

            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { showClearDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.bridges_clear),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Message(bridgeMessage)

            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(20.dp))

            SectionTitle(stringResource(R.string.guard_section))

            Text(
                text = stringResource(R.string.guard_mode),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EntryGuardMode.entries.forEach { mode ->
                    TextButton(
                        onClick = { guardMode = mode },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            containerColor = if (mode == guardMode) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                when (mode) {
                                    EntryGuardMode.AUTO -> R.string.guard_mode_auto
                                    EntryGuardMode.COUNTRY -> R.string.guard_mode_country
                                    EntryGuardMode.FINGERPRINT -> R.string.guard_mode_fingerprint
                                },
                            ),
                        )
                    }
                }
            }

            when (guardMode) {
                EntryGuardMode.AUTO -> Unit

                EntryGuardMode.COUNTRY -> {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = guardCountry,
                        onValueChange = { guardCountry = it.take(2).uppercase() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.guard_country_label)) },
                        singleLine = true,
                    )
                }

                EntryGuardMode.FINGERPRINT -> {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = guardFingerprint,
                        onValueChange = { guardFingerprint = it.take(41).uppercase() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.guard_fingerprint_label)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            SwitchSetting(
                title = stringResource(R.string.guard_strict),
                subtitle = stringResource(R.string.guard_strict_hint),
                checked = guardStrict,
                onChange = { guardStrict = it },
                enabled = guardMode != EntryGuardMode.AUTO,
            )

            if (bridgeState.config.isActive) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.guard_bridges_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.guard_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val guard = EntryGuard(
                        mode = guardMode,
                        countryCode = guardCountry,
                        fingerprint = guardFingerprint,
                        strict = guardStrict,
                    )
                    when (val result = guard.validate()) {
                        is EntryGuard.Result.Invalid -> {
                            guardMessage = UiMessage(
                                resources.getString(
                                    when (result.error) {
                                        EntryGuard.Error.COUNTRY_INVALID -> R.string.guard_invalid_country
                                        EntryGuard.Error.FINGERPRINT_INVALID -> R.string.guard_invalid_fingerprint
                                    },
                                ),
                                isError = true,
                            )
                        }

                        is EntryGuard.Result.Valid -> scope.launch {
                            runCatching { settingsRepository.setEntryGuard(result.guard) }
                                .onSuccess {
                                    onConfigChanged()
                                    guardMessage = UiMessage(
                                        resources.getString(R.string.guard_saved),
                                        isError = false,
                                    )
                                }
                                .onFailure {
                                    guardMessage = UiMessage(it.javaClass.simpleName, isError = true)
                                }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.guard_save))
            }

            Message(guardMessage)

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.bridges_clear_title)) },
            text = { Text(stringResource(R.string.bridges_clear_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        scope.launch {
                            runCatching { bridgeRepository.clear() }
                                .onSuccess {
                                    bridgeText = ""
                                    bridgeEnabled = false
                                    onConfigChanged()
                                    bridgeMessage = UiMessage(
                                        resources.getString(R.string.bridges_cleared),
                                        isError = false,
                                    )
                                }
                                .onFailure {
                                    bridgeMessage = UiMessage(it.javaClass.simpleName, isError = true)
                                }
                        }
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun fetchBridges(
    resources: android.content.res.Resources,
    scope: kotlinx.coroutines.CoroutineScope,
    source: BridgeSource,
    transport: BridgeTransport,
    currentText: () -> String,
    onText: (String) -> Unit,
    onFetching: (Boolean) -> Unit,
    onMessage: (UiMessage) -> Unit,
) {
    scope.launch {
        onFetching(true)
        try {
            val fetched = source.fetch(transport)
            if (fetched.isEmpty()) {
                onMessage(UiMessage(resources.getString(R.string.bridges_fetch_none), isError = true))
                return@launch
            }

            val existing = currentText()
                .split(Regex("\\r?\\n"))
                .map { it.trim().removePrefix("Bridge ").trim() }
                .filter { it.isNotEmpty() }

            val merged = BridgeLineParser.appendUnique(existing, fetched)
            val added = merged.size - existing.size
            onText(merged.joinToString("\n"))
            onMessage(
                UiMessage(
                    resources.getString(R.string.bridges_fetched, added.coerceAtLeast(0)),
                    isError = false,
                ),
            )
        } catch (e: BridgeSourceException) {
            onMessage(
                UiMessage(
                    resources.getString(R.string.bridges_fetch_failed, e.message ?: "Netzwerkfehler"),
                    isError = true,
                ),
            )
        } catch (t: Throwable) {
            onMessage(
                UiMessage(
                    resources.getString(R.string.bridges_fetch_failed, t.javaClass.simpleName),
                    isError = true,
                ),
            )
        } finally {
            onFetching(false)
        }
    }
}

private fun bridgeErrorMessage(
    resources: android.content.res.Resources,
    failure: BridgeLineParser.Result.Failure,
): String {
    val text = resources.getString(
        when (failure.error) {
            BridgeLineParser.Error.EMPTY -> R.string.bridge_error_empty
            BridgeLineParser.Error.TOO_MANY -> R.string.bridge_error_too_many
            BridgeLineParser.Error.LINE_TOO_LONG -> R.string.bridge_error_line_too_long
            BridgeLineParser.Error.INVALID_CHARACTERS -> R.string.bridge_error_invalid_characters
            BridgeLineParser.Error.INVALID_OPTION -> R.string.bridge_error_invalid_option
            BridgeLineParser.Error.INVALID_TRANSPORT -> R.string.bridge_error_invalid_transport
            BridgeLineParser.Error.INVALID_ADDRESS -> R.string.bridge_error_invalid_address
            BridgeLineParser.Error.INVALID_FINGERPRINT -> R.string.bridge_error_invalid_fingerprint
            BridgeLineParser.Error.MISSING_CERT -> R.string.bridge_error_missing_cert
            BridgeLineParser.Error.INVALID_LINE -> R.string.bridge_error_invalid_line
        },
    )
    return failure.lineNumber?.let {
        resources.getString(R.string.bridge_invalid_line, it, text)
    } ?: text
}

private data class UiMessage(val text: String, val isError: Boolean)

@Composable
private fun Message(message: UiMessage?) {
    message ?: return
    Spacer(Modifier.height(8.dp))
    Text(
        text = message.text,
        style = MaterialTheme.typography.bodySmall,
        color = if (message.isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
    )
}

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
