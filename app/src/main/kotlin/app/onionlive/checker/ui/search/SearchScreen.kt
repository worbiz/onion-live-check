package app.onionlive.checker.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.onionlive.checker.R
import app.onionlive.checker.domain.OnionAddress
// Alias, weil im ui-Paket weitere `Result`-Typen existieren
import app.onionlive.checker.domain.OnionAddress.Companion.Reason
import app.onionlive.checker.domain.OnionAddress.Companion.Result as AddressResult
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.ui.components.LabeledValue
import app.onionlive.checker.ui.components.MonospaceText
import app.onionlive.checker.ui.components.StatusChip
import app.onionlive.checker.ui.components.TorStatusBar
import app.onionlive.checker.ui.components.statusVisuals
import app.onionlive.checker.ui.theme.ThemeMode

/**
 * Startseite im Stil einer Suchmaschine: Eingabefeld, Button "Live Check"
 * und direkt darunter das Ergebnis.
 */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenDetails: (ProbeOutcome) -> Unit,
    onOpenLibrary: () -> Unit,
    onSave: (ProbeOutcome) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdate: () -> Unit,
    /** Kopierte Adressen nach kurzer Zeit wieder aus der Zwischenablage entfernen. */
    clipboardAutoClear: Boolean = true,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val nextThemeLabel = when (themeMode) {
        ThemeMode.SYSTEM -> R.string.theme_light
        ThemeMode.LIGHT -> R.string.theme_dark
        ThemeMode.DARK -> R.string.theme_system
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(
                        onClick = onOpenUpdate,
                        modifier = Modifier.semanticsLabel(stringResource(R.string.update_title)),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tor_update),
                            contentDescription = stringResource(R.string.update_title),
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semanticsLabel(stringResource(R.string.settings_title)),
                    ) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.settings_title),
                        )
                    }
                    IconButton(
                        onClick = onOpenLibrary,
                        modifier = Modifier.semanticsLabel(stringResource(R.string.library_title)),
                    ) {
                        Icon(
                            Icons.Filled.LibraryBooks,
                            contentDescription = stringResource(R.string.library_title),
                        )
                    }
                    IconButton(
                        onClick = { onThemeModeChange(themeMode.next()) },
                        modifier = Modifier.semanticsLabel(stringResource(nextThemeLabel)),
                    ) {
                        Icon(
                            imageVector = when (themeMode) {
                                ThemeMode.SYSTEM -> Icons.Filled.LightMode
                                ThemeMode.LIGHT -> Icons.Filled.DarkMode
                                ThemeMode.DARK -> Icons.Filled.LightMode
                            },
                            contentDescription = stringResource(nextThemeLabel),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(48.dp))

                Text(
                    text = stringResource(R.string.search_headline),
                    style = MaterialTheme.typography.displaySmall,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(40.dp))

                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                    OutlinedTextField(
                        value = state.input,
                        onValueChange = viewModel::onInputChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semanticsLabel(stringResource(R.string.search_input_label)),
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        isError = state.input.isNotBlank() &&
                            state.inputValidation is AddressResult.Invalid,
                        supportingText = {
                            InputHint(state.input, state.inputValidation)
                        },
                        trailingIcon = {
                            if (state.input.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onInputChange("") }) {
                                    Icon(
                                        Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.action_clear),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                // Nur die Tastatur schliessen. Den Check startet
                                // ausschliesslich der Button: Die IME-Aktion kann
                                // nach einem Ergebnis erneut feuern und wuerde
                                // sonst einen zweiten Lauf ausloesen.
                                keyboard?.hide()
                            },
                        ),
                    )

                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = {
                            keyboard?.hide()
                            viewModel.onCheck()
                        },
                        enabled = state.canCheck,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .semanticsLabel(stringResource(R.string.action_live_check)),
                        shape = RoundedCornerShape(26.dp),
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = null)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.action_live_check))
                    }
                }

                Spacer(Modifier.height(28.dp))

                when (val phase = state.phase) {
                    is SearchPhase.Idle -> Unit

                    is SearchPhase.Checking -> CheckingCard(phase.input)

                    is SearchPhase.Done -> ResultCard(
                        outcome = phase.outcome,
                        onCopy = { text ->
                            clipboard.setText(AnnotatedString(text))
                            if (clipboardAutoClear) {
                                // Onion-Adressen sind kein Geheimnis, aber sie
                                // gehoeren niemandem ausser dem Nutzer.
                                scope.launch {
                                    delay(CLIPBOARD_CLEAR_DELAY_MS)
                                    clipboard.setText(AnnotatedString(""))
                                }
                            }
                        },
                        onDetails = { onOpenDetails(phase.outcome) },
                        onDismiss = viewModel::onResultDismissed,
                        onSave = onSave,
                    )
                }

                Spacer(Modifier.height(120.dp))
            }

            TorStatusBar(
                state = state.torState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semanticsLabel(stringResource(R.string.tor_status_label)),
            )
        }
    }
}

/** Live-Hinweis unter dem Eingabefeld - zeigt Tippfehler, bevor etwas gesendet wird. */
@Composable
private fun InputHint(input: String, validation: AddressResult) {
    when (validation) {
        is AddressResult.Valid -> Text(
            text = stringResource(
                R.string.input_hint_valid,
                validation.address.fingerprintShort,
            ),
            style = MaterialTheme.typography.bodySmall,
        )

        is AddressResult.Invalid -> if (input.isNotBlank()) {
            Text(
                text = stringResource(reasonMessage(validation.reason)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun reasonMessage(reason: Reason): Int = when (reason) {
    Reason.LEER -> R.string.reason_empty
    Reason.KEIN_ONION -> R.string.reason_not_onion
    Reason.LAENGE_FALSCH -> R.string.reason_length
    Reason.ZEICHEN_UNGUELTIG -> R.string.reason_chars
    Reason.DEKODIERUNG_FEHLGESCHLAGEN -> R.string.reason_chars
    Reason.VERSION_UNBEKANNT -> R.string.reason_version
    Reason.PRUEFSUMME_FALSCH -> R.string.reason_checksum
}

@Composable
private fun CheckingCard(input: String) {
    Card(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.checking_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            MonospaceText(text = input)
            Text(
                text = stringResource(R.string.checking_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResultCard(
    outcome: ProbeOutcome,
    onCopy: (String) -> Unit,
    onDetails: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (ProbeOutcome) -> Unit,
) {
    val (_, labelRes) = statusVisuals(outcome.status)

    Card(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(status = outcome.status, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = { onCopy(outcome.address?.host ?: outcome.rawInput) },
                    modifier = Modifier.semanticsLabel(stringResource(R.string.action_copy)),
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            MonospaceText(text = outcome.address?.host ?: outcome.rawInput, maxLines = 1)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Metadaten - nur was vorhanden ist
            outcome.title?.let { LabeledValue(stringResource(R.string.field_title), it) }
            outcome.httpStatus?.let {
                LabeledValue(stringResource(R.string.field_http_status), it.toString(), monospace = true)
            }
            LabeledValue(
                label = stringResource(R.string.field_latency),
                value = stringResource(R.string.value_ms, outcome.elapsedMs),
                monospace = true,
            )
            outcome.serverHeader?.let {
                LabeledValue(stringResource(R.string.field_server), it, monospace = true)
            }
            outcome.address?.let {
                LabeledValue(
                    label = stringResource(R.string.field_fingerprint),
                    value = it.fingerprintShort,
                    monospace = true,
                )
            }

            // Sonderhinweise
            if (outcome.externalRedirect) {
                NoticeCard(
                    text = stringResource(R.string.notice_external_redirect),
                    isWarning = true,
                )
            }
            if (outcome.tlsSubject != null) {
                LabeledValue(stringResource(R.string.field_tls_subject), outcome.tlsSubject)
            }
            if (outcome.tlsIssuer != null) {
                LabeledValue(stringResource(R.string.field_tls_issuer), outcome.tlsIssuer)
            }
            if (outcome.tlsNotAfter != null) {
                LabeledValue(stringResource(R.string.field_tls_valid_until), outcome.tlsNotAfter)
            }
            if (outcome.detail != null) {
                LabeledValue(
                    label = stringResource(R.string.field_detail),
                    value = outcome.detail,
                    monospace = true,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Speichern nur, wenn es ueberhaupt etwas zu speichern gibt
                if (outcome.address != null && !outcome.status.isError) {
                    TextButton(onClick = {
                        onSave(outcome)
                        onDismiss()
                    }) {
                        Icon(Icons.Filled.Save, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.library_save))
                    }
                }
                TextButton(onClick = onDetails) {
                    Text(stringResource(R.string.action_details))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_dismiss))
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(text: String, isWarning: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isWarning) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (isWarning) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
        )
    }
}

/** Wie lange eine kopierte Adresse in der Zwischenablage bleibt. */
private const val CLIPBOARD_CLEAR_DELAY_MS = 60_000L

/** SYSTEM -> LIGHT -> DARK -> SYSTEM */
private fun ThemeMode.next(): ThemeMode = when (this) {
    ThemeMode.SYSTEM -> ThemeMode.LIGHT
    ThemeMode.LIGHT -> ThemeMode.DARK
    ThemeMode.DARK -> ThemeMode.SYSTEM
}

private fun Modifier.semanticsLabel(label: String): Modifier =
    this.semantics { contentDescription = label }
